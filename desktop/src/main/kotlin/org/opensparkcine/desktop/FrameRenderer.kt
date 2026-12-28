package org.opensparkcine.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.jetbrains.skia.ImageInfo
import org.opensparkcine.pixboom.Assists
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.jetbrains.skia.Image as SkiaImage

class RenderedFrame(val image: ImageBitmap, val histogram: IntArray?)

/**
 * JPEG preview frame -> picture for the screen. Skia decodes and crops natively; pixels only come
 * into Java when an assist has to look at them. Returns null for a frame that cannot be decoded.
 */
fun renderFrame(jpeg: ByteArray, aspect: Double?, settings: AssistSettings): RenderedFrame? = runCatching {
    val decoded = SkiaImage.makeFromEncoded(jpeg)
    try {
        val area = Assists.pictureArea(decoded.width, decoded.height, aspect)
        // BGRA bytes read as little-endian ints are the ARGB ints the assists work on.
        val info = ImageInfo(area.width, area.height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
        val bitmap = Bitmap()
        check(bitmap.allocPixels(info) && decoded.readPixels(bitmap, area.x, area.y))

        var histogram: IntArray? = null
        val paints = settings.pseudoLog || settings.falseColor || settings.zebra || settings.peaking
        if (paints || settings.histogram) {
            val bytes = checkNotNull(bitmap.readPixels())
            val source = IntArray(area.width * area.height)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(source)
            if (settings.histogram) histogram = Assists.histogram(source)
            if (paints) {
                var pixels = source
                // False colour reads the camera's levels, so it replaces the log view; zebra and peaking read them too.
                if (settings.falseColor) pixels = Assists.falseColor(pixels, settings.falseColorStrength) else if (settings.pseudoLog) pixels = Assists.pseudoLog(pixels, settings.logHighlights, settings.logShadows, settings.logLift)
                if (settings.zebra) pixels = Assists.zebra(pixels, area.width, settings.zebraLevel, source, settings.zebraArgb)
                if (settings.peaking) {
                    pixels = Assists.peaking(
                        pixels, source, area.width, Assists.peakingThreshold(settings.peakingSensitivity), settings.peakingArgb,
                    )
                }
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(pixels)
                check(bitmap.installPixels(bytes))
            }
        }
        bitmap.setImmutable()
        RenderedFrame(bitmap.asComposeImageBitmap(), histogram)
    } finally {
        decoded.close()
    }
}.getOrNull()

/** The picture inside a preview frame, 160 px wide, for the clip library. */
fun thumbnailJpeg(jpeg: ByteArray, aspect: Double?): ByteArray? = runCatching {
    val decoded = SkiaImage.makeFromEncoded(jpeg)
    try {
        val area = Assists.pictureArea(decoded.width, decoded.height, aspect)
        val height = maxOf(1, 160 * area.height / area.width)
        val surface = Surface.makeRasterN32Premul(160, height)
        try {
            surface.canvas.drawImageRect(
                decoded,
                Rect.makeXYWH(area.x.toFloat(), area.y.toFloat(), area.width.toFloat(), area.height.toFloat()),
                Rect.makeWH(160f, height.toFloat()),
            )
            surface.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 70)?.bytes
        } finally {
            surface.close()
        }
    } finally {
        decoded.close()
    }
}.getOrNull()
