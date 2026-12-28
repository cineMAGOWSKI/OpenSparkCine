package org.opensparkcine.pixboom

/** Frame rates a take can be played back at, as exact fractions so long takes do not drift. */
public enum class ProjectRate(public val title: String, public val frames: Long, public val seconds: Long) {
    FILM_NTSC("23.976", 24_000, 1_001),
    FILM("24", 24, 1),
    PAL("25", 25, 1),
    NTSC("29.97", 30_000, 1_001),
    R30("30", 30, 1),
    PAL_50("50", 50, 1),
    NTSC_60("59.94", 60_000, 1_001),
    R60("60", 60, 1),
}

/**
 * The arithmetic of a take. The camera reports only that it is recording, so the frame count is
 * the time measured here multiplied by the capture frame rate.
 */
public object TakeClock {
    public fun frames(elapsedNanos: Long, captureFps: Double): Long =
        (elapsedNanos.coerceAtLeast(0) / 1e9 * captureFps).toLong()

    /** How long [frames] last when played back at [rate]. */
    public fun fileMillis(frames: Long, rate: ProjectRate): Long = frames * 1_000 * rate.seconds / rate.frames

    /** "00:03.250", or "1:00:03.250" from an hour on. */
    public fun text(millis: Long): String {
        val total = millis.coerceAtLeast(0)
        val hours = total / 3_600_000
        val minutes = total / 60_000 % 60
        val seconds = total / 1_000 % 60
        val rest = "${two(minutes)}:${two(seconds)}.${(total % 1_000).toString().padStart(3, '0')}"
        return if (hours > 0) "$hours:$rest" else rest
    }

    private fun two(value: Long) = value.toString().padStart(2, '0')
}

/** "4.6K 3:2 Open Gate (4608x3072)" -> "4.6K OG"; other modes keep their shape, "4.6K 16:9". */
public fun shortResolution(label: String): String =
    label.substringBefore(" (").replace(Regex("\\s*(\\d+(\\.\\d+)?:\\d+\\s+)?Open Gate"), " OG")
