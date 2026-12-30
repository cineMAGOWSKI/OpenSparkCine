package org.opensparkcine.desktop

// Windows and macOS: the new release lands in Downloads; the operator unpacks or installs it.

import java.io.File

internal fun desktopUpdates(): Updater {
    val windows = System.getProperty("os.name").startsWith("Windows")
    val suffix = when {
        windows -> "windows-x64.zip"
        System.getProperty("os.arch") == "aarch64" -> "macos-apple-silicon.dmg"
        else -> "macos-intel.dmg"
    }
    return Updater(
        UpdatePlatform(
            assetSuffix = suffix,
            folder = File(System.getProperty("user.home"), "Downloads"),
            openTitle = if (windows) "Show file" else "Open",
            open = { file ->
                val command = if (windows) listOf("explorer.exe", "/select,", file.absolutePath)
                else listOf("open", file.absolutePath)
                ProcessBuilder(command).start()
            },
        ),
    )
}
