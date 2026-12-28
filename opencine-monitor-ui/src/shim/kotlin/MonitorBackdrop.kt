package com.opencapture.monitorui

// Desktopowa wersja MonitorBackdrop.kt z OpenCine (Apache-2.0): te same materiały i API,
// ale płytki są półprzezroczyste bez rozmycia tła (oryginał używa RenderNode z Androida).

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

@Immutable
data class MonitorMaterial(
    val tint: Color,
    val blurDp: Float,
    val saturation: Float = 1.25f,
    val hairline: Float = 0f,
) {
    companion object {
        const val HAIRLINE_WIDTH_DP = 0.75f
        val Compact = MonitorMaterial(Color(20, 22, 24).copy(alpha = .52f), 18f)
        val Expanded = MonitorMaterial(Color(20, 22, 24).copy(alpha = .62f), 20f)
        val Zoom = MonitorMaterial(Color(18, 20, 22).copy(alpha = .72f), 24f, hairline = .09f)
        val Scope = MonitorMaterial(Color(6, 9, 8).copy(alpha = .70f), 8f, 1f, hairline = .09f)
        val Info = MonitorMaterial(Color(20, 22, 24).copy(alpha = .82f), 20f, hairline = .07f)
        val Delivery = MonitorMaterial(Color(20, 22, 24).copy(alpha = .86f), 20f, hairline = .08f)
        val Record = MonitorMaterial(Color.White.copy(alpha = .08f), 18f, hairline = .16f)
        val COMPOSITOR_FALLBACK = Color(0xFF1F2021)
    }

    fun fallbackFill(alpha: Float = 1f): Color {
        val fill = when {
            this == Scope -> tint.copy(alpha = 1f)
            MonitorIosParity.enabled -> COMPOSITOR_FALLBACK
            else -> MonitorPalette.backgroundDeep
        }
        val fade = if (alpha.isNaN()) 1f else alpha.coerceIn(0f, 1f)
        return if (fade >= 1f) fill else fill.copy(alpha = fill.alpha * fade)
    }
}

class MonitorBackdropSource

val LocalMonitorBackdropSurround = compositionLocalOf { MonitorPalette.backgroundDeep }

val LocalMonitorBackdrops = compositionLocalOf<List<MonitorBackdropSource>> { emptyList() }

@Composable
fun Modifier.monitorBackdropSource(source: MonitorBackdropSource, imageRect: Rect? = null,
    mirrored: Boolean = false, flippedVertically: Boolean = false, visibleRect: Rect? = null): Modifier = this

@Composable
fun Modifier.monitorMaterial(material: MonitorMaterial = MonitorMaterial.Compact,
    shape: Shape = RectangleShape, alpha: Float = 1f): Modifier {
    val fade = if (alpha.isNaN()) 1f else alpha.coerceIn(0f, 1f)
    val plate = clip(shape).background(material.tint.copy(alpha = material.tint.alpha * fade))
    return if (material.hairline > 0f) {
        plate.border(MonitorMaterial.HAIRLINE_WIDTH_DP.dp, Color.White.copy(alpha = material.hairline), shape)
    } else plate
}
