package com.opencapture.monitorui

// Desktopowa wersja MonitorRecordLamp.kt z OpenCine (Apache-2.0): ta sama geometria i animacje,
// poświata rysowana bez android.graphics.Paint.

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.round

@Composable
fun monitorPulsePhase(periodMillis: Int, enabled: Boolean = true): Float {
    if (!enabled) return 0f
    val transition = rememberInfiniteTransition(label = "monitor-pulse")
    val phase by transition.animateFloat(0f, 1f,
        infiniteRepeatable(tween((periodMillis / 2).coerceAtLeast(1), easing = MonitorMotion.EaseInOut),
            repeatMode = RepeatMode.Reverse), label = "monitor-pulse-phase")
    return phase
}

@Composable
fun MonitorRecordLamp(recording: Boolean, modifier: Modifier = Modifier, photo: Boolean = false) {
    val morph by animateFloatAsState(if (recording) 1f else 0f,
        tween(MonitorMotion.REC_MORPH_MS, easing = MonitorMotion.Soft), label = "record-shape")
    val pulse = monitorPulsePhase(1600, enabled = recording)
    Canvas(modifier.fillMaxSize().monitorMaterial(MonitorMaterial.Record, CircleShape)) {
        val diameter = size.minDimension
        val inset = 5.dp.toPx()
        val stroke = 4.5.dp.toPx()
        val disc = (diameter - inset * 2).coerceAtLeast(0f)
        val ringColor = if (photo) Color.White else MonitorPalette.recording
        drawCircle(ringColor, radius = (disc - stroke).coerceAtLeast(0f) / 2, style = Stroke(stroke))
        if (photo && morph == 0f) {
            drawCircle(Color.White, radius = (diameter / 2 - 12.dp.toPx()).coerceAtLeast(0f))
        }
        val side = round(disc / density * .52f).dp.toPx() * morph
        if (side > 0f) {
            val radius = round(side / density * .24f).dp.toPx()
            drawCircle(MonitorPalette.recording.copy(alpha = .28f - .2f * pulse), radius = side * .82f)
            drawRoundRect(MonitorPalette.recording, center - Offset(side / 2, side / 2), Size(side, side),
                CornerRadius(radius))
        }
    }
}
