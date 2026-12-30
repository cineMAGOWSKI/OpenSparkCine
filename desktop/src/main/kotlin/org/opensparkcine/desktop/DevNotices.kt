package org.opensparkcine.desktop

// Every state of the connection card on one sheet, without a camera or a change of network.

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.opencapture.monitorui.MonitorPalette
import org.jetbrains.skia.EncodedImageFormat
import org.opensparkcine.pixboom.LinkStatus
import java.io.File

internal fun renderNotices(path: String) {
    println("wifi on this computer: ${readWifiState()}")
    println("connected profile: ${currentWifiName()}")
    // A profile that cannot exist: checks the call reaches Windows without changing the network.
    println("connect to a missing profile accepted: ${connectWifi("opensparkcine-no-such-profile")}")
    val rows = listOf(
        WifiState.OFF to LinkStatus.STOPPED,
        WifiState.NOT_CONNECTED to LinkStatus.STOPPED,
        WifiState.OTHER_NETWORK to LinkStatus.STOPPED,
        WifiState.CAMERA_NETWORK to LinkStatus.CONNECTING,
        WifiState.CAMERA_NETWORK to LinkStatus.DISCONNECTED,
        WifiState.CAMERA_NETWORK to LinkStatus.STOPPED,
        WifiState.CAMERA_NETWORK to LinkStatus.OCCUPIED,
        // Android: the platform does not tell, and offers the screen scan instead of joining.
        WifiState.UNKNOWN to LinkStatus.STOPPED,
    )
    val scene = ImageComposeScene(2400, 4160, Density(2f)) {
        CompositionLocalProvider(LocalWifiSettings provides {}) {
            Column(Modifier.fillMaxSize().background(MonitorPalette.background)) {
                rows.chunked(2).forEach { pair ->
                    Row {
                        pair.forEach { (wifi, link) ->
                            val scan: (() -> Unit)? = if (wifi == WifiState.UNKNOWN) ({}) else null
                            Box(Modifier.size(600.dp, 520.dp)) {
                                CompositionLocalProvider(
                                    LocalScanWifiQr provides scan,
                                    LocalJoinCamera provides if (scan == null) ({}) else null,
                                ) {
                                    // One card with a remembered name, to see that it fits.
                                    val network = if (wifi == WifiState.OTHER_NETWORK) "SPARK-studio-camera-B" else CAMERA_SSID
                                    LinkCard(link, wifi, onRetry = {}, onSettings = {}, onHide = {}, network = network)
                                }
                                Text("$wifi / $link", color = Color.Gray)
                            }
                        }
                    }
                }
            }
        }
    }
    File(path).writeBytes(scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes)
    scene.close()
    // The tallest wording on a phone held sideways.
    val phone = ImageComposeScene(1600, 720, Density(2f)) {
        CompositionLocalProvider(LocalWifiSettings provides {}, LocalJoinCamera provides {}) {
            Box(Modifier.fillMaxSize().background(MonitorPalette.background)) {
                LinkCard(LinkStatus.STOPPED, WifiState.CAMERA_NETWORK, onRetry = {}, onSettings = {}, onHide = {})
            }
        }
    }
    File(path.removeSuffix(".png") + "-phone.png").writeBytes(phone.render().encodeToData(EncodedImageFormat.PNG)!!.bytes)
    phone.close()
}
