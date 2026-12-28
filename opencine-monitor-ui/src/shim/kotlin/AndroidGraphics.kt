package android.graphics

import androidx.compose.ui.graphics.toComposeImageBitmap
import java.awt.image.BufferedImage

public class Bitmap private constructor(public val image: androidx.compose.ui.graphics.ImageBitmap) {
    public enum class Config { ARGB_8888 }

    public companion object {
        public fun createBitmap(colors: IntArray, width: Int, height: Int, config: Config): Bitmap {
            val buffer = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
            buffer.setRGB(0, 0, width, height, colors, 0, width)
            return Bitmap(buffer.toComposeImageBitmap())
        }
    }
}
