package org.opensparkcine.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.LocalWindowExceptionHandlerFactory
import androidx.compose.ui.window.WindowExceptionHandler
import androidx.compose.ui.window.WindowExceptionHandlerFactory
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.io.File
import org.opensparkcine.pixboom.LinkStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalComposeUiApi::class)
fun main(args: Array<String>) {
    // Narzędzie deweloperskie: --render=plik.png rysuje ekran z żywą kamerą bez otwierania okna.
    args.firstOrNull { it.startsWith("--render=") }?.let { return renderToFile(it.substringAfter('='), "--media" in args, args.filter { a -> a.startsWith("--click=") }, args.firstOrNull { a -> a.startsWith("--height=") }?.substringAfter('=')?.toInt() ?: 830) }

    // Developer tool: --demo=folder draws the README screenshots against tools/demo-camera.mjs.
    args.firstOrNull { it.startsWith("--demo=") }?.let { return renderDemo(it.substringAfter('=')) }

    // Developer tool: --notices=file.png draws every wording of the connection card.
    args.firstOrNull { it.startsWith("--notices=") }?.let { return renderNotices(it.substringAfter('=')) }

    // Every crash leaves its stack trace in %USERPROFILE%\.opensparkcine\crash.log.
    Thread.setDefaultUncaughtExceptionHandler { _, error -> logCrash(error) }

    application {
        val model = remember {
            CineViewModel().also {
                val saved = java.util.prefs.Preferences.userRoot().node("opensparkcine")
                it.assists = AssistSettings.decode(saved.get("assists", null))
                it.saveAssists = { text -> saved.put("assists", text) }
                it.cameraNetwork = saved.get("cameraNetwork", CAMERA_SSID)
                it.thumbnails = ClipThumbnails(File(System.getProperty("user.home"), ".opensparkcine/thumbnails"))
                it.updater = desktopUpdates()
            }
        }
        val keys = remember { HeldKeys() }
        LaunchedEffect(Unit) { model.start() }
        // The camera answering is the proof that this Wi-Fi is its network: remember the name.
        LaunchedEffect(model.link, model.wifi) {
            if (model.link != LinkStatus.CONTROLLING || model.wifi != WifiState.CAMERA_NETWORK) return@LaunchedEffect
            withContext(Dispatchers.IO) { currentWifiName() }?.let {
                model.cameraNetwork = it
                java.util.prefs.Preferences.userRoot().node("opensparkcine").put("cameraNetwork", it)
            }
        }
        LaunchedEffect(Unit) {
            var first = true
            while (true) {
                val wifi = withContext(Dispatchers.IO) { readWifiState() }
                model.wifiChanged(wifi)
                // Once per launch. With no network at all, join the camera's; never pull the computer
                // off another one unasked, only show the list.
                if (first) when (wifi) {
                    WifiState.NOT_CONNECTED -> launch { joinCameraOrShowList(model.cameraNetwork) }
                    WifiState.OFF, WifiState.OTHER_NETWORK -> openWifiList()
                    else -> {}
                }
                first = false
                delay(2_000)
            }
        }
        val scope = rememberCoroutineScope()
        CompositionLocalProvider(
            LocalWindowExceptionHandlerFactory provides CrashHandler,
            LocalWifiSettings provides ::openWifiList,
            LocalJoinCamera provides if (onWindows) ({ scope.launch { joinCameraOrShowList(model.cameraNetwork) }; Unit }) else null,
        ) {
        Window(
            onCloseRequest = {
                model.close()
                exitApplication()
            },
            title = "OpenSparkCine",
            icon = remember { appIcon() },
            state = rememberWindowState(size = DpSize(1366.dp, 860.dp)),
            onKeyEvent = { event ->
                // A held key repeats; record must toggle once per press.
                if (event.key == Key.R) {
                    if (event.type == KeyEventType.KeyUp) keys.record = false
                    else if (event.type == KeyEventType.KeyDown) {
                        if (keys.record) return@Window true
                        keys.record = true
                    }
                }
                if (event.type != KeyEventType.KeyDown || model.locked || model.settingsOpen) return@Window false
                val playback = model.state?.isPlaybackMode == true
                when (event.key) {
                    Key.R -> model.toggleRecord()
                    Key.Spacebar -> if (playback) model.togglePlay() else return@Window false
                    Key.DirectionLeft -> if (playback) model.step(forward = false) else return@Window false
                    Key.DirectionRight -> if (playback) model.step(forward = true) else return@Window false
                    else -> return@Window false
                }
                true
            },
        ) {
            CineScreen(model)
        }
        }
    }
}

private fun appIcon(): BitmapPainter {
    val bytes = HeldKeys::class.java.getResourceAsStream("/icon.png")!!.use { it.readBytes() }
    return BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap())
}

private class HeldKeys {
    var record = false
}

private fun logCrash(error: Throwable) {
    error.printStackTrace()
    runCatching {
        val log = File(System.getProperty("user.home"), ".opensparkcine/crash.log")
        log.parentFile.mkdirs()
        log.appendText("${java.time.LocalDateTime.now()}\n${error.stackTraceToString()}\n")
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private object CrashHandler : WindowExceptionHandlerFactory {
    override fun exceptionHandler(window: java.awt.Window) = WindowExceptionHandler { error ->
        logCrash(error)
        throw error
    }
}
