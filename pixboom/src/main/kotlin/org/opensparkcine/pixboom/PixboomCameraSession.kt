package org.opensparkcine.pixboom

import com.opencapture.opencine.core.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

public val PIXBOOM_INTEGRATION: IntegrationID = IntegrationID("org.opensparkcine.pixboom")

/**
 * Kontrakt [CameraSession] z OpenCine nad [PixboomClient]. Rozdzielczość i odtwarzanie nie mieszczą się
 * w słowniku ustawień OpenCine, więc idą bezpośrednio przez klienta.
 */
public class PixboomCameraSession(private val client: PixboomClient) : CameraSession {
    override val id: CameraSessionID = CameraSessionID()
    private val device = CameraDeviceID.provisional(PIXBOOM_INTEGRATION)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val receipts = ConcurrentHashMap<OperationID, MutableStateFlow<CommandReceipt>>()
    private val mutableSnapshots = MutableStateFlow(CameraSnapshot(id, device = device))
    override val snapshots: StateFlow<CameraSnapshot> = mutableSnapshots

    @Volatile
    private var closed = false
    private var epoch = ControlEpoch()
    private var controlled = false

    init {
        combine(client.link, client.state) { link, state -> link to state }
            .onEach { (link, state) -> publish(link, state) }
            .launchIn(scope)
    }

    private fun publish(link: LinkStatus, state: PixboomState?) {
        if (closed) return
        val owner = link == LinkStatus.CONTROLLING
        if (owner && !controlled) epoch = epoch.next()
        controlled = owner
        val previous = mutableSnapshots.value
        mutableSnapshots.value = pixboomSnapshot(id, device, epoch, previous, link, state, MonotonicInstant.now())
    }

    override suspend fun submit(command: CameraCommand): CommandReceipt {
        receipts[command.operation]?.let { return it.value }
        val receipt = MutableStateFlow(CommandReceipt(command.operation, id, command.intent))
        receipts.putIfAbsent(command.operation, receipt)?.let { return it.value }

        // Keep the recent history only; a long shooting day must not grow this without end.
        if (receipts.size > 64) receipts.entries.removeIf { it.value.value.isFinished && it.key != command.operation }

        fun finish(stage: CommandStage): CommandReceipt = receipt.value.copy(stage = stage).also { receipt.value = it }

        if (closed) return finish(CommandStage.Rejected(CommandRejection.SessionClosed))
        val snapshot = mutableSnapshots.value
        snapshot.rejection(command, MonotonicInstant.now())?.let { return finish(CommandStage.Rejected(it)) }
        val state = client.state.value ?: return finish(CommandStage.Rejected(CommandRejection.NotConnected))

        val send: suspend () -> Unit
        val confirmed: (CameraSnapshot) -> Boolean
        when (val intent = command.intent) {
            is CameraCommandIntent.Set -> {
                val param = paramFor(intent.value.key)
                    ?: return finish(CommandStage.Rejected(CommandRejection.Unsupported))
                val option = state.params[param]?.options?.firstOrNull { settingValue(param, it.label) == intent.value }
                    ?: return finish(CommandStage.Rejected(CommandRejection.OutOfDomain))
                send = { client.setParameter(param, option.index) }
                confirmed = { it.value(intent.value.key).value == intent.value }
            }
            CameraCommandIntent.StartRecording -> {
                send = { client.record("start_record") }
                confirmed = { it.recording.value == RecordingState.RECORDING }
            }
            CameraCommandIntent.StopRecording -> {
                send = { client.record("stop_record") }
                confirmed = { it.recording.value == RecordingState.IDLE }
            }
            is CameraCommandIntent.FocusPoint -> return finish(CommandStage.Rejected(CommandRejection.Unsupported))
        }

        finish(CommandStage.Sent)
        try {
            send()
        } catch (error: PixboomException) {
            return finish(CommandStage.Rejected(CommandRejection.CameraRefused))
        } catch (error: java.io.IOException) {
            return finish(CommandStage.OutcomeUnknown)
        }
        finish(CommandStage.AwaitingObservation)
        val seen = withTimeoutOrNull(5_000) { snapshots.first(confirmed) }
        return finish(if (seen != null) CommandStage.Confirmed else CommandStage.TimedOut)
    }

    override suspend fun outcome(operation: OperationID): CommandReceipt? =
        receipts[operation]?.first { it.isFinished }

    override fun receipt(operation: OperationID): CommandReceipt? = receipts[operation]?.value

    override suspend fun close(reason: SessionCloseReason): Unit = closeNow(reason)

    override fun closeNow(reason: SessionCloseReason) {
        if (closed) return
        closed = true
        scope.cancel()
        receipts.values.forEach { receipt ->
            if (!receipt.value.isFinished) receipt.value = receipt.value.copy(stage = CommandStage.OutcomeUnknown)
        }
        mutableSnapshots.value = mutableSnapshots.value.copy(
            revision = mutableSnapshots.value.revision.next(),
            connection = ConnectionState.Disconnected(reason),
            authority = ControlAuthority.Unavailable(UnavailableReason.Link),
        )
    }
}

private fun paramFor(key: SettingKey): PixboomParam? = when (key) {
    SettingKey.FRAME_RATE -> PixboomParam.FPS
    SettingKey.SHUTTER -> PixboomParam.SHUTTER
    SettingKey.APERTURE -> PixboomParam.IRIS
    SettingKey.ISO -> PixboomParam.ISO
    SettingKey.WHITE_BALANCE -> PixboomParam.WHITE_BALANCE
    else -> null
}

/** Etykieta kamery ("180.0°", "5500K+00.0CC", "1.8") jako wartość OpenCine; null, gdy nieczytelna. */
public fun settingValue(param: PixboomParam, label: String): SettingValue? {
    val text = label.trim()
    return when (param) {
        PixboomParam.FPS -> text.toDoubleOrNull()?.let(Rational::frameRate)?.let(SettingValue::FrameRate)
        PixboomParam.SHUTTER -> text.removeSuffix("°").toDoubleOrNull()
            ?.let { SettingValue.Shutter(ShutterValue.Angle(it)) }
        PixboomParam.IRIS -> text.removePrefix("T").toDoubleOrNull()?.let(SettingValue::Aperture)
        PixboomParam.ISO -> text.toIntOrNull()?.let { SettingValue.Iso(ISOValue.Manual(it)) }
        PixboomParam.WHITE_BALANCE -> text.substringBefore('K').substringBefore('k').toIntOrNull()
            ?.let { SettingValue.WhiteBalance(WhiteBalanceValue.Kelvin(it)) }
        PixboomParam.RESOLUTION -> null
    }
}

internal fun pixboomSnapshot(
    session: CameraSessionID,
    device: CameraDeviceID,
    epoch: ControlEpoch,
    previous: CameraSnapshot,
    link: LinkStatus,
    state: PixboomState?,
    now: MonotonicInstant,
): CameraSnapshot {
    fun <T : Any> reported(value: T?): ObservedValue<T> =
        if (value == null) ObservedValue.unknown else ObservedValue(value, ObservationOrigin.CAMERA_REPORTED, now)

    val descriptors = mutableListOf<SettingDescriptor>()
    val settings = mutableMapOf<SettingKey, ObservedValue<SettingValue>>()
    if (state != null) {
        for (param in PixboomParam.entries) {
            val group = state.params[param] ?: continue
            val choices = group.options.filterNot { it.disabled }.mapNotNull { settingValue(param, it.label) }
            val current = group.value?.let { settingValue(param, it) }
            val key = current?.key ?: choices.firstOrNull()?.key ?: continue
            val usable = group.enabled && state.canAdjustParams
            descriptors += SettingDescriptor(
                key = key,
                domain = SettingDomain(choices),
                availability = if (usable) Availability.Available else Availability.Unavailable(
                    if (state.isRecording == true) UnavailableReason.RecordingActive else UnavailableReason.Busy,
                ),
            )
            settings[key] = reported(current)
        }
        descriptors += SettingDescriptor(SettingKey.RECORDING)
    }
    // Rewizja rośnie tylko, gdy zmienia się zestaw możliwości — inaczej każda ramka unieważniałaby komendy.
    val candidate = CapabilitySnapshot(previous.capabilities.revision, descriptors)
    val capabilities = if (candidate.descriptors == previous.capabilities.descriptors) {
        previous.capabilities
    } else {
        candidate.copy(revision = previous.capabilities.revision.next())
    }

    val gigabyte = 1_000_000_000.0
    val storage: StorageStatus = if (state?.storageFreeGb == null) ObservedValue.unknown else reported(
        listOf(
            StorageVolume(
                id = "media",
                freeBytes = reported((state.storageFreeGb * gigabyte).toLong()),
                totalBytes = reported(state.storageTotalGb?.let { (it * gigabyte).toLong() }),
            ),
        ),
    )
    return CameraSnapshot(
        session = session,
        epoch = epoch,
        revision = previous.revision.next(),
        device = device,
        connection = when {
            link == LinkStatus.DISCONNECTED || link == LinkStatus.STOPPED -> ConnectionState.Recovering(ConnectionAttemptID())
            state == null -> ConnectionState.Connecting(ConnectionAttemptID(), ConnectionPhase.NEGOTIATING)
            else -> ConnectionState.Ready
        },
        authority = when (link) {
            LinkStatus.CONTROLLING -> ControlAuthority.Owner
            LinkStatus.OCCUPIED -> ControlAuthority.ReadOnly
            else -> ControlAuthority.Unavailable(UnavailableReason.Link)
        },
        capabilities = capabilities,
        settings = settings,
        recording = reported(state?.isRecording?.let { if (it) RecordingState.RECORDING else RecordingState.IDLE }),
        storage = storage,
    )
}
