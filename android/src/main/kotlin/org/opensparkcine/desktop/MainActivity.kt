package org.opensparkcine.desktop

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.runtime.CompositionLocalProvider
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

private const val JOIN_TIMEOUT_MS = 45_000

class MainActivity : ComponentActivity() {
    private var model by mutableStateOf<CineViewModel?>(null)

    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }

    private val saved by lazy { getSharedPreferences("camera-wifi", MODE_PRIVATE) }

    private val scanner = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data ?: return@registerForActivityResult
        if (data.getBooleanExtra("system", false)) {
            openWifiSettings()
            return@registerForActivityResult
        }
        saved.edit()
            .putString("ssid", data.getStringExtra("ssid"))
            .putBoolean("system", false)
            .apply()
        keepPassword(data.getStringExtra("password").orEmpty())
        data.getStringExtra("ssid")?.let { model?.cameraNetwork = it }
        leaveWifi()
        joinWifi()
    }

    private fun keepPassword(password: String) {
        saved.edit().putString("secret", password.takeIf { it.isNotEmpty() }?.let(::seal)).remove("password").apply()
    }

    /**
     * Android's own Wi-Fi list. Whatever is picked there wins over the scanned network until the
     * next scan; coming back to the app joins again.
     */
    private fun openWifiSettings() {
        saved.edit().putBoolean("system", true).apply()
        leaveWifi()
        startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
    }
    /** Wi-Fi power saving delivers preview frames in bursts; this switches it off while we are in front. */
    private val lowLatency by lazy {
        applicationContext.getSystemService(WifiManager::class.java)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "opensparkcine:preview")
            .apply { setReferenceCounted(false) }
    }

    private val updater by lazy { androidUpdates(this) }

    private var joined = false
    private var onCameraNetwork = false

    /** Asks for the network unless we already hold it. */
    private fun ensureWifi() {
        if (joined && onCameraNetwork) return
        leaveWifi()
        joinWifi()
    }

    /**
     * Asks Android for the scanned camera network, or for whatever Wi-Fi the phone is on if nothing
     * was scanned yet. Android shows its own confirmation the first time it joins a network.
     */
    private fun joinWifi() {
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        saved.getString("ssid", null)?.takeUnless { saved.getBoolean("system", false) }?.let { ssid ->
            runCatching {
                val specifier = WifiNetworkSpecifier.Builder().setSsid(ssid)
                saved.getString("secret", null)?.let(::open)?.let(specifier::setWpa2Passphrase)
                request.setNetworkSpecifier(specifier.build())
            }
        }
        // Gives up after a while: Android must not keep knocking on a camera that refuses.
        connectivity.requestNetwork(request.build(), cameraWifi, JOIN_TIMEOUT_MS)
        joined = true
    }

    private fun leaveWifi() {
        if (joined) runCatching { connectivity.unregisterNetworkCallback(cameraWifi) }
        joined = false
        onCameraNetwork = false
        connectivity.bindProcessToNetwork(null)
    }

    private fun scanWifi() {
        scanner.launch(Intent(this, ScanActivity::class.java).putExtra("ssid", saved.getString("ssid", null)))
    }

    /**
     * The camera's Wi-Fi has no internet, so Android would send our traffic over mobile data.
     * Binding the process to the Wi-Fi network keeps it on the camera.
     */
    private val cameraWifi = object : ConnectivityManager.NetworkCallback() {
        override fun onUnavailable() {
            runOnUiThread { joined = false }
        }

        override fun onAvailable(network: Network) {
            connectivity.bindProcessToNetwork(network)
            runOnUiThread {
                onCameraNetwork = true
                model?.retry()
                // Android only holds a phone on a network without internet when the app asked for it by name.
                if (saved.getBoolean("system", false) || saved.getString("ssid", null) == null) {
                    model?.notice("Use Scan Wi-Fi screen, or the phone may switch to an internet network")
                }
            }
        }

        override fun onLost(network: Network) {
            connectivity.bindProcessToNetwork(null)
            runOnUiThread { onCameraNetwork = false }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Earlier builds kept the password as it was typed.
        saved.getString("password", null)?.let(::keepPassword)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            Box(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.displayCutout)) {
                model?.let { current ->
                    BackHandler(current.settingsOpen || current.openedClip != null || current.state?.isPlaybackMode == true) {
                        when {
                            current.settingsOpen -> current.settingsOpen = false
                            current.openedClip != null -> {
                                if (current.state?.playback?.isPlaying == true) current.togglePlay()
                                current.openedClip = null
                            }
                            else -> current.setMode(playback = false)
                        }
                    }
                    CompositionLocalProvider(
                        LocalScanWifiQr provides ::scanWifi,
                        LocalWifiSettings provides ::openWifiSettings,
                    ) { CineScreen(current) }
                }
            }
        }
    }

    // The camera takes one controller at a time, so we let go of it whenever the app is not visible.
    override fun onStart() {
        super.onStart()
        lowLatency.acquire()
        ensureWifi()
        model = CineViewModel().also {
            it.rejoinNetwork = ::ensureWifi
            saved.getString("ssid", null)?.let { name -> it.cameraNetwork = name }
            it.assists = AssistSettings.decode(saved.getString("assists", null))
            it.saveAssists = { text -> saved.edit().putString("assists", text).apply() }
            it.thumbnails = ClipThumbnails(java.io.File(filesDir, "thumbnails"))
            it.updater = updater
            it.start()
        }
    }

    override fun onStop() {
        model?.close()
        model = null
        // The Wi-Fi request stays: dropping it would let Android move the phone to an internet network
        // the moment the user looks at something else.
        lowLatency.release()
        super.onStop()
    }

    override fun onDestroy() {
        leaveWifi()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}
