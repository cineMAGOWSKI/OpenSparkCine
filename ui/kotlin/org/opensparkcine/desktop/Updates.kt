package org.opensparkcine.desktop

// Looks for a newer release on GitHub and downloads it. Installing is always the operator's step.

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opensparkcine.pixboom.LATEST_RELEASE_URL
import org.opensparkcine.pixboom.ReleaseFile
import org.opensparkcine.pixboom.isNewer
import org.opensparkcine.pixboom.releaseFile

/** What differs between Windows, macOS and Android. */
class UpdatePlatform(
    /** The end of the release file's name for this device. */
    val assetSuffix: String,
    val folder: File,
    /** What the button on a finished download says. */
    val openTitle: String,
    val open: (File) -> Unit,
    val connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    /** False on a connection the operator pays for. */
    val mayDownloadByItself: () -> Boolean = { true },
)

sealed class UpdateState(val text: String) {
    data object Idle : UpdateState("")
    data object Checking : UpdateState("Checking…")
    data object Current : UpdateState("Up to date")
    data object Offline : UpdateState("GitHub not reachable")
    data class Available(val file: ReleaseFile) : UpdateState("${file.version} is available")
    data class Downloading(val file: ReleaseFile, val percent: Int) : UpdateState("Downloading ${file.version}, $percent%")
    data class Ready(val file: ReleaseFile, val saved: File) : UpdateState("${file.version} downloaded")
}

/** Outlives the view model, so a download goes on when the screen is rebuilt. */
class Updater(private val platform: UpdatePlatform) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var state by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set
    val openTitle: String get() = platform.openTitle

    private var watching: Job? = null
    private var settings: () -> AssistSettings = { AssistSettings() }
    private var news: (String) -> Unit = {}

    /** Checks once, or every few minutes until there is internet. */
    fun watch(settings: () -> AssistSettings, news: (String) -> Unit) {
        this.settings = settings
        this.news = news
        if (watching != null) return
        watching = scope.launch {
            while (true) {
                if (settings().checkUpdates && (state == UpdateState.Idle || state == UpdateState.Offline)) look(settings())
                delay(if (state == UpdateState.Offline) 5 * 60_000L else 10_000L)
            }
        }
    }

    fun check(now: AssistSettings) {
        if (state is UpdateState.Checking || state is UpdateState.Downloading) return
        scope.launch { look(now) }
    }

    private suspend fun look(now: AssistSettings) {
        state = UpdateState.Checking
        val answer = withContext(Dispatchers.IO) { runCatching { read(LATEST_RELEASE_URL) }.getOrNull() }
        if (answer == null) {
            state = UpdateState.Offline
            return
        }
        val file = releaseFile(answer, platform.assetSuffix)?.takeIf { isNewer(it.version, APP_VERSION) }
        if (file == null) {
            state = UpdateState.Current
            return
        }
        val saved = File(platform.folder, file.name)
        if (withContext(Dispatchers.IO) { matches(saved, file) }) {
            state = UpdateState.Ready(file, saved)
        } else {
            state = UpdateState.Available(file)
            if (now.downloadUpdates && platform.mayDownloadByItself()) return download()
        }
        news("Version ${file.version} is available, see Settings")
    }

    fun download() {
        val file = (state as? UpdateState.Available)?.file ?: return
        state = UpdateState.Downloading(file, 0)
        scope.launch {
            val saved = try {
                withContext(Dispatchers.IO) { fetch(file) }
            } catch (error: IOException) {
                state = UpdateState.Available(file)
                news("Update download failed")
                return@launch
            }
            state = UpdateState.Ready(file, saved)
            news("Version ${file.version} downloaded, see Settings")
        }
    }

    fun open() {
        val saved = (state as? UpdateState.Ready)?.saved ?: return
        runCatching { platform.open(saved) }.onFailure { news("Could not open ${saved.name}") }
    }

    private fun connection(url: String): HttpURLConnection = platform.connect(URL(url)).apply {
        connectTimeout = 10_000
        readTimeout = 20_000
        setRequestProperty("User-Agent", "OpenSparkCine")
        if (responseCode != 200) throw IOException("HTTP $responseCode")
    }

    private fun read(url: String): String = connection(url).inputStream.use { it.readBytes().decodeToString() }

    private suspend fun fetch(file: ReleaseFile): File {
        platform.folder.mkdirs()
        val part = File(platform.folder, file.name + ".part")
        connection(file.url).inputStream.use { input ->
            part.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var done = 0L
                var shown = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    done += count
                    val percent = (done * 100 / file.size.coerceAtLeast(1)).toInt().coerceIn(0, 100)
                    if (percent != shown) {
                        shown = percent
                        withContext(Dispatchers.Main) { state = UpdateState.Downloading(file, percent) }
                    }
                }
            }
        }
        val saved = File(platform.folder, file.name)
        saved.delete()
        if (!matches(part, file) || !part.renameTo(saved)) {
            part.delete()
            throw IOException("The download does not match the release")
        }
        return saved
    }

    /** The size, and the checksum GitHub publishes for the file. */
    private fun matches(saved: File, file: ReleaseFile): Boolean {
        if (!saved.isFile || saved.length() != file.size) return false
        val expected = file.sha256 ?: return true
        val digest = MessageDigest.getInstance("SHA-256")
        saved.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }.equals(expected, ignoreCase = true)
    }
}
