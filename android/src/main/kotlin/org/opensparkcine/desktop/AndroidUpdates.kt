package org.opensparkcine.desktop

// Android: the APK is downloaded into the app's cache and handed to the system installer.

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection

internal fun androidUpdates(context: Context): Updater {
    val app = context.applicationContext
    val connectivity = app.getSystemService(ConnectivityManager::class.java)

    // Our process is bound to the camera's Wi-Fi, which has no internet: ask for another network.
    @Suppress("DEPRECATION")
    fun internet(): Network? = connectivity.allNetworks.firstOrNull {
        connectivity.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }

    return Updater(
        UpdatePlatform(
            assetSuffix = ".apk",
            folder = File(app.cacheDir, "updates"),
            openTitle = "Install",
            open = { file ->
                val uri = FileProvider.getUriForFile(app, "${app.packageName}.updates", file)
                app.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            },
            connect = { url ->
                val network = internet() ?: throw IOException("No internet")
                network.openConnection(url) as HttpURLConnection
            },
            mayDownloadByItself = {
                internet()?.let(connectivity::getNetworkCapabilities)
                    ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
            },
        ),
    )
}
