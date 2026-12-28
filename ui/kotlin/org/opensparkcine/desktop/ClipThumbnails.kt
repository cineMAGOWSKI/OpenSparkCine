package org.opensparkcine.desktop

// The camera serves no thumbnails, so we keep a small frame of every clip that has been played.

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import java.io.File

/** Small JPEGs on disk, one per clip name. Without a [directory] nothing is kept. */
class ClipThumbnails(private val directory: File? = null) {
    private val cache = mutableMapOf<String, ImageBitmap>()

    /** Grows with every new picture, so the library draws again. */
    var revision by mutableIntStateOf(0)
        private set

    private fun file(clip: String): File? = directory?.let { File(it, clip.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".jpg") }

    fun has(clip: String): Boolean = file(clip)?.isFile == true

    fun load(clip: String): ImageBitmap? = cache[clip] ?: file(clip)?.takeIf { it.isFile }?.let { stored ->
        runCatching { renderFrame(stored.readBytes(), null, AssistSettings())?.image }.getOrNull()?.also { cache[clip] = it }
    }

    /** Call off the main thread; [changed] then announces it. A full disk only means no picture. */
    fun write(clip: String, jpeg: ByteArray): Boolean = runCatching {
        val target = file(clip) ?: return false
        target.parentFile.mkdirs()
        target.writeBytes(jpeg)
    }.isSuccess

    fun changed(clip: String) {
        cache.remove(clip)
        revision++
    }
}
