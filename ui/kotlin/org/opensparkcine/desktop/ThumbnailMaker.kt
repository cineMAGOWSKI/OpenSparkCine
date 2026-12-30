package org.opensparkcine.desktop

// Fills the library with thumbnails: loads one clip after another and keeps the first picture of each.
// On a Spark (firmware 1.3.9) a picture comes 0.75 to 1.1 s after the load.

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.opensparkcine.pixboom.Clip
import org.opensparkcine.pixboom.PixboomClient
import org.opensparkcine.pixboom.PixboomException

/** How far a run is. */
data class ThumbnailRun(val done: Int, val total: Int)

/** Quiet this long, the preview has stopped: frames otherwise come every 40 ms or so. */
internal const val STREAM_SILENCE_NANOS = 250_000_000L

/** Without a silence, a frame this long after the load is taken to be the new clip's. */
private const val NO_SILENCE_NANOS = 2_500_000_000L

internal class ThumbnailMaker(private val client: PixboomClient, private val scope: CoroutineScope) {
    var run by mutableStateOf<ThumbnailRun?>(null)
        private set
    private var job: Job? = null
    val running: Boolean get() = job?.isActive == true

    private class Wanted(val clip: String, val loadedAt: Long) {
        val picture = CompletableDeferred<ByteArray>()
    }

    private var wanted: Wanted? = null

    /** Clips that gave no picture; a run that starts by itself leaves them alone. */
    val pictureless = mutableSetOf<String>()

    /** True once the last run gave up because the preview was not coming. */
    var gaveUp = false
        private set

    /**
     * Every preview frame, with the time it arrived and the time the stream last started again
     * after a silence. The camera sends nothing while it loads a clip, so the first frame after
     * that silence already shows the new one.
     */
    fun offer(jpeg: ByteArray, arrivedAt: Long, resumedAt: Long) {
        val want = wanted ?: return
        if (client.state.value?.playback?.selectedFile != want.clip) return
        val fresh = resumedAt > want.loadedAt && arrivedAt >= resumedAt
        if (fresh || arrivedAt - want.loadedAt > NO_SILENCE_NANOS) want.picture.complete(jpeg)
    }

    /** [done] always runs, also after [stop], with a text to show or the error that ended the run. */
    fun start(clips: List<Clip>, store: ClipThumbnails, done: (String?, Exception?) -> Unit) {
        run = ThumbnailRun(0, clips.size)
        gaveUp = false
        job = scope.launch {
            var message: String? = null
            var failure: Exception? = null
            try {
                var failed = 0
                var inARow = 0
                for ((index, clip) in clips.withIndex()) {
                    if (client.state.value?.isPlaybackMode != true) break
                    run = ThumbnailRun(index, clips.size)
                    val jpeg = pictureOf(clip)
                    if (jpeg == null) {
                        failed++
                        pictureless.add(clip.name)
                        // No picture from several clips on end: the preview is not coming.
                        if (++inARow == 3) {
                            gaveUp = true
                            break
                        }
                    } else {
                        inARow = 0
                        keep(store, clip.name, jpeg)
                    }
                }
                if (client.state.value?.playback?.isPlaying == true) client.pause()
                message = when {
                    inARow == 3 -> "No picture from the camera, stopped"
                    failed > 0 -> "No picture for $failed clips"
                    else -> null
                }
            } catch (error: PixboomException) {
                failure = error
            } catch (error: IOException) {
                failure = error
            } finally {
                wanted = null
                run = null
                done(message, failure)
            }
        }
    }

    private suspend fun pictureOf(clip: Clip): ByteArray? {
        val want = Wanted(clip.name, System.nanoTime())
        wanted = want
        client.loadClip(clip.index)
        // Loaded while another plays, a clip starts by itself; only a paused one needs "play".
        withTimeoutOrNull(1_500) { want.picture.await() }?.let { return it }
        val playback = client.state.value?.playback
        if (playback?.selectedFile == clip.name && !playback.isPlaying) client.play()
        return withTimeoutOrNull(3_000) { want.picture.await() }
    }

    private suspend fun keep(store: ClipThumbnails, clip: String, jpeg: ByteArray) {
        val aspect = client.state.value?.pictureAspect
        val written = withContext(Dispatchers.IO) {
            thumbnailJpeg(jpeg, aspect)?.let { store.write(clip, it) } == true
        }
        if (written) store.changed(clip)
    }

    /** Ends the run and returns once the camera is free again; false if none was going. */
    fun stop(then: suspend () -> Unit): Boolean {
        val running = job?.takeIf { it.isActive } ?: return false
        running.cancel()
        scope.launch {
            running.join()
            then()
        }
        return true
    }
}
