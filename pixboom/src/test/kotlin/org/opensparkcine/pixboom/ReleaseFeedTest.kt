package org.opensparkcine.pixboom

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReleaseFeedTest {
    private fun release(url: String, name: String = "OpenSparkCine-0.3.0.apk") =
        """{"tag_name":"v0.3.0","assets":[{"name":"$name","browser_download_url":"$url","size":12,"digest":"sha256:ab"}]}"""

    private val ours = "https://github.com/cineMAGOWSKI/OpenSparkCine/releases/download/v0.3.0/OpenSparkCine-0.3.0.apk"

    @Test
    fun picksTheFileForThisDevice() {
        assertEquals(ReleaseFile("0.3.0", "OpenSparkCine-0.3.0.apk", ours, 12, "ab"), releaseFile(release(ours), ".apk"))
        assertNull(releaseFile(release(ours), "windows-x64.zip"))
    }

    @Test
    fun refusesFilesFromElsewhereAndOddNames() {
        assertNull(releaseFile(release("https://example.com/OpenSparkCine-0.3.0.apk"), ".apk"))
        assertNull(releaseFile(release(ours, "../OpenSparkCine-0.3.0.apk"), ".apk"))
        assertNull(releaseFile("not json", ".apk"))
    }

    @Test
    fun comparesVersionsByNumber() {
        assertTrue(isNewer("0.2.10", "0.2.9"))
        assertTrue(isNewer("0.3", "0.2.6"))
        assertFalse(isNewer("0.2.6", "0.2.6"))
        assertFalse(isNewer("0.2.5", "0.2.6"))
    }
}
