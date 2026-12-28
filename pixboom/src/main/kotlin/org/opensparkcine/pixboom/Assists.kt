package org.opensparkcine.pixboom

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Narzędzia ekspozycji i ostrości liczone z klatek podglądu (ARGB). To estymacja z obrazu JPEG,
 * który kamera wysyła do pilota — nie pomiar z matrycy ani z surowego zapisu.
 */
public object Assists {
    public fun luma(argb: Int): Int =
        ((argb shr 16 and 0xFF) * 54 + (argb shr 8 and 0xFF) * 183 + (argb and 0xFF) * 19) shr 8

    /** Obszar obrazu w klatce podglądu: kamera wpisuje go w 16:9 z czarnymi pasami. */
    public data class Area(val x: Int, val y: Int, val width: Int, val height: Int)

    public fun pictureArea(frameWidth: Int, frameHeight: Int, aspect: Double?): Area {
        if (aspect == null || !aspect.isFinite() || aspect <= 0) return Area(0, 0, frameWidth, frameHeight)
        val width = minOf(frameWidth, Math.round(frameHeight * aspect).toInt()).coerceAtLeast(1)
        val height = minOf(frameHeight, Math.round(frameWidth / aspect).toInt()).coerceAtLeast(1)
        // Różnice o kilka pikseli to zaokrąglenia, nie pasy.
        val w = if (frameWidth - width <= 4) frameWidth else width
        val h = if (frameHeight - height <= 4) frameHeight else height
        return Area((frameWidth - w) / 2, (frameHeight - h) / 2, w, h)
    }

    /** Histogram luminancji, 256 kubełków. */
    public fun histogram(pixels: IntArray): IntArray {
        val bins = IntArray(256)
        for (pixel in pixels) bins[luma(pixel)]++
        return bins
    }

    /** Exposure from [from] to [to] IRE, painted [color]; the legend is drawn from the same list. */
    public data class FalseColorZone(val from: Int, val to: Int, val color: Int)

    public val falseColorZones: List<FalseColorZone> = listOf(
        FalseColorZone(0, 2, rgb(128, 0, 160)),
        FalseColorZone(3, 8, rgb(0, 80, 220)),
        FalseColorZone(38, 46, rgb(40, 180, 60)),
        FalseColorZone(52, 58, rgb(240, 120, 160)),
        FalseColorZone(94, 98, rgb(250, 220, 30)),
        FalseColorZone(99, 100, rgb(230, 30, 30)),
    )

    /** [strength] below 100 lets the camera's picture show through the colors. */
    public fun falseColor(pixels: IntArray, strength: Int = 100): IntArray = IntArray(pixels.size) { index ->
        val pixel = pixels[index]
        val value = luma(pixel)
        val ire = value * 100 / 255
        val painted = falseColorZones.firstOrNull { ire >= it.from && ire <= it.to }?.color ?: rgb(value, value, value)
        if (strength >= 100) painted else mix(pixel, painted, strength.coerceAtLeast(0))
    }

    private fun mix(under: Int, over: Int, percent: Int): Int {
        fun channel(shift: Int) =
            ((under shr shift and 0xFF) * (100 - percent) + (over shr shift and 0xFF) * percent) / 100
        return rgb(channel(16), channel(8), channel(0))
    }
    /** Ukośne pasy tam, gdzie luminancja przekracza [thresholdIre]. */
    public fun zebra(
        pixels: IntArray, width: Int, thresholdIre: Int, source: IntArray = pixels, color: Int = rgb(20, 20, 20),
    ): IntArray {
        val threshold = thresholdIre * 255 / 100
        return IntArray(pixels.size) { index ->
            val pixel = pixels[index]
            val striped = luma(source[index]) >= threshold && ((index % width + index / width) / 4) % 2 == 0
            if (striped) color else pixel
        }
    }

    /** Focus peaking: krawędzie o kontraście większym niż [threshold] malowane na czerwono. */
    public fun peaking(
        pixels: IntArray, source: IntArray, width: Int, threshold: Int = 28, color: Int = rgb(255, 40, 40),
    ): IntArray {
        val out = pixels.copyOf()
        if (width < 2) return out
        for (index in 0 until source.size - width) {
            if (index % width == width - 1) continue
            val here = luma(source[index])
            val edge = abs(here - luma(source[index + 1])) + abs(here - luma(source[index + width]))
            if (edge > threshold) out[index] = color
        }
        return out
    }

    /** The edge contrast peaking needs at [percent] sensitivity; 85 is the usual setting. */
    public fun peakingThreshold(percent: Int): Int = (28 + (85 - percent) * 0.9).roundToInt().coerceIn(8, 105)

    /**
     * A flatter, log-like view: shadows lifted, contrast lowered and highlights rolled off. It only
     * reshapes the preview JPEG, so detail that is already clipped there stays clipped.
     */
    public fun pseudoLog(pixels: IntArray, highlights: Int = 50, shadows: Int = 50, lift: Int = 50): IntArray {
        val curve = pseudoLogCurve(highlights, shadows, lift)
        return IntArray(pixels.size) { index ->
            val pixel = pixels[index]
            rgb(curve[pixel shr 16 and 0xFF], curve[pixel shr 8 and 0xFF], curve[pixel and 0xFF])
        }
    }

    /** Output level for every input level; each control runs from 0 (none) to 100. */
    private fun pseudoLogCurve(highlights: Int, shadows: Int, lift: Int): IntArray {
        val gamma = 1.0 - 0.4 * shadows / 100.0
        val knee = 0.9 - 0.6 * highlights / 100.0
        val shoulder = 0.6 * highlights / 100.0
        val black = 0.1 * lift / 100.0
        return IntArray(256) { value ->
            val lifted = (value / 255.0).pow(gamma)
            val rolled = if (lifted <= knee || shoulder <= 0.0) lifted else knee + shoulder * (1 - exp(-(lifted - knee) / shoulder))
            ((black + (1 - black) * rolled) * 255).roundToInt().coerceIn(0, 255)
        }
    }
    private fun rgb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
