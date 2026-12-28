package org.opensparkcine.desktop

// The options behind a held assist chip, built from OpenCine `monitor-ui` menus and settings rows.

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.opencapture.monitorui.MonitorAssistTool
import com.opencapture.monitorui.MonitorDesqueezeMenu
import com.opencapture.monitorui.MonitorFalseColorReference
import com.opencapture.monitorui.MonitorFalseColorReferenceSegment
import com.opencapture.monitorui.MonitorFalseColorReferenceValues
import com.opencapture.monitorui.MonitorGuideFamily
import com.opencapture.monitorui.MonitorGuidesMenu
import com.opencapture.monitorui.MonitorMaterial
import com.opencapture.monitorui.MonitorPalette
import com.opencapture.monitorui.MonitorPeakingMenu
import com.opencapture.monitorui.MonitorTypography
import com.opencapture.monitorui.monitorMaterial
import com.opencapture.monitorui.settings.MonitorSettingsColorDot
import com.opencapture.monitorui.settings.MonitorSettingsColorDots
import com.opencapture.monitorui.settings.MonitorSettingsInlineRow
import com.opencapture.monitorui.settings.MonitorSettingsPercentSlider
import com.opencapture.monitorui.settings.MonitorSettingsSwitchInlineRow
import com.opencapture.opencine.media.MonitorAnamorphicDesqueeze
import com.opencapture.opencine.media.MonitorDesqueezeDirection
import com.opencapture.opencine.media.MonitorDesqueezePreset
import com.opencapture.opencine.media.MonitorPeakingColor
import com.opencapture.opencine.media.MonitorZebraPaint
import org.opensparkcine.pixboom.Assists

/** Chips that open options when held. */
internal val TOOLS_WITH_OPTIONS = setOf(
    MonitorAssistTool.PEAK, MonitorAssistTool.ZEBRA, MonitorAssistTool.GUIDES,
    MonitorAssistTool.DESQ, MonitorAssistTool.LUT, MonitorAssistTool.FALSE,
)

/** The key to the false colors, from the same zones the preview is painted with. */
internal val falseColorLegend = MonitorFalseColorReferenceValues(
    subtitle = "IRE",
    segments = Assists.falseColorZones.mapIndexed { index, zone ->
        MonitorFalseColorReferenceSegment(
            index, zone.from / 100.0, minOf(zone.to + 1, 100) / 100.0,
            (zone.color shr 16 and 0xFF) / 255.0, (zone.color shr 8 and 0xFF) / 255.0, (zone.color and 0xFF) / 255.0,
        )
    },
    axisLabels = listOf("0", "25", "50", "75", "100"),
)

private fun color(rgb: Triple<Double, Double, Double>) =
    Color(rgb.first.toFloat(), rgb.second.toFloat(), rgb.third.toFloat())

@Composable
internal fun AssistOptionsPanel(model: CineViewModel, tool: MonitorAssistTool, height: Float, close: () -> Unit) {
    val assists = model.assists
    when (tool) {
        MonitorAssistTool.PEAK -> Panel("Focus Peaking", assists.peaking, tool, model, height, close) {
            MonitorPeakingMenu(
                sensitivityPercent = assists.peakingSensitivity,
                color = assists.peakingColor,
                monoBackground = false,
                colors = MonitorPeakingColor.entries.map { MonitorSettingsColorDot(it.label, color(it.rgb)) },
                sensitivityHelp = "Higher marks finer detail.",
                colorHelp = "The colour of the marked edges.",
                monoBackgroundHelp = null,
                onSensitivityPercent = { model.updateAssists(model.assists.copy(peaking = true, peakingSensitivity = it)) },
                onColor = { model.updateAssists(model.assists.copy(peaking = true, peakingColor = it)) },
                onMonoBackground = null,
            )
        }
        MonitorAssistTool.ZEBRA -> Panel("Zebra", assists.zebra, tool, model, height, close) {
            MonitorSettingsInlineRow("Threshold", help = "Stripes everything at or above this level.", showTopDivider = false, stacked = true) {
                MonitorSettingsPercentSlider(assists.zebraLevel, 50..100) {
                    model.updateAssists(model.assists.copy(zebra = true, zebraLevel = it))
                }
            }
            MonitorSettingsInlineRow("Color", stacked = true) {
                MonitorSettingsColorDots(
                    MonitorZebraPaint.entries.map { MonitorSettingsColorDot(it.label, color(it.rgb)) },
                    assists.zebraColor.label,
                ) { model.updateAssists(model.assists.copy(zebra = true, zebraColor = MonitorZebraPaint.fromPersisted(it))) }
            }
        }
        MonitorAssistTool.LUT -> Panel("Pseudo Log", assists.pseudoLog, tool, model, height, close) {
            LogSlider("Highlights", "How early and how hard bright areas roll off.", assists.logHighlights, first = true) {
                model.updateAssists(model.assists.copy(pseudoLog = true, logHighlights = it))
            }
            LogSlider("Shadows", "How far dark areas are lifted.", assists.logShadows) {
                model.updateAssists(model.assists.copy(pseudoLog = true, logShadows = it))
            }
            LogSlider("Black lift", "How grey black becomes: more is flatter.", assists.logLift) {
                model.updateAssists(model.assists.copy(pseudoLog = true, logLift = it))
            }
        }
        MonitorAssistTool.FALSE -> Panel("False Color", assists.falseColor, tool, model, height, close) {
            MonitorFalseColorReference(falseColorLegend)
            Text(
                "Purple crushed black, blue near black, green mid grey, pink skin, yellow near clipping, red clipped. " +
                    "Everything else stays grey.",
                color = MonitorPalette.muted, style = MonitorTypography.text(11f),
            )
            MonitorSettingsInlineRow("Color strength", help = "Lower lets the picture show through.", stacked = true) {
                MonitorSettingsPercentSlider(assists.falseColorStrength, 20..100) {
                    model.updateAssists(model.assists.copy(falseColor = true, falseColorStrength = it))
                }
            }
            MonitorSettingsInlineRow("Legend opacity", help = "Drag the legend on the picture to move it.", stacked = true) {
                MonitorSettingsPercentSlider(assists.keyOpacity, 30..100) {
                    model.updateAssists(model.assists.copy(keyOpacity = it))
                }
            }
            MonitorSettingsSwitchInlineRow("Legend on picture", isOn = assists.falseColorKey, stacked = false) {
                model.updateAssists(model.assists.copy(falseColorKey = !model.assists.falseColorKey))
            }
        }
        MonitorAssistTool.GUIDES -> {
            var family by remember {
                mutableStateOf(
                    if (assists.guides.any { it in com.opencapture.monitorui.MonitorGuideAspect.film } || assists.guides.isEmpty()) {
                        MonitorGuideFamily.FILM
                    } else {
                        MonitorGuideFamily.SOCIAL
                    },
                )
            }
            Panel("Frame Guides", assists.guidesOn, tool, model, height, close) {
                MonitorGuidesMenu(
                    family = family,
                    selected = assists.guides,
                    mask = assists.guideMask,
                    onFamily = { family = it },
                    onToggle = { aspect ->
                        val now = model.assists.guides
                        val next = if (aspect in now) now - aspect else now + aspect
                        model.updateAssists(model.assists.copy(guides = next, guidesOn = next.isNotEmpty()))
                    },
                    onMask = { model.updateAssists(model.assists.copy(guideMask = it)) },
                )
            }
        }
        MonitorAssistTool.DESQ -> Panel("Anamorphic Desqueeze", assists.desqueezeOn, tool, model, height, close) {
            MonitorDesqueezeMenu(
                preset = MonitorDesqueezePreset.matching(assists.desqueeze) ?: MonitorDesqueezePreset.X133,
                custom = assists.desqueezeCustom,
                factor = assists.desqueeze,
                direction = assists.direction,
                help = "Widens an anamorphic picture for viewing. The recording is not changed.",
                onSelect = { preset ->
                    model.updateAssists(
                        if (preset == null) model.assists.copy(desqueezeOn = true, desqueezeCustom = true)
                        else model.assists.copy(desqueezeOn = true, desqueezeCustom = false, desqueeze = preset.factor),
                    )
                },
                onFactor = {
                    model.updateAssists(model.assists.copy(desqueezeOn = true, desqueeze = MonitorAnamorphicDesqueeze.snap(it)))
                },
                onDirection = {
                    model.updateAssists(
                        model.assists.copy(desqueezeOn = true, desqueezeVertical = it == MonitorDesqueezeDirection.VERTICAL),
                    )
                },
            )
        }
        else -> Unit
    }
}

@Composable
private fun LogSlider(title: String, help: String, value: Int, first: Boolean = false, onChange: (Int) -> Unit) {
    MonitorSettingsInlineRow(title, help = help, showTopDivider = !first, stacked = true) {
        MonitorSettingsPercentSlider(value, 0..100, onChange)
    }
}

/** A scrolling card in the middle of the monitor with the tool's on/off switch and Done. */
@Composable
private fun Panel(
    title: String,
    on: Boolean,
    tool: MonitorAssistTool,
    model: CineViewModel,
    height: Float,
    close: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 460.dp).heightIn(max = (height - 24f).dp)
                .monitorMaterial(MonitorMaterial.Expanded, RoundedCornerShape(16.dp))
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    title, color = MonitorPalette.text, style = MonitorTypography.text(14f, FontWeight.SemiBold),
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    PanelAction(if (on) "Turn off" else "Turn on", enabled = true) {
                        model.updateAssists(model.assists.toggled(tool))
                    }
                    PanelAction("Done", enabled = true, onClick = close)
                }
            }
            content()
        }
    }
}
