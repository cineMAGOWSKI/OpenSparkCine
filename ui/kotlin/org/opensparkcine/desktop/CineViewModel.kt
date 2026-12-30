package org.opensparkcine.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.opencapture.monitorui.MonitorAssistTool
import com.opencapture.monitorui.MonitorGuideAspect
import com.opencapture.opencine.core.CameraCommand
import com.opencapture.opencine.core.CameraCommandIntent
import com.opencapture.opencine.core.CommandPreconditions
import com.opencapture.opencine.core.CommandStage
import com.opencapture.opencine.core.SessionCloseReason
import com.opencapture.opencine.media.MonitorAnamorphicDesqueeze
import com.opencapture.opencine.media.MonitorDesqueezeDirection
import com.opencapture.opencine.media.MonitorPeakingColor
import com.opencapture.opencine.media.MonitorZebraPaint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.opensparkcine.pixboom.Clip
import org.opensparkcine.pixboom.LinkStatus
import org.opensparkcine.pixboom.MAX_ATTEMPTS
import org.opensparkcine.pixboom.reconnectDelayMillis
import org.opensparkcine.pixboom.OutputFormat
import org.opensparkcine.pixboom.OutputPorts
import org.opensparkcine.pixboom.ProjectRate
import org.opensparkcine.pixboom.RecordMode
import org.opensparkcine.pixboom.PixboomCameraSession
import org.opensparkcine.pixboom.PixboomClient
import org.opensparkcine.pixboom.PixboomException
import org.opensparkcine.pixboom.PixboomParam
import org.opensparkcine.pixboom.PixboomState
import kotlin.math.roundToInt
import org.opensparkcine.pixboom.settingValue
import java.io.IOException

/** Monitoring assists. They only affect this app; the camera does not know about them. */
data class AssistSettings(
    val grid: Boolean = false,
    val cross: Boolean = false,
    val guidesOn: Boolean = false,
    val guides: Set<MonitorGuideAspect> = setOf(MonitorGuideAspect.CINEMA),
    val falseColor: Boolean = false,
    val zebra: Boolean = false,
    val peaking: Boolean = false,
    val histogram: Boolean = false,
    val mirror: Boolean = false,
    val desqueezeOn: Boolean = false,
    val desqueeze: Double = 1.33,
    val desqueezeCustom: Boolean = false,
    val desqueezeVertical: Boolean = false,
    val pseudoLog: Boolean = false,
    val guideMask: Boolean = true,
    val zebraLevel: Int = 95,
    val zebraColor: MonitorZebraPaint = MonitorZebraPaint.AMBER,
    val peakingSensitivity: Int = 85,
    val peakingColor: MonitorPeakingColor = MonitorPeakingColor.RED,
    val logHighlights: Int = 50,
    val logShadows: Int = 50,
    val logLift: Int = 50,
    val falseColorKey: Boolean = true,
    val falseColorStrength: Int = 100,
    val keyOpacity: Int = 80,
    /** Where the false color key sits, as a part of the free space over the picture. */
    val keyX: Float = 0.5f,
    val keyY: Float = 0.18f,
    val timerMode: TimerMode = TimerMode.REAL,
    val timerRate: ProjectRate = ProjectRate.FILM,
    /** The operator sets the iris on the lens; the camera cannot tell us. */
    val irisRing: Boolean = false,
    /** Size of the whole interface, in percent. */
    val uiScale: Int = 100,
    /** The media library makes missing thumbnails by itself; it plays clips on the camera. */
    val autoThumbnails: Boolean = false,
    val checkUpdates: Boolean = true,
    val downloadUpdates: Boolean = true,
) {
    val zebraArgb: Int get() = argb(zebraColor.rgb)
    val peakingArgb: Int get() = argb(peakingColor.rgb)

    private fun argb(rgb: Triple<Double, Double, Double>): Int = (0xFF shl 24) or
        ((rgb.first * 255).toInt() shl 16) or ((rgb.second * 255).toInt() shl 8) or (rgb.third * 255).toInt()

    val direction: MonitorDesqueezeDirection
        get() = if (desqueezeVertical) MonitorDesqueezeDirection.VERTICAL else MonitorDesqueezeDirection.HORIZONTAL

    val desqueezeLabel: String get() = MonitorAnamorphicDesqueeze.label(desqueeze)

    /** The shape the picture is shown in, from the shape the camera sends. */
    fun presentedAspect(source: Float): Float =
        MonitorAnamorphicDesqueeze.aspect(source, desqueezeOn, desqueeze, direction) ?: source

    fun encode(): String = listOf(
        grid, cross, guidesOn, guides.joinToString(",") { it.name }, falseColor, zebra, peaking, histogram, mirror,
        desqueezeOn, desqueeze, desqueezeCustom, desqueezeVertical, pseudoLog,
        guideMask, zebraLevel, zebraColor.name, peakingSensitivity, peakingColor.name, logHighlights, logShadows, logLift,
        falseColorKey, falseColorStrength, keyOpacity, keyX, keyY, timerMode.name, timerRate.name, irisRing, uiScale,
        autoThumbnails, checkUpdates, downloadUpdates,
    ).joinToString(";")

    fun isOn(tool: MonitorAssistTool): Boolean = when (tool) {
        MonitorAssistTool.FALSE -> falseColor
        MonitorAssistTool.PEAK -> peaking
        MonitorAssistTool.ZEBRA -> zebra
        MonitorAssistTool.HISTO -> histogram
        MonitorAssistTool.GUIDES -> guidesOn
        MonitorAssistTool.GRID -> grid
        MonitorAssistTool.CROSS -> cross
        MonitorAssistTool.DESQ -> desqueezeOn
        MonitorAssistTool.MIRROR -> mirror
        MonitorAssistTool.LUT -> pseudoLog
        else -> false
    }

    fun toggled(tool: MonitorAssistTool): AssistSettings = when (tool) {
        MonitorAssistTool.FALSE -> copy(falseColor = !falseColor)
        MonitorAssistTool.PEAK -> copy(peaking = !peaking)
        MonitorAssistTool.ZEBRA -> copy(zebra = !zebra)
        MonitorAssistTool.HISTO -> copy(histogram = !histogram)
        MonitorAssistTool.GUIDES -> copy(guidesOn = !guidesOn)
        MonitorAssistTool.GRID -> copy(grid = !grid)
        MonitorAssistTool.CROSS -> copy(cross = !cross)
        MonitorAssistTool.DESQ -> copy(desqueezeOn = !desqueezeOn)
        MonitorAssistTool.MIRROR -> copy(mirror = !mirror)
        MonitorAssistTool.LUT -> copy(pseudoLog = !pseudoLog)
        else -> this
    }

    companion object {
        /** What [encode] wrote; the defaults for anything else. */
        fun decode(text: String?): AssistSettings = runCatching {
            val f = text!!.split(";")
            AssistSettings(
                f[0].toBoolean(), f[1].toBoolean(), f[2].toBoolean(),
                f[3].split(",").filter { it.isNotEmpty() }.map(MonitorGuideAspect::valueOf).toSet(),
                f[4].toBoolean(), f[5].toBoolean(), f[6].toBoolean(), f[7].toBoolean(), f[8].toBoolean(),
                f[9].toBoolean(), MonitorAnamorphicDesqueeze.snap(f[10].toDouble()), f[11].toBoolean(),
                f[12].toBoolean(), f[13].toBoolean(),
                // Added later: older saved text simply ends before these.
                f.getOrNull(14)?.toBoolean() ?: true,
                f.getOrNull(15)?.toInt() ?: 95,
                f.getOrNull(16)?.let(MonitorZebraPaint::valueOf) ?: MonitorZebraPaint.AMBER,
                f.getOrNull(17)?.toInt() ?: 85,
                f.getOrNull(18)?.let(MonitorPeakingColor::valueOf) ?: MonitorPeakingColor.RED,
                f.getOrNull(19)?.toInt() ?: 50,
                f.getOrNull(20)?.toInt() ?: 50,
                f.getOrNull(21)?.toInt() ?: 50,
                f.getOrNull(22)?.toBoolean() ?: true,
                f.getOrNull(23)?.toInt() ?: 100,
                f.getOrNull(24)?.toInt() ?: 80,
                f.getOrNull(25)?.toFloat() ?: 0.5f,
                f.getOrNull(26)?.toFloat() ?: 0.18f,
                f.getOrNull(27)?.let(TimerMode::valueOf) ?: TimerMode.REAL,
                f.getOrNull(28)?.let(ProjectRate::valueOf) ?: ProjectRate.FILM,
                f.getOrNull(29)?.toBoolean() ?: false,
                f.getOrNull(30)?.toInt() ?: 100,
                f.getOrNull(31)?.toBoolean() ?: false,
                f.getOrNull(32)?.toBoolean() ?: true,
                f.getOrNull(33)?.toBoolean() ?: true,
            )
        }.getOrDefault(AssistSettings())
    }
}

class CineViewModel(val client: PixboomClient = PixboomClient()) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val session = PixboomCameraSession(client)

    var link by mutableStateOf(LinkStatus.CONNECTING)
        private set
    var state by mutableStateOf(client.state.value)
        private set
    var frame by mutableStateOf<ImageBitmap?>(null)
        private set
    var histogram by mutableStateOf<IntArray?>(null)
        private set
    var assists by mutableStateOf(AssistSettings())
    var message by mutableStateOf<String?>(null)
        private set
    var recordBusy by mutableStateOf(false)
        private set
    private var busy = false
    var firmware by mutableStateOf<String?>(null)
        private set
    var outputFormats by mutableStateOf(emptyMap<OutputPorts, List<OutputFormat>>())
        private set
    /** Screen state that outlives a recomposition of the monitor. */
    var settingsOpen by mutableStateOf(false)
    /** The interface lock: also blocks the keyboard shortcuts. */
    var locked by mutableStateOf(false)
    var openedClip by mutableStateOf<String?>(null)
    /** Starred clips; kept until the app closes. */
    var favorites by mutableStateOf(emptySet<String>())
    var previewFps by mutableStateOf<Int?>(null)
        private set

    private var lastJpeg: ByteArray? = null

    /** The preview gave up; [retry] starts it again. */
    var connection by mutableStateOf(client.connection.value)
        private set

    /** The take being recorded, or the last one. */
    var take by mutableStateOf<Take?>(null)
        private set

    private fun follow(before: PixboomState?, after: PixboomState?) {
        val running = take?.takeIf { it.ended == null }
        when {
            // The link dropped mid take: keep counting, but no longer claim to be exact.
            after?.isRecording == null -> if (running != null) take = running.copy(partial = true)
            after.isRecording == true && running == null -> {
                val fps = current(after, PixboomParam.FPS)?.let { Regex("\\d+(\\.\\d+)?").find(it)?.value?.toDouble() }
                take = Take(System.nanoTime(), captureFps = fps, partial = before?.isRecording != false)
            }
            after.isRecording == false && running != null -> take = running.copy(ended = System.nanoTime())
        }
    }
    var previewStopped by mutableStateOf(false)
        private set
    private val previewRound = MutableStateFlow(0)

    /** The platform's part of reconnecting: joining the camera's Wi-Fi again if it was dropped. */
    var rejoinNetwork: () -> Unit = {}

    /** Name of the Wi-Fi the camera was last found on, or the name it ships with. */
    var cameraNetwork by mutableStateOf(CAMERA_SSID)

    /** What the platform knows of this device's Wi-Fi; it words the connection card. */
    var wifi by mutableStateOf(WifiState.UNKNOWN)
        private set

    /** Arriving on the camera's network starts a fresh round of attempts, also after giving up. */
    fun wifiChanged(state: WifiState) {
        if (state == wifi) return
        wifi = state
        if (state == WifiState.CAMERA_NETWORK) client.reconnect()
    }

    /** Where the platform keeps the assists between launches. */
    var saveAssists: (String) -> Unit = {}

    /** Set by the platform; null where the app does not update itself. */
    var updater: Updater? = null

    /** Set by the platform; keeps a picture of every clip played. */
    var thumbnails = ClipThumbnails()
    private var watchedClip: String? = null
    private var watchedSince = 0L
    private val pictured = mutableSetOf<String>()

    /**
     * One thumbnail per clip, from the first settled frame seen; it is never taken again. The wait
     * after a clip changes keeps a late frame of the previous one out.
     */
    private fun picture(jpeg: ByteArray, aspect: Double?) {
        if (thumbnailMaker.running) return
        val clip = state?.takeIf { it.isPlaybackMode }?.playback?.selectedFile?.takeIf { it.isNotEmpty() } ?: return
        if (clip in pictured) return
        val now = System.nanoTime()
        if (clip != watchedClip) {
            watchedClip = clip
            watchedSince = now
        }
        if (now - watchedSince < 700_000_000L) return
        pictured.add(clip)
        if (thumbnails.has(clip)) return
        val store = thumbnails
        scope.launch {
            val written = withContext(Dispatchers.IO) {
                thumbnailJpeg(jpeg, aspect)?.let { store.write(clip, it) } == true
            }
            if (written) store.changed(clip)
        }
    }

    private val thumbnailMaker = ThumbnailMaker(client, scope)

    /** How far [makeThumbnails] is; null when it is not running. */
    val thumbnailRun: ThumbnailRun? get() = thumbnailMaker.run

    /** Pictures every clip without one, newest first. Holds the command gate while it runs. */
    fun makeThumbnails() {
        autoHeld = false
        val missing = missingThumbnails()
        if (missing.isEmpty()) return
        if (busy) return flash("Camera is busy, try again")
        run(missing)
    }

    /** Set by Stop, or by a run that got no picture; until playback is entered again. */
    private var autoHeld = false

    /**
     * Called while the library is on screen: carries on where an earlier run ended and picks up
     * clips recorded since. Silent when there is nothing to do or the camera is busy.
     */
    fun autoMakeThumbnails() {
        if (!assists.autoThumbnails || autoHeld || busy || openedClip != null || thumbnailMaker.running) return
        val missing = missingThumbnails().filterNot { it.name in thumbnailMaker.pictureless }
        if (missing.isNotEmpty()) run(missing)
    }

    private fun missingThumbnails(): List<Clip> = state?.takeIf { it.isPlaybackMode }?.playback?.files.orEmpty()
        .filterNot { thumbnails.has(it.name) }.sortedByDescending { it.recordTime }

    fun clearThumbnails() {
        if (thumbnailMaker.running) return
        thumbnails.clear()
        pictured.clear()
        watchedClip = null
        thumbnailMaker.pictureless.clear()
        autoHeld = false
    }

    private fun run(missing: List<Clip>) {
        busy = true
        thumbnailMaker.start(missing, thumbnails) { message, failure ->
            busy = false
            if (thumbnailMaker.gaveUp) autoHeld = true
            when (failure) {
                is PixboomException -> flash(errorText(failure.code, failure.message))
                is IOException -> flash("Connection error: ${failure.message}")
                else -> message?.let(::flash)
            }
        }
    }

    /** Stops [makeThumbnails] and then runs [after], once the camera is free again. */
    fun stopThumbnails(after: (() -> Unit)? = null) {
        // No [after] means the operator pressed Stop.
        if (after == null) autoHeld = true
        val stopping = thumbnailMaker.stop {
            if (after != null) after() else if (state?.playback?.isPlaying == true) togglePlay()
        }
        if (!stopping) after?.invoke()
    }
    fun start() {
        client.start()
        updater?.watch({ assists }, ::flash)
        scope.launch {
            client.link.collect {
                link = it
                if (it == LinkStatus.CONTROLLING) {
                    firmware = client.firmware()
                    outputFormats = client.outputFormats()
                }
            }
        }
        scope.launch {
            client.state.collect {
                follow(state, it)
                state = it
                // Leaving playback (also from the camera body) closes the player.
                if (it != null && !it.isPlaybackMode) {
                    openedClip = null
                    autoHeld = false
                }
            }
        }
        scope.launch { client.connection.collect { connection = it } }
        scope.launch { runPreview() }
    }

    /**
     * The MJPEG stream stays open for as long as we control the camera: the camera only encodes
     * JPEGs while a stream client is connected, so paused snapshots need it too.
     */
    private suspend fun runPreview() = coroutineScope {
        launch {
            client.link.map { it == LinkStatus.CONTROLLING }.distinctUntilChanged()
                .combine(previewRound) { active, _ -> active }.collectLatest { active ->
                previewStopped = false
                if (!active) {
                    frame = null
                    histogram = null
                    lastJpeg = null
                    previewFps = null
                    return@collectLatest
                }
                var frames = 0
                var since = System.nanoTime()
                var failures = 0
                while (failures < MAX_ATTEMPTS) {
                    val opened = System.nanoTime()
                    var received = false
                    try {
                        var last = 0L
                        var resumed = 0L
                        client.liveFrames().map { jpeg ->
                            val now = System.nanoTime()
                            if (now - last > STREAM_SILENCE_NANOS) resumed = now
                            last = now
                            jpeg to now
                        }.conflate().collect { (it, arrived) ->
                            thumbnailMaker.offer(it, arrived, resumed)
                            received = true
                            frames++
                            val elapsed = System.nanoTime() - since
                            if (elapsed >= 1_000_000_000) {
                                previewFps = (frames * 1e9 / elapsed).roundToInt()
                                frames = 0
                                since = System.nanoTime()
                            }
                            if (!isPaused(client.state.value)) show(it)
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        // Whatever broke the stream, open a new one; the preview must never stay dead.
                    }
                    previewFps = null
                    // A frozen picture would pass for a live one. A paused clip keeps its frame.
                    if (!isPaused(client.state.value)) {
                        frame = null
                        histogram = null
                    }
                    failures = if (received && System.nanoTime() - opened > 10_000_000_000L) 1 else failures + 1
                    if (failures < MAX_ATTEMPTS) delay(reconnectDelayMillis(failures))
                }
                previewStopped = true
            }
        }
        client.state.map { state ->
            state?.takeIf(::isPaused)?.let { Triple(it.playback.currentFrames, it.frameGeneration, it.playback.selectedFile) }
        }.distinctUntilChanged().collectLatest { position ->
            if (position == null) return@collectLatest
            repeat(20) {
                val jpeg = try {
                    client.snapshot(position.first, position.second)
                } catch (_: IOException) {
                    null
                }
                if (jpeg != null) {
                    show(jpeg)
                    return@collectLatest
                }
                delay(150)
            }
        }
    }

    private fun isPaused(state: PixboomState?): Boolean =
        state != null && state.isPlaybackMode && !state.playback.isPlaying

    private suspend fun show(jpeg: ByteArray) {
        lastJpeg = jpeg
        picture(jpeg, state?.pictureAspect)
        val settings = assists
        val aspect = state?.pictureAspect
        val result = withContext(Dispatchers.Default) { renderFrame(jpeg, aspect, settings) } ?: return
        frame = result.image
        histogram = result.histogram
    }

    fun updateAssists(value: AssistSettings) {
        assists = value
        saveAssists(value.encode())
        // A paused clip sends no new frame, so redraw the last one.
        lastJpeg?.let { jpeg -> scope.launch { show(jpeg) } }
    }

    // ---- commands ----

    private fun command(block: suspend () -> Unit) {
        if (busy) return flash("Camera is busy, try again")
        busy = true
        launchCommand(block) { busy = false }
    }

    private fun launchCommand(block: suspend () -> Unit, done: () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (error: PixboomException) {
                flash(errorText(error.code, error.message))
            } catch (error: IOException) {
                flash("Connection error: ${error.message}")
            } finally {
                done()
            }
        }
    }

    /** A short message from the platform. */
    fun notice(text: String) = flash(text)

    private fun flash(text: String) {
        message = text
        scope.launch {
            delay(3_000)
            if (message == text) message = null
        }
    }

    fun setParameter(param: PixboomParam, label: String) {
        val option = state?.params?.get(param)?.options?.firstOrNull { it.label == label && !it.disabled } ?: return
        val index = option.index
        // Two labels can read as one OpenCine value (white balance drops the tint); send those by index.
        val value = settingValue(param, option.label)?.takeIf { wanted ->
            state?.params?.get(param)?.options?.count { settingValue(param, it.label) == wanted } == 1
        }
        command {
            if (value == null) {
                client.setParameter(param, index)
            } else {
                val snapshot = session.snapshots.value
                val receipt = session.submit(
                    CameraCommand(CameraCommandIntent.Set(value), CommandPreconditions(snapshot)),
                )
                if (receipt.stage != CommandStage.Confirmed) flash("The camera did not confirm the change")
            }
        }
    }

    fun autoWhiteBalance() = command { client.autoWhiteBalance() }

    fun setRecordMode(mode: RecordMode) = command { client.setRecordMode(mode) }

    fun setCameraId(id: Char) = command { client.setCameraId(id) }

    fun setOutputPorts(ports: OutputPorts) {
        // Keep the current signal format if these outputs offer it, else take their first one.
        val offered = outputFormats[ports].orEmpty()
        val format = offered.firstOrNull { it.label == state?.outputFormat } ?: offered.firstOrNull()
        if (ports != OutputPorts.OFF && format == null) return flash("The camera did not list any formats")
        command { client.setOutputPorts(ports, format?.index) }
    }

    fun setOutputFormat(format: OutputFormat) = command { client.setOutputFormat(format.index) }

    fun toggleRecord() {
        val button = state?.takeUnless { it.isPlaybackMode }?.recordButton() ?: return
        // Record and stop have their own gate: a setting still waiting for the camera must not hold them.
        if (recordBusy) return
        recordBusy = true
        launchCommand({ client.record(button.command) }) { recordBusy = false }
    }

    fun setMode(playback: Boolean) {
        if (state?.isPlaybackMode == playback) return
        stopThumbnails { command { client.setMode(if (playback) "playback" else "live") } }
    }

    /**
     * Loads a clip and plays it. The camera renders no picture for a clip loaded while paused,
     * so a clip that does not start by itself has to be started.
     */
    fun openClip(clip: Clip) {
        if (thumbnailMaker.running) return stopThumbnails { openClip(clip) }
        openedClip = clip.name
        command {
            client.loadClip(clip.index)
            val loaded = withTimeoutOrNull(3_000) { client.state.first { it?.playback?.selectedFile == clip.name } }
            if (loaded != null && !loaded.playback.isPlaying) client.play()
        }
    }

    fun togglePlay() {
        val playing = state?.playback?.isPlaying ?: return
        command { if (playing) client.pause() else client.play() }
    }

    fun step(forward: Boolean) {
        val playback = state?.playback ?: return
        command {
            if (playback.isPlaying && forward) {
                client.fastForward(if (playback.speed == 1) 2 else if (playback.speed == 2) 4 else 1)
            } else if (!playback.isPlaying) {
                client.step(forward)
            }
        }
    }

    fun seek(position: Long) {
        val playback = state?.playback ?: return
        command { client.seek(position, playback.totalFrames) }
    }

    fun retry() {
        rejoinNetwork()
        client.retry()
        if (previewStopped) previewRound.value++
    }

    fun close() {
        session.closeNow(SessionCloseReason.REQUESTED)
        client.close()
        scope.cancel()
    }

    private fun errorText(code: String, fallback: String?): String = when (code) {
        "NO_CONTROL" -> "No control of the camera"
        "RECORDING_LOCKED" -> "Stop recording first"
        "PARAMETER_LOCKED" -> "Setting is locked"
        "PARAMETER_UNAVAILABLE", "OPTION_UNAVAILABLE" -> "Option not available"
        "MODE_SWITCH_FORBIDDEN", "MODE_SWITCH_FAILED" -> "Cannot switch mode"
        "RECORD_START_FAILED" -> "Could not start recording"
        "RECORD_STOP_FAILED" -> "Could not stop recording"
        "CAMERA_TRANSITION_BUSY" -> "Camera is switching views, try again"
        "HALF_PRESS_ACTIVE" -> "Release the HALF button on the camera"
        "CLIENT_LIMIT_REACHED" -> "Another device is controlling the camera"
        else -> "Camera: ${fallback ?: code}"
    }
}