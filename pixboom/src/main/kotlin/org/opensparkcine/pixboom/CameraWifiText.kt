package org.opensparkcine.pixboom

/** The network of a camera. */
public data class WifiCredentials(val ssid: String, val password: String)

/**
 * Reads "SSID: …" and "Password: …" off the camera's Wi-Fi screen, as text recognition returns it.
 * The QR code beside them only holds the address of the web page (firmware 1.3.9), not the network.
 */
public fun parseCameraWifiText(text: String): WifiCredentials? {
    val ssid = Regex("""SSID\s*[:;]\s*(\S+)""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1) ?: return null
    // Generated passwords are letters and digits; recognition tends to split them with spaces.
    val password = Regex("""Pass\s*word\s*[:;][ \t]*\n?[ \t]*([A-Za-z0-9 ]+)""", RegexOption.IGNORE_CASE)
        .find(text)?.groupValues?.get(1)?.replace(" ", "")?.takeIf { it.length >= 8 } ?: return null
    return WifiCredentials(ssid, password)
}
