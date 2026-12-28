package org.opensparkcine.pixboom

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSource
import org.json.JSONObject
import java.io.IOException
import java.net.Proxy
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

public enum class LinkStatus {
    CONNECTING,

    /** Kamera przyznała nam sterowanie. */
    CONTROLLING,

    /** Kamerą steruje inne urządzenie (Spark obsługuje jedno naraz). */
    OCCUPIED,

    DISCONNECTED,

    /** Gave up after several failures; only [PixboomClient.retry] or a new network starts again. */
    STOPPED,
}

/** What has happened to the link since the app started, for the Settings screen. */
public data class ConnectionStats(val attempts: Int = 0, val lastProblem: String? = null)

/** Odmowa lub błąd komendy; [code] to kod zwrócony przez kamerę. */
public class PixboomException(public val code: String, message: String) : IOException(message)

/**
 * Klient protokołu web-remote Pixboom Spark (firmware 1.3.9): zdarzenia i stan przez WebSocket,
 * komendy przez HTTP, podgląd MJPEG i klatki JPEG na osobnym porcie.
 */
public class PixboomClient(
    private val host: String = "192.168.1.1",
    private val videoPort: Int = 18081,
    private val deviceName: String = "OpenSparkCine",
) {
    private val clientId = "opc-" + UUID.randomUUID().toString().replace("-", "")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val commandLock = Mutex()
    private val reloadCounter = AtomicLong()

    private val http = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(13, TimeUnit.SECONDS)
        .build()
    private val videoHttp = http.newBuilder().readTimeout(5, TimeUnit.SECONDS).build()
    private val streamHttp = http.newBuilder().readTimeout(0, TimeUnit.SECONDS).build()

    private val mutableLink = MutableStateFlow(LinkStatus.CONNECTING)
    public val link: StateFlow<LinkStatus> = mutableLink
    private val mutableState = MutableStateFlow<PixboomState?>(null)
    public val state: StateFlow<PixboomState?> = mutableState

    private val mutableConnection = MutableStateFlow(ConnectionStats())
    public val connection: StateFlow<ConnectionStats> = mutableConnection

    private fun problem(text: String) {
        mutableConnection.value = mutableConnection.value.copy(lastProblem = text)
    }

    private var loop: Job? = null

    @Volatile
    private var socket: WebSocket? = null

    public fun start() {
        if (loop?.isActive == true) return
        loop = scope.launch {
            var failures = 0
            while (failures < MAX_ATTEMPTS) {
                mutableLink.value = LinkStatus.CONNECTING
                val started = System.nanoTime()
                mutableConnection.value = mutableConnection.value.copy(attempts = mutableConnection.value.attempts + 1)
                val answered = runSocket()
                mutableLink.value = LinkStatus.DISCONNECTED
                mutableState.value = null
                // Only a link that lasted counts as recovered: a camera that answers and drops at once
                // must not be hit again straight away.
                failures = if (answered && System.nanoTime() - started > STABLE_NANOS) 1 else failures + 1
                if (failures < MAX_ATTEMPTS) delay(reconnectDelayMillis(failures))
            }
            mutableLink.value = LinkStatus.STOPPED
        }
    }

    /** Zamyka łącze. Nigdy nie wysyła komend do kamery (nie zatrzymuje nagrywania). */
    public fun close() {
        socket?.close(1000, null)
        scope.cancel()
        http.dispatcher.executorService.shutdown()
        http.connectionPool.evictAll()
        mutableLink.value = LinkStatus.DISCONNECTED
    }

    /** Asks for control again, or starts a fresh round of attempts after giving up. */
    public fun retry() {
        if (link.value == LinkStatus.OCCUPIED) socket?.send(hello()) else reconnect()
    }

    /** A fresh round of attempts, at once. Does nothing while the camera is answering. */
    public fun reconnect() {
        if (link.value == LinkStatus.CONTROLLING || link.value == LinkStatus.OCCUPIED) return
        loop?.cancel()
        loop = null
        start()
    }

    private fun hello(): String = JSONObject()
        .put("type", "hello")
        .put("clientId", clientId)
        .put("deviceName", deviceName)
        .put("deviceInfo", JSONObject().put("userAgent", "OpenSparkCine").put("platform", "PC"))
        .toString()

    /** Jedno życie WebSocketu. Zwraca true, jeśli kamera kiedykolwiek odpowiedziała. */
    private suspend fun runSocket(): Boolean {
        val messages = Channel<String>(Channel.UNLIMITED)
        val webSocket = http.newWebSocket(
            Request.Builder().url("ws://$host/api/v1/events").build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(hello())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    messages.trySend(text)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    problem("Camera closed the link ($code)")
                    webSocket.close(1000, null)
                    messages.close()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    problem(response?.let { "Camera refused: HTTP ${it.code}" } ?: t.message ?: t.javaClass.simpleName)
                    messages.close()
                }
            },
        )
        socket = webSocket
        var answered = false
        val ping = scope.launch {
            while (true) {
                delay(1_000)
                webSocket.send("""{"type":"ping"}""")
            }
        }
        try {
            while (true) {
                // Kamera odpowiada na ping co sekundę; 12 s ciszy oznacza zerwane łącze.
                val result = withTimeoutOrNull(12_000) { messages.receiveCatching() }
                if (result == null) {
                    problem("No answer for 12 s")
                    break
                }
                val text = result.getOrNull() ?: break
                answered = true
                if (!handle(text)) break
            }
        } finally {
            ping.cancel()
            if (socket === webSocket) socket = null
            webSocket.cancel()
        }
        return answered
    }

    /** False = zamknij to połączenie i zestaw nowe. */
    private fun handle(text: String): Boolean {
        val message = runCatching { JSONObject(text) }.getOrNull() ?: return true
        when (message.optString("type")) {
            "control.granted" -> mutableLink.value = LinkStatus.CONTROLLING
            "control.denied" -> mutableLink.value = LinkStatus.OCCUPIED
            "control.available" -> if (mutableLink.value == LinkStatus.OCCUPIED) socket?.send(hello())
            "control.revoked" -> {
                problem("Another device took control")
                return false
            }
            "wifi.off" -> {
                problem("Camera switched its Wi-Fi off")
                return false
            }
            "state.snapshot" -> message.optJSONObject("data")?.let { publish(it) }
            "command.result" -> message.optJSONObject("state")?.let { publish(it) }
        }
        return true
    }

    private fun publish(data: JSONObject) {
        runCatching { PixboomState.parse(data) }.onSuccess { mutableState.value = it }
    }

    // ---- komendy ----

    public suspend fun setParameter(param: PixboomParam, optionIndex: Int) {
        post("parameters/${param.key}", JSONObject().put("optionIndex", optionIndex))
    }

    /** Measures white balance on what the camera sees now and applies it, tint included. */
    public suspend fun autoWhiteBalance() {
        post("awb", JSONObject())
    }

    /** Firmware version and build date; null when the camera does not answer. */
    public suspend fun firmware(): String? = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request.Builder().url("http://$host/api/v1/health").build()).execute().use { response ->
                val json = runCatching { JSONObject(response.body.string()) }.getOrNull()
                json?.str("firmwareVersion")?.let { version ->
                    listOfNotNull(version, json.str("buildDate")?.substringBefore(' ')).joinToString(", built ")
                }
            }
        } catch (_: IOException) {
            null
        }
    }

    public suspend fun setRecordMode(mode: RecordMode) {
        post("recording/mode", JSONObject().put("mode", mode.command))
    }

    /** The letter that starts reel and clip names, A to Z. */
    public suspend fun setCameraId(id: Char) {
        post("settings/camera-id", JSONObject().put("cameraId", id.toString()))
    }

    /** The camera refuses to switch outputs on without a format: [formatIndex] is required except for off. */
    public suspend fun setOutputPorts(ports: OutputPorts, formatIndex: Int?) {
        val body = JSONObject().put("ports", ports.key)
        formatIndex?.let { body.put("optionIndex", it) }
        post("settings/output-format", body)
    }

    /** [index] is a position in the list of the ports that are on now. */
    public suspend fun setOutputFormat(index: Int) {
        post("settings/output-format", JSONObject().put("optionIndex", index))
    }

    /** Signal formats per port combination; empty when the camera does not answer. */
    public suspend fun outputFormats(): Map<OutputPorts, List<OutputFormat>> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url("http://$host/api/v1/settings/output-format").build()
            http.newCall(request).execute().use { response ->
                runCatching { JSONObject(response.body.string()).optJSONObject("data") }.getOrNull()
                    ?.let(::parseOutputFormats).orEmpty()
            }
        } catch (_: IOException) {
            emptyMap()
        }
    }

    public suspend fun record(command: String) {
        post("recording/commands", JSONObject().put("command", command))
    }

    public suspend fun setMode(mode: String) {
        post("mode", JSONObject().put("mode", mode))
    }

    public suspend fun loadClip(index: Int) {
        playback(JSONObject().put("command", "load_clip").put("index", index))
    }

    public suspend fun play() {
        playback(JSONObject().put("command", "play"))
    }

    public suspend fun pause() {
        playback(JSONObject().put("command", "pause"))
    }

    public suspend fun step(forward: Boolean, frames: Int = 1) {
        val command = if (forward) "step_forward" else "step_backward"
        playback(JSONObject().put("command", command).put("frames", frames))
    }

    public suspend fun fastForward(speed: Int) {
        playback(JSONObject().put("command", "fast_forward").put("speed", speed))
    }

    public suspend fun seek(frame: Long, totalFrames: Long) {
        val percent = if (totalFrames > 0) Math.round(frame * 100.0 / totalFrames) else 0
        playback(
            JSONObject().put("command", "seek").put("frame", maxOf(0, frame - 1)).put("percent", percent),
        )
    }

    private suspend fun playback(body: JSONObject) = post("playback/commands", body)

    private suspend fun post(path: String, body: JSONObject) {
        if (link.value != LinkStatus.CONTROLLING) {
            throw PixboomException("NO_CONTROL", "No control of the camera")
        }
        commandLock.withLock {
            withContext(Dispatchers.IO) {
                // Kamera odrzuca komendę, jeśli ten klient nie odpytał chwilę wcześniej /health.
                val health = Request.Builder().url("http://$host/api/v1/health?clientId=$clientId").build()
                http.newCall(health).execute().use { response ->
                    if (!response.isSuccessful) throw PixboomException("HEALTH_CHECK_FAILED", "Camera health check failed")
                }
                // text/plain — tak wysyła oryginalna strona; kamera parsuje treść jako JSON.
                val request = Request.Builder()
                    .url("http://$host/api/v1/$path")
                    .post(body.put("clientId", clientId).toString().toRequestBody("text/plain;charset=UTF-8".toMediaType()))
                    .build()
                http.newCall(request).execute().use { response ->
                    val json = runCatching { JSONObject(response.body.string()) }.getOrNull()
                    if (!response.isSuccessful || json?.opt("ok") == false) {
                        val error = json?.optJSONObject("error")
                        val code = error?.str("code") ?: json?.str("error") ?: "HTTP_${response.code}"
                        throw PixboomException(code, error?.str("message") ?: json?.str("message") ?: code)
                    }
                }
            }
        }
    }

    // ---- obraz ----

    /** Kamera odrzuca `reload` nie większy od poprzedniego, także po restarcie aplikacji. */
    private fun nextReload(): Long = reloadCounter.updateAndGet { maxOf(System.currentTimeMillis(), it + 1) }

    private fun videoUrl(resource: String): String =
        "http://$host:$videoPort/api/v1/streams/$resource?clientId=$clientId&reload=${nextReload()}"

    /** Klatki JPEG z podglądu na żywo; kończy się wyjątkiem lub końcem strumienia — wtedy zbierz ponownie. */
    public fun liveFrames(): Flow<ByteArray> = flow {
        val call = streamHttp.newCall(Request.Builder().url(videoUrl("live.mjpeg")).build())
        coroutineScope {
            val lastFrame = AtomicLong(System.nanoTime())
            // Ends a blocked read: when the collector leaves, or when frames stop although some are due.
            val watchdog = launch {
                try {
                    while (true) {
                        delay(500)
                        val now = state.value
                        if (now != null && now.isPlaybackMode && !now.playback.isPlaying) {
                            lastFrame.set(System.nanoTime())
                        } else if (System.nanoTime() - lastFrame.get() > STREAM_STALL_NANOS) {
                            break
                        }
                    }
                } finally {
                    call.cancel()
                }
            }
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) throw IOException("MJPEG HTTP ${response.code}")
                    val source = response.body.source()
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val frame = readMjpegPart(source) ?: break
                        lastFrame.set(System.nanoTime())
                        emit(frame)
                    }
                }
            } finally {
                watchdog.cancel()
            }
        }
    }.flowOn(Dispatchers.IO)

    /** Pojedyncza klatka zatrzymanego odtwarzania; null, gdy kamera jeszcze jej nie ma (425). */
    public suspend fun snapshot(frame: Long, generation: Long): ByteArray? = withContext(Dispatchers.IO) {
        val url = videoUrl("snapshot.jpeg") + "&generation=$generation&frame=$frame"
        videoHttp.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (response.code == 200) response.body.bytes() else null
        }
    }
}

/** How often a dead link is tried before the app stops on its own. */
public const val MAX_ATTEMPTS: Int = 5
private const val STABLE_NANOS = 30_000_000_000L

/** Pause after the [failures]th failure in a row: 2, 4, 8, then 15 s. */
public fun reconnectDelayMillis(failures: Int): Long = minOf(15_000L, 1_000L shl failures.coerceIn(1, 4))

private const val MAX_FRAME_BYTES = 8 * 1024 * 1024
private const val STREAM_STALL_NANOS = 5_000_000_000L

/** Jedna część multipart/x-mixed-replace z nagłówkiem Content-Length; null na końcu strumienia. */
internal fun readMjpegPart(source: BufferedSource): ByteArray? {
    var length = -1
    var headerSeen = false
    while (true) {
        val line = source.readUtf8Line() ?: return null
        if (line.isEmpty()) {
            if (headerSeen) break else continue
        }
        headerSeen = true
        if (line.startsWith("Content-Length:", ignoreCase = true)) {
            length = line.substringAfter(':').trim().toIntOrNull() ?: -1
        }
    }
    if (length !in 1..MAX_FRAME_BYTES) throw IOException("MJPEG: bad frame length ($length)")
    return source.readByteArray(length.toLong())
}
