package org.opensparkcine.desktop

// Android's side of what the shared screens expect from a platform.

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.opensparkcine.pixboom.Assists
import java.io.ByteArrayOutputStream

/** The system already provides the screen configuration. */
@Composable
internal fun ProvideWindowConfiguration(width: Int, height: Int, content: @Composable () -> Unit) = content()

class RenderedFrame(val image: ImageBitmap, val histogram: IntArray?)

/** JPEG preview frame -> picture for the screen. Returns null for a frame that cannot be decoded. */
fun renderFrame(jpeg: ByteArray, aspect: Double?, settings: AssistSettings): RenderedFrame? = runCatching {
    val decoded = checkNotNull(BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size))
    val area = Assists.pictureArea(decoded.width, decoded.height, aspect)
    var bitmap = Bitmap.createBitmap(decoded, area.x, area.y, area.width, area.height)

    var histogram: IntArray? = null
    val paints = settings.pseudoLog || settings.falseColor || settings.zebra || settings.peaking
    if (paints || settings.histogram) {
        val source = IntArray(area.width * area.height)
        bitmap.getPixels(source, 0, area.width, 0, 0, area.width, area.height)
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
            bitmap = Bitmap.createBitmap(pixels, area.width, area.height, Bitmap.Config.ARGB_8888)
        }
    }
    RenderedFrame(bitmap.asImageBitmap(), histogram)
}.getOrNull()

/** The picture inside a preview frame, 160 px wide, for the clip library. */
fun thumbnailJpeg(jpeg: ByteArray, aspect: Double?): ByteArray? = runCatching {
    val decoded = checkNotNull(BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size))
    val area = Assists.pictureArea(decoded.width, decoded.height, aspect)
    val picture = Bitmap.createBitmap(decoded, area.x, area.y, area.width, area.height)
    val small = Bitmap.createScaledBitmap(picture, 160, maxOf(1, 160 * area.height / area.width), true)
    ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 70, it) }.toByteArray()
}.getOrNull()
