package org.opensparkcine.pixboom

// What GitHub says about the newest release, for the apps' own update check.

import org.json.JSONObject

const val LATEST_RELEASE_URL: String = "https://api.github.com/repos/cineMAGOWSKI/OpenSparkCine/releases/latest"
private const val DOWNLOADS = "https://github.com/cineMAGOWSKI/OpenSparkCine/releases/download/"

/** The file of a release that fits this device. */
data class ReleaseFile(val version: String, val name: String, val url: String, val size: Long, val sha256: String?)

/**
 * Null when the release has no file ending in [suffix], or when the answer is not one we trust:
 * only files of this repository are ever downloaded.
 */
fun releaseFile(json: String, suffix: String): ReleaseFile? = runCatching {
    val release = JSONObject(json)
    val version = release.getString("tag_name").removePrefix("v")
    require(version.matches(Regex("\\d+(\\.\\d+)*")))
    val assets = release.getJSONArray("assets")
    (0 until assets.length()).map(assets::getJSONObject).firstNotNullOfOrNull { asset ->
        val name = asset.getString("name")
        val url = asset.getString("browser_download_url")
        val plain = name.matches(Regex("[A-Za-z0-9._-]+")) && name.startsWith("OpenSparkCine-")
        if (!plain || !name.endsWith(suffix) || !url.startsWith(DOWNLOADS)) return@firstNotNullOfOrNull null
        val digest = asset.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
        ReleaseFile(version, name, url, asset.getLong("size"), digest)
    }
}.getOrNull()

/** "0.2.10" is newer than "0.2.9". */
fun isNewer(version: String, than: String): Boolean {
    val a = version.split('.').map { it.toIntOrNull() ?: 0 }
    val b = than.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(a.size, b.size)) {
        val difference = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
        if (difference != 0) return difference > 0
    }
    return false
}
