package org.opensparkcine.desktop

// What the connection card says, from the link to the camera and the device's own Wi-Fi.

import org.opensparkcine.pixboom.LinkStatus

enum class WifiState {
    /** The platform does not tell. */
    UNKNOWN,
    OFF,
    NOT_CONNECTED,
    OTHER_NETWORK,

    /** On a Wi-Fi with the camera's addresses; a home network can use them too. */
    CAMERA_NETWORK,
}

/** The camera's network name as it ships. */
const val CAMERA_SSID: String = "pixboom-spark"

internal data class LinkText(val title: String, val detail: String, val hint: String? = null)

/**
 * Null while we control the camera. Without its network the camera's side is not worth guessing at.
 * Lines are broken by hand, one sentence or phrase each, so no word is ever left alone on a line.
 */
internal fun linkText(link: LinkStatus, wifi: WifiState, network: String = CAMERA_SSID): LinkText? {
    if (link == LinkStatus.CONTROLLING) return null
    if (link == LinkStatus.OCCUPIED) return LinkText("Camera in use", "Another device is controlling the camera.")
    val name = if (network == CAMERA_SSID) "Default name: $network" else "Last used: $network"
    // Seen with the real camera: sometimes only restarting both ends brings it back.
    val restart = if (link == LinkStatus.STOPPED) "\nStill nothing? Restart Wi-Fi and the camera." else ""
    return when (wifi) {
        WifiState.OFF -> LinkText("Wi-Fi is off", "Turn Wi-Fi on and join the camera's network.\n$name")
        WifiState.NOT_CONNECTED -> LinkText(
            "Not connected to Wi-Fi", "Join the camera's network.\n$name",
            "Cannot get in? Another device is probably on it.\nThe camera accepts one at a time.",
        )
        WifiState.OTHER_NETWORK -> LinkText("Not on the camera's Wi-Fi", "Leave this network and join the camera's.\n$name")
        WifiState.UNKNOWN, WifiState.CAMERA_NETWORK -> {
            val (title, detail) = when (link) {
                LinkStatus.CONNECTING -> "Connecting to camera…" to
                    if (wifi == WifiState.UNKNOWN) "Join the camera's network.\n$name" else "Waiting for the camera to answer."
                LinkStatus.DISCONNECTED -> "Camera disconnected" to "Reconnecting automatically."
                else -> "Camera not responding" to "Stopped trying, so the camera is not flooded."
            }
            LinkText(
                title, detail,
                (if (wifi == WifiState.UNKNOWN) "Is this device on the camera's Wi-Fi?\nAnother device may be using the camera."
                else "Is this the camera's Wi-Fi?\nAnother device may be using the camera.") + restart,
            )
        }
    }
}
