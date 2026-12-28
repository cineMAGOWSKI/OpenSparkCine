package org.opensparkcine.desktop

// The operator screen is composed from OpenCine `monitor-ui` components and laid out by its
// Field Monitor geometry. The slot arrangement follows OpenCine's MonitorScreen (Apache-2.0).

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.CompositionLocalProvider
import com.opencapture.monitorui.settings.MonitorSettingsActionPill
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.opencapture.monitorui.MonitorAppTheme
import com.opencapture.monitorui.MonitorAspectGuideFrames
import com.opencapture.monitorui.MonitorAssistPalette
import com.opencapture.monitorui.settings.MonitorSettingsSwitchInlineRow
import com.opencapture.monitorui.MonitorAssistTool
import com.opencapture.monitorui.MonitorAssistToolGlyph
import com.opencapture.monitorui.MonitorCameraValues
import com.opencapture.monitorui.MonitorDisplayButton
import com.opencapture.monitorui.MonitorFeedCrosshair
import com.opencapture.monitorui.MonitorFeedGrid
import com.opencapture.monitorui.MonitorFieldLayout
import com.opencapture.monitorui.MonitorGuideAspect
import com.opencapture.monitorui.MonitorGuideCustomRatio
import com.opencapture.monitorui.MonitorIcon
import com.opencapture.monitorui.MonitorLayoutPolicy
import com.opencapture.monitorui.MonitorMaterial
import com.opencapture.monitorui.MonitorPalette
import com.opencapture.monitorui.MonitorQuickControl
import com.opencapture.monitorui.MonitorRecordLamp
import com.opencapture.monitorui.MonitorRecordingBorder
import com.opencapture.monitorui.MonitorRect
import com.opencapture.monitorui.MonitorScopeRect
import com.opencapture.monitorui.MonitorStatusChrome
import com.opencapture.monitorui.MonitorStatusPresentation
import com.opencapture.monitorui.MonitorSystemControls
import com.opencapture.monitorui.MonitorSystemControlsVisibility
import com.opencapture.monitorui.MonitorTelemetry
import com.opencapture.monitorui.MonitorToolUsageState
import com.opencapture.monitorui.MonitorTypography
import com.opencapture.monitorui.MonitorValue
import com.opencapture.monitorui.MonitorValueDrum
import com.opencapture.monitorui.monitorMaterial
import com.opencapture.monitorui.monitorReadoutShadow
import org.opensparkcine.pixboom.LinkStatus
import org.opensparkcine.pixboom.PixboomParam
import org.opensparkcine.pixboom.PixboomState
import org.opensparkcine.pixboom.shortResolution
import org.opensparkcine.pixboom.WhiteBalanceLabel
import kotlin.math.abs

/** Opens the platform's reader of the camera Wi-Fi screen; null where there is none (the Windows app). */
internal val LocalScanWifiQr = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Opens the system's Wi-Fi list; null where the app does not offer it. */
internal val LocalWifiSettings = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Panels opened over the monitor. */
private sealed interface Panel {
    data class Parameter(val param: PixboomParam) : Panel
    data class Tool(val tool: MonitorAssistTool) : Panel
}

private val TOOLS = listOf(
    MonitorAssistTool.FALSE, MonitorAssistTool.PEAK, MonitorAssistTool.ZEBRA, MonitorAssistTool.HISTO,
    MonitorAssistTool.GUIDES, MonitorAssistTool.GRID, MonitorAssistTool.CROSS, MonitorAssistTool.DESQ,
    MonitorAssistTool.MIRROR, MonitorAssistTool.LUT,
)

@Composable
fun CineScreen(model: CineViewModel) {
    // Scaling the density shrinks or grows every control, and gives the layout the matching room.
    val density = LocalDensity.current
    val scaled = Density(density.density * model.assists.uiScale / 100f, density.fontScale)
    CompositionLocalProvider(LocalDensity provides scaled) {
        ScaledScreen(model)
    }
}

@Composable
private fun ScaledScreen(model: CineViewModel) {
    MonitorAppTheme {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
            val width = maxWidth.value
            val height = maxHeight.value
            ProvideWindowConfiguration(width.toInt(), height.toInt()) {
                val state = model.state
                if (state?.isPlaybackMode == true) {
                    MediaScreen(model, state)
                } else if (model.settingsOpen) {
                    SettingsScreen(model) { model.settingsOpen = false }
                } else {
                    LiveScreen(model, width, height)
                }
                // Over every page: a refused command must be seen wherever it was sent from.
                model.message?.let { Toast(it) }
            }
        }
    }
}

@Composable
private fun LiveScreen(model: CineViewModel, width: Float, height: Float) {
    val state = model.state
    var panel by remember { mutableStateOf<Panel?>(null) }
    val locked = model.locked
    var clean by remember { mutableStateOf(false) }
    // The operator put the connection card away to work without a camera.
    var noticeHidden by remember { mutableStateOf(false) }
    LaunchedEffect(model.link) { if (model.link == LinkStatus.CONTROLLING) noticeHidden = false }
    var usage by remember { mutableStateOf(MonitorToolUsageState()) }

    val aspect = state?.pictureAspect?.toFloat() ?: (16f / 9f)
    val layout = MonitorLayoutPolicy.fieldMonitor(width, height, sourceAspect = aspect)
    val connected = model.link == LinkStatus.CONTROLLING && state != null

    Box(Modifier.fillMaxSize()) {
        Picture(model, layout.picture)
        if (model.assists.sideShade) SideShade(layout, width, clean)

        if (!clean) {
            Status(model, layout) { if (!locked) panel = Panel.Parameter(it) }

            Box(Modifier.frame(layout.telemetry)) {
                LinkTelemetry(model, connected)
            }

            Box(
                Modifier.frame(layout.values).wrapContentHeight(Alignment.Bottom, unbounded = true)
                    .alpha(if (panel != null) 0f else if (locked) .4f else 1f),
                contentAlignment = Alignment.BottomCenter,
            ) {
                CaptureValues(model, enabled = connected && !locked) { panel = it }
            }

            Box(Modifier.frame(layout.assists)) {
                AssistTools(model, locked, usage, { usage = it }) { panel = Panel.Tool(it) }
            }
        }

        if (!noticeHidden) {
            LinkNotice(model, onSettings = { panel = null; model.settingsOpen = true }, onHide = { noticeHidden = true })
        }

        MonitorSystemControls(
            layout,
            // A cleared screen keeps only record and DISP.
            MonitorSystemControlsVisibility(lock = !clean, settings = !clean, media = !clean),
            lock = { ChromeButton(MonitorIcon.LOCK, "Lock controls", selected = locked) { model.locked = !model.locked; panel = null } },
            settings = {
                ChromeButton(MonitorIcon.SETTINGS, "Settings", enabled = !locked && state?.isRecording != true) {
                    panel = null
                    model.settingsOpen = true
                }
            },
            media = {
                ChromeButton(MonitorIcon.FILM, "Media", enabled = connected && !locked && state?.isRecording != true) {
                    panel = null
                    model.setMode(playback = true)
                }
            },
            record = { RecordButton(model, layout.record.width, enabled = connected && !locked) },
            display = {
                MonitorDisplayButton(clean, layout.display.width, layout.display.height, enabled = !locked, onClick = {
                    clean = !clean
                    panel = null
                })
            },
        )

        LiveHistogram(
            model,
            Modifier.offset((layout.values.x + 8f).dp, maxOf(layout.status.maxY + 8f, minOf(layout.values.y, layout.assists.y) - 108f).dp)
                .size(220.dp, 92.dp),
        )

        MonitorRecordingBorder(state?.isRecording)
        // With the screen cleared the status row is gone; a running take still has to be seen.
        if (clean && state?.isRecording == true) {
            RecordStatus(model, Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
        }
        if (connected && model.previewStopped) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MonitorSettingsActionPill("Preview stopped - retry") { model.retry() }
            }
        }

        panel?.takeUnless { locked }?.let { open ->
            PanelHost(model, layout, open) { panel = null }
        }
    }
}

// These two read values that change with the picture, so only they recompose, not the whole monitor.
@Composable
private fun LinkTelemetry(model: CineViewModel, connected: Boolean) {
    MonitorTelemetry(
        signalBars = if (connected) 4 else 0,
        fps = model.previewFps?.toString() ?: "--",
        phonePercent = null,
        cameraPercent = -1,
        horizontal = false,
        showsPower = false,
    )
}

@Composable
private fun LiveHistogram(model: CineViewModel, modifier: Modifier) {
    if (model.assists.histogram) model.histogram?.let { Histogram(it, modifier) }
}

internal fun Modifier.frame(rect: MonitorRect): Modifier =
    offset(rect.x.dp, rect.y.dp).size(rect.width.dp, rect.height.dp)

/** Keeps the side buttons legible over a bright picture. */
@Composable
private fun SideShade(layout: MonitorFieldLayout, width: Float, clean: Boolean) {
    val shade = Color.Black.copy(alpha = .6f)
    if (!clean) {
        Box(Modifier.width((layout.lock.x + layout.lock.width + 8f).dp).fillMaxHeight().background(shade))
    }
    val from = minOf(layout.record.x, if (clean) layout.display.x else layout.settings.x) - 8f
    Box(Modifier.offset(from.dp).width((width - from).dp).fillMaxHeight().background(shade))
}

/** Live picture with the framing assists drawn over it. */
@Composable
private fun Picture(model: CineViewModel, rect: MonitorRect) {
    val image = model.frame ?: return
    val assists = model.assists
    val pictureAspect = assists.presentedAspect(image.width.toFloat() / image.height)
    var w = rect.width
    var h = w / pictureAspect
    if (h > rect.height) {
        h = rect.height
        w = h * pictureAspect
    }
    val fitted = MonitorRect(rect.x + (rect.width - w) / 2f, rect.y + (rect.height - h) / 2f, w, h)

    Box(Modifier.frame(fitted)) {
        Image(
            image, "Live view",
            Modifier.fillMaxSize().graphicsLayer { scaleX = if (assists.mirror) -1f else 1f },
            contentScale = ContentScale.FillBounds,
        )
        val density = LocalDensity.current.density
        val feed = MonitorScopeRect(0f, 0f, fitted.width * density, fitted.height * density)
        if (assists.grid) MonitorFeedGrid(feed)
        if (assists.cross) MonitorFeedCrosshair(feed)
        if (assists.guidesOn) MonitorAspectGuideFrames(assists.guides, feed, maskEnabled = assists.guideMask)

        // What is changing the picture, spelled out, so a squeeze is never on without saying so.
        val active = listOfNotNull(
            if (assists.desqueezeOn) "DE-SQ ${assists.desqueezeLabel}${if (assists.desqueezeVertical) " vertical" else ""}" else null,
            if (assists.pseudoLog && !assists.falseColor) "PSEUDO LOG" else null,
        )
        Column(
            Modifier.align(Alignment.TopCenter).padding(top = 52.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (active.isNotEmpty()) {
                Text(
                    active.joinToString("   "),
                    color = MonitorPalette.text, style = MonitorTypography.text(11f, FontWeight.SemiBold), maxLines = 1,
                    modifier = Modifier.monitorMaterial(MonitorMaterial.Info, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        if (assists.falseColor && assists.falseColorKey) FalseColorKey(model, fitted.width, fitted.height)
    }
}

@Composable
private fun Status(model: CineViewModel, layout: MonitorFieldLayout, onOpen: (PixboomParam) -> Unit) {
    val state = model.state
    Box(Modifier.offset(layout.status.x.dp, layout.status.y.dp).width(layout.status.width.dp).height(layout.status.height.dp)) {
        MonitorStatusChrome(
            layout,
            MonitorStatusPresentation(recording = state?.isRecording),
            showsTimecode = false,
            showsRecording = false,
            showsCompactTelemetry = true,
            minimumOccupiedTop = 0f,
            corner = { RecordStatus(model, Modifier) },
            // One row in one slot, so nothing can move to a second line.
            storage = {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Readout(
                        state?.storageFreeGb?.let { "${it.toInt()} GB" } ?: "--",
                        icon = MonitorIcon.CARD_SIM,
                    )
                    state?.reel?.let { Readout(it) }
                    state?.voltage?.let {
                        BatteryReadout(it)
                    }
                    // The portrait row has no trailing corner.
                    if (layout.portrait) RecordStatus(model, Modifier)
                }
            },
            format = {},
        )
    }
}

/**
 * An upright battery beside the volts, sized and placed like the card glyph. The camera reports volts
 * only, so the fill runs from [EMPTY_VOLTS] to a full 4-cell pack and is an estimate.
 */
@Composable
private fun BatteryReadout(voltage: Double) {
    // Compare what is shown: 12.04 reads "12.0 V" and counts as 12.0.
    val volts = (voltage * 10).roundToInt() / 10.0
    val empty = volts <= EMPTY_VOLTS
    val color = when {
        empty -> MonitorPalette.recording
        volts <= WARNING_VOLTS -> Color(0.914f, 0.674f, 0.208f)
        else -> Color(0.18f, 0.78f, 0.42f)
    }
    val level = ((volts - EMPTY_VOLTS) / (FULL_VOLTS - EMPTY_VOLTS)).coerceIn(0.18, 1.0).toFloat()
    val pulse = if (empty) {
        val transition = rememberInfiniteTransition(label = "lowBattery")
        val alpha by transition.animateFloat(
            initialValue = 1f, targetValue = 0.25f,
            animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "lowBatteryAlpha",
        )
        alpha
    } else {
        1f
    }
    Row(
        Modifier.alpha(pulse).monitorReadoutShadow(),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(8.dp, 14.dp).semantics { contentDescription = "Camera battery" }) {
            val nub = 1.6.dp.toPx()
            val line = 1.2.dp.toPx()
            val gap = 1.8.dp.toPx()
            drawRect(color, Offset(size.width * .28f, 0f), Size(size.width * .44f, nub))
            drawRoundRect(
                color, Offset(line / 2, nub + line / 2), Size(size.width - line, size.height - nub - line),
                CornerRadius(1.8.dp.toPx()), style = Stroke(line),
            )
            val inside = size.height - nub - 2 * gap
            drawRect(color, Offset(gap, size.height - gap - inside * level), Size(size.width - 2 * gap, inside * level))
        }
        Text(
            "%.1f V".format(java.util.Locale.ROOT, voltage),
            style = MonitorTypography.readout(13f, FontWeight.Medium),
            color = if (empty) color else MonitorPalette.text, maxLines = 1,
        )
    }
}

private const val EMPTY_VOLTS = 12.0

/** The camera's own low voltage warning as shipped. */
private const val WARNING_VOLTS = 12.5
private const val FULL_VOLTS = 16.8

@Composable
private fun Readout(value: String, icon: MonitorIcon? = null, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.monitorReadoutShadow()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { MonitorIcon(it, null, Modifier.size(12.dp), MonitorPalette.muted) }
        Text(value, style = MonitorTypography.readout(13f, FontWeight.Medium), color = MonitorPalette.text, maxLines = 1)
    }
}

internal fun current(state: PixboomState?, param: PixboomParam): String? {
    val group = state?.params?.get(param) ?: return null
    return group.value ?: group.options.firstOrNull { it.index == group.currentIndex }?.label
}

/** Short form for a value tile; the drum shows the camera's full label. */
private fun short(param: PixboomParam, label: String): String = when (param) {
    PixboomParam.WHITE_BALANCE -> WhiteBalanceLabel.parse(label)?.kelvinText ?: label
    PixboomParam.RESOLUTION -> shortResolution(label)
    else -> label
}

private fun cameraLabels(state: PixboomState?, param: PixboomParam): List<String> =
    state?.params?.get(param)?.options?.filterNot { it.disabled }?.map { it.label }.orEmpty()

private fun tintNow(state: PixboomState?): WhiteBalanceLabel? =
    current(state, PixboomParam.WHITE_BALANCE)?.let(WhiteBalanceLabel::parse)

private val VALUE_ORDER = listOf(
    PixboomParam.RESOLUTION, PixboomParam.FPS, PixboomParam.SHUTTER, PixboomParam.IRIS, PixboomParam.ISO, PixboomParam.WHITE_BALANCE,
)

private fun quickControl(state: PixboomState?, param: PixboomParam): MonitorQuickControl? {
    val group = state?.params?.get(param) ?: return null
    val selected = group.options.firstOrNull { it.index == group.currentIndex }?.label ?: group.value.orEmpty()
    // The camera's own labels, so white balance shows its tint the way the camera records it.
    val options = cameraLabels(state, param).distinct()
    if (options.isEmpty()) return null
    return MonitorQuickControl(options, selected, enabled = group.enabled && state.canAdjustParams)
}

@Composable
private fun CaptureValues(model: CineViewModel, enabled: Boolean, onOpen: (Panel) -> Unit) {
    val state = model.state
    val values = VALUE_ORDER.map { param ->
        val value = current(state, param)
        val ring = param == PixboomParam.IRIS && model.assists.irisRing
        MonitorValue(
            id = param.name,
            label = if (param == PixboomParam.RESOLUTION) "RES" else param.title,
            value = if (ring) "RING" else value?.let { short(param, it) } ?: "--",
            dimmed = ring || state?.params?.get(param)?.enabled != true,
        )
    }
    MonitorCameraValues(
        values = values,
        enabled = enabled,
        portrait = false,
        quickControl = { id ->
            val param = PixboomParam.valueOf(id)
            if (param == PixboomParam.IRIS && model.assists.irisRing) null else quickControl(model.state, param)
        },
        onQuickCommit = { id, _, shown ->
            val param = PixboomParam.valueOf(id)
            model.setParameter(param, shown)
        },
        onOpen = { onOpen(Panel.Parameter(PixboomParam.valueOf(it))) },
    )
}

@Composable
private fun AssistTools(
    model: CineViewModel,
    locked: Boolean,
    usage: MonitorToolUsageState,
    onUsage: (MonitorToolUsageState) -> Unit,
    onOptions: (MonitorAssistTool) -> Unit,
) {
    val assists = model.assists
    MonitorAssistPalette(
        tools = TOOLS,
        portrait = false,
        locked = locked,
        isOn = { assists.isOn(it) },
        // The framework's LUT chip is our pseudo log view: the camera sends no log or LUT.
        title = { if (it == MonitorAssistTool.LUT) "Pseudo Log" else it.title },
        label = { if (it == MonitorAssistTool.LUT) "P-LOG" else it.chipLabel },
        badge = {
            when (it) {
                MonitorAssistTool.DESQ -> assists.desqueezeLabel
                MonitorAssistTool.GUIDES -> assists.guides.maxByOrNull { guide -> guide.ratio }?.let { widest ->
                    MonitorGuideAspect.chipLabel(widest, assists.guides, MonitorGuideCustomRatio.STANDARD)
                }
                MonitorAssistTool.ZEBRA -> "${assists.zebraLevel}"
                else -> null
            }
        },
        hasOptions = { it in TOOLS_WITH_OPTIONS },
        onToggle = { model.updateAssists(model.assists.toggled(it)) },
        onOptions = onOptions,
        glyph = { tool, tint, modifier -> MonitorAssistToolGlyph(tool, tint, modifier, evFontSize = 17f) },
        chevron = { expanded, _ ->
            MonitorIcon(
                if (expanded) MonitorIcon.CHEVRON_LEFT else MonitorIcon.CHEVRON_RIGHT,
                null, Modifier.size(14.dp), MonitorPalette.muted,
            )
        },
        modifier = Modifier.fillMaxSize(),
        idOf = { it.name },
        usage = usage,
        onUsageChange = onUsage,
    )
}

/** Same plate as OpenCine's `MonitorChromeButton`. */
@Composable
internal fun ChromeButton(
    icon: MonitorIcon,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier.fillMaxSize().alpha(if (enabled) 1f else 0.4f)
            .monitorMaterial(MonitorMaterial.Compact, shape)
            .then(if (selected) Modifier.border(1.5.dp, MonitorPalette.accent.copy(alpha = .75f), shape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        MonitorIcon(
            icon, null, Modifier.fillMaxSize(26f / 54f),
            if (selected) MonitorPalette.accent else MonitorPalette.text.copy(alpha = 0.86f),
        )
    }
}

@Composable
private fun RecordButton(model: CineViewModel, diameter: Float, enabled: Boolean) {
    val button = model.state?.recordButton()
    Box(
        Modifier.size(diameter.dp).alpha(if (enabled) 1f else 0.4f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled && !model.recordBusy,
            ) { model.toggleRecord() }
            .semantics { contentDescription = button?.label ?: "Record" },
        contentAlignment = Alignment.Center,
    ) {
        MonitorRecordLamp(recording = button?.recording == true, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun Histogram(bins: IntArray, modifier: Modifier) {
    Canvas(modifier.monitorMaterial(MonitorMaterial.Scope, RoundedCornerShape(10.dp)).padding(8.dp)) {
        val peak = bins.drop(1).dropLast(1).maxOrNull()?.coerceAtLeast(1) ?: 1
        val step = size.width / bins.size
        for (i in bins.indices) {
            val h = size.height * minOf(1f, bins[i].toFloat() / peak)
            drawRect(Color.White.copy(alpha = .75f), Offset(i * step, size.height - h), Size(step, h))
        }
    }
}

@Composable
private fun PanelHost(model: CineViewModel, layout: MonitorFieldLayout, panel: Panel, close: () -> Unit) {
    val assists = model.assists
    val state = model.state
    val whiteBalance = (panel as? Panel.Parameter)?.param == PixboomParam.WHITE_BALANCE

    // Outside taps close the panel.
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null, onClick = close))
    if (panel is Panel.Tool) {
        AssistOptionsPanel(model, panel.tool, layout.viewport.height, close)
        return
    }
    val plate = MonitorLayoutPolicy.bottomPanel(
        150f, layout.viewport.width, layout.viewport.height, 0f, 0f, 0f, 0f, layout.values.maxY,
    )
    Column(
        Modifier.offset(plate.x.dp, plate.y.dp).width(plate.width.dp)
            .monitorMaterial(MonitorMaterial.Expanded, RoundedCornerShape(16.dp))
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val title = when (panel) {
            is Panel.Parameter ->
                if (whiteBalance) "${panel.param.title}  ·  TINT ${tintNow(state)?.tintText ?: "--"}" else panel.param.title
            is Panel.Tool -> ""
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = MonitorPalette.text, style = MonitorTypography.text(14f, FontWeight.SemiBold))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                if (whiteBalance) {
                    PanelAction("Auto WB", enabled = state?.canAdjustParams == true) { model.autoWhiteBalance() }
                }
                PanelAction("Done", enabled = true, onClick = close)
            }
        }
        when (panel) {
            is Panel.Parameter -> quickControl(state, panel.param)
                ?.takeUnless { panel.param == PixboomParam.IRIS && assists.irisRing }?.let { control ->
                MonitorValueDrum(control.options, control.selection, Modifier.fillMaxWidth()) { shown ->
                    if (control.enabled) {
                        model.setParameter(panel.param, shown)
                    }
                }
            }
            is Panel.Tool -> Unit
        }
        if ((panel as? Panel.Parameter)?.param == PixboomParam.RESOLUTION) {
            Text(
                "Resolutions come from the camera. For a custom one, add it in the camera's menu first.",
                color = MonitorPalette.muted, style = MonitorTypography.text(11f),
            )
        }
        if ((panel as? Panel.Parameter)?.param == PixboomParam.IRIS) {
            MonitorSettingsSwitchInlineRow("Lens ring (manual iris)", isOn = assists.irisRing, stacked = false) {
                model.updateAssists(model.assists.copy(irisRing = !model.assists.irisRing))
            }
            Text(
                "The camera does not report a lens set to manual: it takes the new value, but the picture does not " +
                    "change. Switch this on to show RING instead.",
                color = MonitorPalette.muted, style = MonitorTypography.text(11f),
            )
        }
        if (whiteBalance) {
            Text(
                "Tint comes with the camera's white balance presets. To control it from here, set up the preset " +
                    "with that tint on the camera first.",
                color = MonitorPalette.muted, style = MonitorTypography.text(11f),
            )
        }
    }
}

@Composable
internal fun PanelAction(text: String, enabled: Boolean, onClick: () -> Unit) {
    Text(
        text,
        color = if (enabled) MonitorPalette.accent else MonitorPalette.faint,
        style = MonitorTypography.text(14f, FontWeight.SemiBold),
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
    )
}
@Composable
internal fun LinkNotice(model: CineViewModel, onSettings: (() -> Unit)? = null, onHide: (() -> Unit)? = null) {
    val (title, detail) = when (model.link) {
        LinkStatus.CONNECTING -> "Connecting to camera…" to "Join the Pixboom Spark Wi-Fi network."
        LinkStatus.DISCONNECTED -> "Camera disconnected" to "Reconnecting automatically."
        LinkStatus.OCCUPIED -> "Camera in use" to "Another device is controlling the camera."
        LinkStatus.STOPPED -> "Camera not responding" to "Stopped trying, so the camera is not flooded."
        LinkStatus.CONTROLLING -> return
    }
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 420.dp).monitorMaterial(MonitorMaterial.Info, RoundedCornerShape(16.dp))
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, color = MonitorPalette.text, style = MonitorTypography.text(18f, FontWeight.SemiBold), textAlign = TextAlign.Center)
            Text(detail, color = MonitorPalette.muted, style = MonitorTypography.text(13f), textAlign = TextAlign.Center)
            if (model.link == LinkStatus.OCCUPIED) {
                MonitorSettingsActionPill("Try again") { model.retry() }
            } else {
                Text(
                    "The camera is probably connected to another device. It accepts one at a time.",
                    color = MonitorPalette.muted, style = MonitorTypography.text(13f), textAlign = TextAlign.Center,
                )
                if (model.link == LinkStatus.STOPPED) MonitorSettingsActionPill("Reconnect") { model.retry() }
                WifiActions()
            }
            if (onSettings != null || onHide != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    onSettings?.let { MonitorSettingsActionPill("Settings", onClick = it) }
                    onHide?.let { MonitorSettingsActionPill("Hide", onClick = it) }
                }
            }
        }
    }
}

/** The ways onto the camera's network that this platform offers. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WifiActions() {
    val scan = LocalScanWifiQr.current
    val settings = LocalWifiSettings.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
        scan?.let { MonitorSettingsActionPill("Scan Wi-Fi screen", onClick = it) }
        settings?.let { MonitorSettingsActionPill("Wi-Fi settings", onClick = it) }
    }
}
@Composable
internal fun Toast(text: String) {
    Box(Modifier.fillMaxSize().padding(top = 70.dp), contentAlignment = Alignment.TopCenter) {
        Text(
            text, color = MonitorPalette.text, style = MonitorTypography.text(13f, FontWeight.Medium),
            modifier = Modifier.monitorMaterial(MonitorMaterial.Info, RoundedCornerShape(10.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}
