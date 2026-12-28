package org.opensparkcine.pixboom

import org.json.JSONObject

// Model stanu z ramki `state.snapshot`. Brak pola = null (nieznane), nigdy 0 ani false na zgadywanie.

/** Parametry zdjęciowe; [key] to nazwa w `quickParams` i w ścieżce /api/v1/parameters/{key}. */
public enum class PixboomParam(public val key: String, public val title: String) {
    FPS("fps", "FPS"),
    RESOLUTION("resolution", "RESOLUTION"),
    SHUTTER("shutter", "SHUTTER"),
    IRIS("iris", "IRIS"),
    ISO("iso", "ISO"),
    WHITE_BALANCE("whiteBalance", "WB"),
}

/** The camera reports white balance and tint as one label, "5500K+00.0CC". */
public data class WhiteBalanceLabel(val kelvin: Int, val tint: Double) {
    val kelvinText: String get() = "${kelvin}K"

    /** Worded like OpenCine's tint drum. */
    val tintText: String get() = if (tint == 0.0) "Neutral" else "%+.1f".format(java.util.Locale.ROOT, tint)

    public companion object {
        private val PATTERN = Regex("""\s*(\d+)\s*[Kk]\s*(?:([+-]?\d+(?:\.\d+)?)\s*CC)?\s*""")

        public fun parse(label: String): WhiteBalanceLabel? {
            val match = PATTERN.matchEntire(label) ?: return null
            return WhiteBalanceLabel(match.groupValues[1].toInt(), match.groupValues[2].toDoubleOrNull() ?: 0.0)
        }
    }
}

/** Clips play back at 24 frames a second whatever rate they were shot at (measured on firmware 1.3.9). */
public const val PLAYBACK_FPS: Double = 24.0

public data class ParamOption(val index: Int, val label: String, val disabled: Boolean)

public data class ParamGroup(
    /** Wartość zgłoszona przez kamerę; może nie występować na liście (np. zmierzony AWB). */
    val value: String?,
    val currentIndex: Int?,
    val options: List<ParamOption>,
    val enabled: Boolean,
)

public data class Clip(
    val index: Int,
    val name: String,
    val recordTime: String?,
    val fps: String?,
    val resolution: String?,
    val shutter: String?,
    val iso: String?,
    val whiteBalance: String?,
    val fileSize: String?,
    val durationSeconds: Double?,
    val totalFrames: Long?,
)

public data class PlaybackState(
    val selectedFile: String?,
    val state: String?,
    val currentFrames: Long,
    val totalFrames: Long,
    val speed: Int,
    val files: List<Clip>,
) {
    val isPlaying: Boolean get() = state.equals("playing", ignoreCase = true)
}

/** Co robi przycisk nagrywania w danym stanie (tryby bez pre-rec, PRE-REC i BUFFER). */
public data class RecordButton(val label: String, val command: String, val recording: Boolean)

/** Recording modes; [command] is what `recording/mode` takes, [profile] what the state reports. */
public enum class RecordMode(public val command: String, public val profile: String, public val title: String) {
    NORMAL("no-pre", "no-pre", "Normal"),
    PRE_RECORD("pre-rec", "pre", "Pre-record"),
    BUFFER("buf", "buf", "Buffer"),
}

/** Monitor outputs; [key] is the camera's name for the combination. */
public enum class OutputPorts(public val key: String, public val title: String) {
    OFF("off", "Off"),
    HDMI("hdmi", "HDMI"),
    SDI("sdi", "SDI"),
    BOTH("hdmi&sdi", "HDMI + SDI"),
}

/** One signal format a port combination offers, "1920x1080@59.94Hz". [index] selects it. */
public data class OutputFormat(val index: Int, val label: String) {
    val size: String get() = label.substringBefore('@').let { if (it == "3840x2160") "UHD" else if (it == "1920x1080") "HD" else it }
    val rate: String get() = label.substringAfter('@', "").removeSuffix("Hz")
}

/** Formats by port combination, from GET `settings/output-format`. */
public fun parseOutputFormats(data: JSONObject): Map<OutputPorts, List<OutputFormat>> {
    val groups = data.optJSONArray("groups") ?: return emptyMap()
    // The list also holds the "off" group serialised as arrays; only objects describe formats.
    return (0 until groups.length()).mapNotNull { groups.optJSONObject(it) }.mapNotNull { group ->
        val ports = OutputPorts.entries.firstOrNull { it.key == group.str("ports") } ?: return@mapNotNull null
        val items = group.optJSONArray("items") ?: return@mapNotNull null
        ports to (0 until items.length()).mapNotNull { position ->
            val item = items.optJSONObject(position) ?: return@mapNotNull null
            OutputFormat(item.optInt("index", position), item.str("value") ?: return@mapNotNull null)
        }
    }.toMap()
}

public data class PixboomState(
    val mode: String,
    val isRecording: Boolean?,
    val recordPhase: String?,
    val recordProfile: String?,
    val canAdjustParams: Boolean,
    val transitionBusy: Boolean,
    val params: Map<PixboomParam, ParamGroup>,
    val reel: String?,
    val cameraSn: String?,
    val voltage: Double?,
    val storageFreeGb: Double?,
    val storageTotalGb: Double?,
    val sensorTemp: Double?,
    val socTemp: Double?,
    val outputFormat: String?,
    val playback: PlaybackState,
    val previewWidth: Int?,
    val previewHeight: Int?,
    val previewFps: Int?,
    val jpegSequence: Long,
    val frameGeneration: Long,
    val cameraId: String? = null,
    val outputPorts: String? = null,
    val previewBytesPerSecond: Long? = null,
    val previewJpegQuality: Int? = null,
    /** The camera's own screen is magnified. */
    val cameraZoomed: Boolean? = null,
    val halfPressed: Boolean? = null,
    val recordLocked: Boolean? = null,
) {
    val isPlaybackMode: Boolean get() = mode == "playback"

    /** Proporcje zapisu (szerokość/wysokość) z bieżącej rozdzielczości lub odtwarzanego klipu. */
    val pictureAspect: Double?
        get() {
            val label = if (isPlaybackMode) {
                playback.files.firstOrNull { it.name == playback.selectedFile }?.resolution
            } else {
                params[PixboomParam.RESOLUTION]?.value
            }
            val match = Regex("""(\d{3,5})\s*x\s*(\d{3,5})""").find(label ?: return null) ?: return null
            return match.groupValues[1].toDouble() / match.groupValues[2].toDouble()
        }

    public fun recordButton(): RecordButton {
        val profile = recordProfile ?: "no-pre"
        val buffering = recordPhase == "pre" || recordPhase == "buf" || recordPhase == "buffer"
        return when {
            isRecording == true ->
                RecordButton("STOP", if (profile == "buf") "stop_buffer" else "stop_record", true)
            buffering && profile == "pre" -> RecordButton("REC", "start_record", false)
            buffering && profile == "buf" -> RecordButton("STOP", "stop_buffer", true)
            profile == "pre" -> RecordButton("PRE-REC", "start_pre", false)
            profile == "buf" -> RecordButton("BUFFER", "start_buffer", false)
            else -> RecordButton("REC", "start_record", false)
        }
    }

    public companion object {
        public fun parse(json: JSONObject): PixboomState {
            val recording = json.optJSONObject("recording")
            val playback = json.optJSONObject("playback")
            val storage = json.optJSONObject("storage")
            val thermal = json.optJSONObject("thermal")
            val info = json.optJSONObject("info")
            val quick = json.optJSONObject("quickParams")
            return PixboomState(
                mode = json.str("activeMode") ?: json.str("mode") ?: "live",
                isRecording = recording?.bool("isRecording") ?: json.bool("isRecording"),
                recordPhase = (recording?.str("phase") ?: json.str("recordState"))?.lowercase(),
                recordProfile = (recording?.str("profile") ?: json.str("recordProfile"))?.lowercase()
                    ?.let {
                        // The same mode goes by two names; the app keeps the short one.
                        when (it) {
                            "pre-rec" -> "pre"
                            "buffer" -> "buf"
                            else -> it
                        }
                    },
                canAdjustParams = json.bool("canAdjustParams") ?: false,
                transitionBusy = json.bool("cameraTransitionBusy") ?: false,
                params = PixboomParam.entries.mapNotNull { param ->
                    quick?.optJSONObject(param.key)?.let { param to parseGroup(it) }
                }.toMap(),
                reel = info?.str("reel") ?: json.str("reel"),
                cameraSn = json.str("cameraSn")?.takeUnless { it == "UNKNOWN" },
                voltage = json.num("voltage"),
                storageFreeGb = storage?.num("freeGb"),
                storageTotalGb = storage?.num("totalGb"),
                sensorTemp = thermal?.num("sensor") ?: json.num("temperature"),
                socTemp = thermal?.num("soc"),
                outputFormat = json.str("outputFormat"),
                playback = parsePlayback(playback),
                previewWidth = json.num("webVideoWidth")?.toInt()?.takeIf { it > 0 },
                previewHeight = json.num("webVideoHeight")?.toInt()?.takeIf { it > 0 },
                previewFps = json.num("webVideoFps")?.toInt(),
                jpegSequence = json.optLong("webJpegSequence"),
                frameGeneration = json.optLong("playbackFrameGeneration"),
                cameraId = json.str("cameraId"),
                outputPorts = json.str("outputPorts"),
                previewBytesPerSecond = json.num("webTotalBytesPerSecond")?.toLong(),
                previewJpegQuality = json.num("webVideoAdaptiveJpegQuality")?.toInt(),
                cameraZoomed = json.bool("cameraZoomed"),
                halfPressed = recording?.bool("halfHeld") ?: json.bool("halfHeld"),
                recordLocked = recording?.bool("locked") ?: json.bool("recordLocked"),
            )
        }

        private fun parseGroup(group: JSONObject): ParamGroup {
            val array = group.optJSONArray("items")
            val options = (0 until (array?.length() ?: 0)).mapNotNull { position ->
                val item = array!!.optJSONObject(position) ?: return@mapNotNull null
                ParamOption(
                    index = item.optInt("index", position),
                    label = item.str("label") ?: return@mapNotNull null,
                    disabled = item.bool("disabled") ?: false,
                )
            }
            return ParamGroup(
                value = group.str("value"),
                currentIndex = group.num("currentIndex")?.toInt(),
                options = options,
                enabled = group.bool("enabled") != false && group.bool("disabled") != true,
            )
        }

        private fun parsePlayback(playback: JSONObject?): PlaybackState {
            val array = playback?.optJSONArray("files")
            val files = (0 until (array?.length() ?: 0)).mapNotNull { position ->
                val file = array!!.optJSONObject(position) ?: return@mapNotNull null
                Clip(
                    index = file.optInt("index", position),
                    name = file.str("name") ?: return@mapNotNull null,
                    recordTime = file.str("recordTime"),
                    fps = file.str("fps"),
                    resolution = file.str("resolution"),
                    shutter = file.str("shutter"),
                    iso = file.str("iso") ?: file.str("ei"),
                    whiteBalance = file.str("whiteBalance"),
                    fileSize = file.str("fileSize"),
                    durationSeconds = file.num("durationSeconds"),
                    totalFrames = file.num("totalFrames")?.toLong(),
                )
            }
            return PlaybackState(
                selectedFile = playback?.str("selectedFile"),
                state = playback?.str("state"),
                currentFrames = playback?.optLong("currentFrames") ?: 0,
                totalFrames = playback?.optLong("totalFrames") ?: 0,
                speed = playback?.optInt("speed", 1) ?: 1,
                files = files,
            )
        }
    }
}

internal fun JSONObject.str(name: String): String? =
    if (isNull(name)) null else opt(name)?.toString()?.takeIf { it.isNotEmpty() }

internal fun JSONObject.num(name: String): Double? =
    (opt(name) as? Number)?.toDouble()?.takeIf { it.isFinite() }

internal fun JSONObject.bool(name: String): Boolean? = opt(name) as? Boolean
