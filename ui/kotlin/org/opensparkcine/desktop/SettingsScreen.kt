package org.opensparkcine.desktop

// Settings page built from OpenCine `monitor-ui` page and card components.

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.opencapture.monitorui.MonitorIcon
import com.opencapture.monitorui.MonitorMediaNavigation
import com.opencapture.monitorui.MonitorMediaNavigationCategory
import com.opencapture.monitorui.MonitorPageHeading
import com.opencapture.monitorui.MonitorPageScaffold
import com.opencapture.monitorui.MonitorPalette
import com.opencapture.monitorui.MonitorSettingsCard
import com.opencapture.monitorui.MonitorTypography
import com.opencapture.monitorui.settings.MonitorSettingsActionPill
import com.opencapture.monitorui.settings.MonitorSettingsChoices
import com.opencapture.monitorui.settings.MonitorSettingsInlineRow
import com.opencapture.monitorui.settings.MonitorSettingsRowCard
import com.opencapture.monitorui.settings.MonitorSettingsSegmented
import com.opencapture.monitorui.settings.MonitorSettingsSwitchInlineRow
import com.opencapture.monitorui.settings.MonitorSettingsValueText
import org.opensparkcine.pixboom.LinkStatus
import org.opensparkcine.pixboom.OutputPorts
import org.opensparkcine.pixboom.ProjectRate
import org.opensparkcine.pixboom.RecordMode
import java.util.Locale

@Composable
fun SettingsScreen(model: CineViewModel, onBack: () -> Unit) {
    var tab by remember { mutableStateOf("camera") }
    val tabs = listOf(MonitorMediaNavigationCategory("camera", "Camera"), MonitorMediaNavigationCategory("app", "App"), MonitorMediaNavigationCategory("about", "About"))
    Box(Modifier.fillMaxSize().background(MonitorPalette.background)) {
        MonitorPageScaffold(
            modifier = Modifier.padding(12.dp),
            heading = { MonitorPageHeading("Settings", "Operator setup") },
            back = { Box(Modifier.size(44.dp)) { ChromeButton(MonitorIcon.CHEVRON_LEFT, "Back to live view", onClick = onBack) } },
            navigation = { portrait -> MonitorMediaNavigation(tabs, tab, vertical = !portrait, onSelect = { tab = it }) },
        ) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val state = model.state
                if (tab == "camera") {
                    MonitorSettingsCard("Connection") {
                        Fact("Camera", "Pixboom Spark")
                        Fact(
                            "Status",
                            when (model.link) {
                                LinkStatus.CONTROLLING -> "Connected"
                                LinkStatus.CONNECTING -> "Connecting"
                                LinkStatus.OCCUPIED -> "In use by another device"
                                LinkStatus.DISCONNECTED -> "Disconnected"
        LinkStatus.STOPPED -> "Not responding"
                            },
                        )
                        Fact("Serial number", state?.cameraSn)

                        Fact("Firmware", model.firmware)
                        Fact("Connection attempts", "${model.connection.attempts}")
                        Fact("Last link problem", model.connection.lastProblem ?: "None")
                        WifiActions()
                    }
                    RecordingCard(model)
                    MonitorSettingsRowCard("Record timer") {
                        MonitorSettingsInlineRow(
                            "File playback rate", help = "Used for the FILE time of the timer on the monitor.", stacked = true,
                        ) {
                            MonitorSettingsChoices(
                                ProjectRate.entries, model.assists.timerRate, accentSelection = true, title = { it.title },
                            ) { model.updateAssists(model.assists.copy(timerRate = it)) }
                        }
                    }
                    VideoOutputCard(model)
                    MonitorSettingsCard("Preview") {
                        Fact("Frame rate", model.previewFps?.let { "$it fps" })
                        Fact("Resolution", state?.previewWidth?.let { "$it x ${state.previewHeight}" })
                        Fact("JPEG quality", state?.previewJpegQuality?.let { "$it" })
                        Fact("Data rate", state?.previewBytesPerSecond?.let { "${it / 1000} kB/s" })
                    }
                    MonitorSettingsCard("Body") {
                        Fact("Free storage", state?.storageFreeGb?.let { "${it.toInt()} of ${state.storageTotalGb?.toInt() ?: "--"} GB" })
                        Fact("Voltage", state?.voltage?.let { "%.1f V".format(Locale.ROOT, it) })
                        Fact("Sensor temperature", state?.sensorTemp?.let { "${it.toInt()} °C" })
                        Fact("SoC temperature", state?.socTemp?.let { "${it.toInt()} °C" })
                        Fact("Camera screen zoom", state?.cameraZoomed?.let { if (it) "On" else "Off" })
                        Fact("HALF button", state?.halfPressed?.let { if (it) "Held" else "Released" })
                        Fact("Recording lock", state?.recordLocked?.let { if (it) "Locked" else "Unlocked" })
                    }
                } else if (tab == "app") {
                    AppCard(model)
                } else {
                    AboutCard()
                    MonitorSettingsCard("OpenSparkCine") {
                        Fact("Version", "0.1.0")
                        Fact("Interface", "OpenCine monitor-ui (Apache-2.0)")
                    }
                }
            }
        }
    }
}

@Composable
private fun AppCard(model: CineViewModel) {
    MonitorSettingsRowCard("Interface") {
        MonitorSettingsInlineRow("UI scale", help = "Smaller leaves more room for the picture.", stacked = true) {
            MonitorSettingsChoices(listOf(70, 80, 90, 100, 110, 120), model.assists.uiScale, accentSelection = true, title = { "$it%" }) {
                model.updateAssists(model.assists.copy(uiScale = it))
            }
        }
        MonitorSettingsSwitchInlineRow("Shade behind side buttons", isOn = model.assists.sideShade, stacked = false) {
            model.updateAssists(model.assists.copy(sideShade = !model.assists.sideShade))
        }
    }
}

/** Controls are live only while we hold the camera and it is not recording. */
private fun CineViewModel.canConfigure(): Boolean =
    link == LinkStatus.CONTROLLING && state?.isRecording == false

@Composable
private fun RecordingCard(model: CineViewModel) {
    val state = model.state
    val enabled = model.canConfigure()
    MonitorSettingsRowCard("Recording") {
        MonitorSettingsInlineRow("Record mode", stacked = true) {
            val selected = RecordMode.entries.firstOrNull { it.profile == state?.recordProfile }
            MonitorSettingsChoices(RecordMode.entries, selected, accentSelection = true, title = { it?.title.orEmpty() }) {
                if (enabled && it != null && it != selected) model.setRecordMode(it)
            }
        }
        MonitorSettingsInlineRow("Camera ID", help = "The letter that starts reel and clip names.") {
            val id = state?.cameraId?.singleOrNull()?.takeIf { it in 'A'..'Z' }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                MonitorSettingsActionPill("<", enabled = enabled && id != null && id > 'A') { model.setCameraId(id!! - 1) }
                MonitorSettingsValueText(id?.toString() ?: "--")
                MonitorSettingsActionPill(">", enabled = enabled && id != null && id < 'Z') { model.setCameraId(id!! + 1) }
            }
        }
        MonitorSettingsInlineRow("Reel") { MonitorSettingsValueText(state?.reel ?: "--") }
    }
}

@Composable
private fun VideoOutputCard(model: CineViewModel) {
    val state = model.state
    val enabled = model.canConfigure()
    val ports = OutputPorts.entries.firstOrNull { it.key == state?.outputPorts }
    val formats = model.outputFormats[ports].orEmpty()
    val current = formats.firstOrNull { it.label == state?.outputFormat }
    MonitorSettingsRowCard("Video output") {
        MonitorSettingsInlineRow("Outputs", stacked = true) {
            MonitorSettingsChoices(OutputPorts.entries, ports, accentSelection = true, title = { it?.title.orEmpty() }) {
                if (enabled && it != null && it != ports) model.setOutputPorts(it)
            }
        }
        if (formats.isEmpty()) {
            MonitorSettingsInlineRow("Format") { MonitorSettingsValueText(state?.outputFormat ?: "--") }
        } else {
            MonitorSettingsInlineRow("Resolution", stacked = true) {
                MonitorSettingsSegmented(formats.map { it.size }.distinct(), current?.size.orEmpty(), accentSelection = true) { size ->
                    val same = formats.filter { it.size == size }
                    val wanted = same.firstOrNull { it.rate == current?.rate } ?: same.firstOrNull()
                    if (enabled && size != current?.size && wanted != null) model.setOutputFormat(wanted)
                }
            }
            MonitorSettingsInlineRow("Frame rate", stacked = true) {
                val size = current?.size ?: formats.first().size
                MonitorSettingsSegmented(formats.filter { it.size == size }.map { it.rate }, current?.rate.orEmpty(), accentSelection = true) { rate ->
                    val wanted = formats.firstOrNull { it.size == size && it.rate == rate }
                    if (enabled && rate != current?.rate && wanted != null) model.setOutputFormat(wanted)
                }
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = MonitorPalette.muted, style = MonitorTypography.text(14f))
        Text(value ?: "--", color = MonitorPalette.text, style = MonitorTypography.text(14f, FontWeight.Medium))
    }
}
