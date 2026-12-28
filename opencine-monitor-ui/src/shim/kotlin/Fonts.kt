package androidx.compose.ui.text.font

import com.opencapture.monitorui.R

public fun Font(resId: Int, weight: FontWeight = FontWeight.Normal): Font {
    val name = R.font.names[resId - 0x20000]
    val bytes = requireNotNull(R::class.java.classLoader.getResourceAsStream("monitor-ui/font/$name.ttf")).use { it.readBytes() }
    return androidx.compose.ui.text.platform.Font(identity = name, data = bytes, weight = weight)
}
