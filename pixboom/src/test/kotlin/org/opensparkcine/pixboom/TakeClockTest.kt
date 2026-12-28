package org.opensparkcine.pixboom

import kotlin.test.Test
import kotlin.test.assertEquals

class TakeClockTest {
    @Test
    fun openGateIsShortened() {
        assertEquals("4.6K OG", shortResolution("4.6K 3:2 Open Gate (4608x3072)"))
        assertEquals("2K 16:9 S16", shortResolution("2K 16:9 S16 (2048x1152)"))
    }

    @Test
    fun highSpeedTakeBecomesALongFile() {
        val frames = TakeClock.frames(2_000_000_000, 500.0)
        assertEquals(1_000, frames)
        assertEquals("00:41.666", TakeClock.text(TakeClock.fileMillis(frames, ProjectRate.FILM)))
        assertEquals("00:40.000", TakeClock.text(TakeClock.fileMillis(frames, ProjectRate.PAL)))
        assertEquals("00:33.366", TakeClock.text(TakeClock.fileMillis(frames, ProjectRate.NTSC)))
        assertEquals("1:00:00.005", TakeClock.text(3_600_005))
    }
}
