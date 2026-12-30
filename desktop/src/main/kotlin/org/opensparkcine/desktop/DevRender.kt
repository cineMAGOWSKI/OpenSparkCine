package org.opensparkcine.desktop

// Developer tool: draws the screens against the live camera without opening a window.

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.opensparkcine.pixboom.PixboomClient
import java.io.File

internal fun renderToFile(path: String, media: Boolean, clicks: List<String>, height: Int = 830) = runBlocking(Dispatchers.Main) {
    val model = CineViewModel()
    model.start()
    val scene = ImageComposeScene(1366, height, Density(1f)) { CineScreen(model) }
    var time = 0L
    suspend fun run(ticks: Int) = repeat(ticks) {
        scene.render(time)
        time += 100_000_000
        delay(100)
    }
    fun shot(file: String) {
        File(file).writeBytes(scene.render(time).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        val playback = model.state?.playback
        println("$file link=${model.link} mode=${model.state?.mode} frame=${model.frame?.let { "${it.width}x${it.height}" }} " +
            "fps=${model.previewFps} playback=${playback?.state} ${playback?.currentFrames}/${playback?.totalFrames}")
    }
    run(60)
    // --click=x,y presses the screen there before the screenshot.
    for (click in clicks) {
        val (x, y) = click.substringAfter('=').split(',').map { it.toFloat() }
        scene.sendPointerEvent(PointerEventType.Move, Offset(x, y))
        scene.sendPointerEvent(PointerEventType.Press, Offset(x, y))
        run(1)
        scene.sendPointerEvent(PointerEventType.Release, Offset(x, y))
        run(10)
    }
    shot(path)
    // --media also walks the library and player on the camera, then returns it to live view.
    if (media && model.state?.isRecording == false) {
        model.setMode(playback = true)
        run(30)
        shot(path.replace(".png", "-library.png"))
        val clip = model.state?.playback?.files?.maxByOrNull { it.recordTime.orEmpty() }
        if (clip != null) {
            model.openClip(clip)
            run(30)
            if (model.state?.playback?.isPlaying == true) model.togglePlay()
            run(20)
            val before = model.frame
            model.step(forward = true)
            run(20)
            println("paused frame updated after step: ${model.frame != null && model.frame !== before}")
            shot(path.replace(".png", "-player.png"))
            // Drag the timeline to the middle, as the operator does.
            scene.sendPointerEvent(PointerEventType.Move, Offset(269f, 764f))
            scene.sendPointerEvent(PointerEventType.Press, Offset(269f, 764f))
            for (x in 300..683 step 48) {
                run(1)
                scene.sendPointerEvent(PointerEventType.Move, Offset(x.toFloat(), 764f))
            }
            scene.sendPointerEvent(PointerEventType.Release, Offset(683f, 764f))
            run(20)
            shot(path.replace(".png", "-scrubbed.png"))
            // Press Play on screen, as the operator does, through to the end of the clip.
            for (round in 1..2) {
                scene.sendPointerEvent(PointerEventType.Move, Offset(683f, 801f))
                scene.sendPointerEvent(PointerEventType.Press, Offset(683f, 801f))
                run(1)
                scene.sendPointerEvent(PointerEventType.Release, Offset(683f, 801f))
                run(8)
                shot(path.replace(".png", "-playing$round.png"))
                run(60)
                shot(path.replace(".png", "-ended$round.png"))
            }
        }
        // Open a slow-motion clip while the camera sits paused: the stream has been idle for a while.
        val slow = model.state?.playback?.files?.firstOrNull { it.fps == "200" }
        if (slow != null) {
            if (model.state?.playback?.isPlaying == true) model.togglePlay()
            run(90)
            model.openClip(slow)
            run(40)
            shot(path.replace(".png", "-reopened.png"))
        }
        model.setMode(playback = false)
        run(30)
        println("restored mode=${model.state?.mode}")
    }
    scene.close()
    model.close()
}

/**
 * Screenshots against the stand-in camera of tools/demo-camera.mjs. [folder] holds live.jpg and
 * clip1.jpg to clip3.jpg; the pictures are written to folder/shots.
 */
internal fun renderDemo(folder: String) = runBlocking(Dispatchers.Main) {
    val model = CineViewModel(PixboomClient(host = System.getenv("DEMO_HOST") ?: "127.0.0.5"))
    model.thumbnails = ClipThumbnails(File(folder, "thumbnails"))
    val empty = System.getenv("DEMO_NO_THUMBNAILS") != null
    if (!empty) listOf("A0001C012", "A0001C011", "A0001C010").forEachIndexed { index, clip ->
        model.thumbnails.write(clip, File(folder, "clip${index + 1}.jpg").readBytes())
    }
    model.start()
    val scene = ImageComposeScene(2732, 1660, Density(2f)) {
        CompositionLocalProvider(LocalWifiSettings provides {}, LocalJoinCamera provides {}) { CineScreen(model) }
    }
    var time = 0L
    suspend fun run(ticks: Int) = repeat(ticks) {
        scene.render(time)
        time += 100_000_000
        delay(100)
    }
    val out = File(folder, "shots").apply { mkdirs() }
    suspend fun shot(name: String, assists: AssistSettings = AssistSettings()) {
        model.updateAssists(assists)
        run(15)
        File(out, "$name.png").writeBytes(scene.render(time).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        println("$name link=${model.link} frame=${model.frame?.let { "${it.width}x${it.height}" }}")
    }
    suspend fun tap(x: Float, y: Float) {
        scene.sendPointerEvent(PointerEventType.Move, Offset(x * 2, y * 2))
        scene.sendPointerEvent(PointerEventType.Press, Offset(x * 2, y * 2))
        run(1)
        scene.sendPointerEvent(PointerEventType.Release, Offset(x * 2, y * 2))
        run(10)
    }
    run(40)
    shot("monitor")
    shot("false-color", AssistSettings(falseColor = true))
    shot("pseudo-log", AssistSettings(pseudoLog = true))
    shot("assists", AssistSettings(guidesOn = true, grid = true, peaking = true, histogram = true))
    // Extra taps to try, "x,y;x,y", each followed by a picture.
    System.getenv("DEMO_TAPS")?.split(";")?.forEachIndexed { index, point ->
        val (x, y) = point.split(",").map { it.toFloat() }
        tap(x, y)
        shot("tap$index")
    }
    model.settingsOpen = true
    shot("settings")
    model.settingsOpen = false
    model.setMode(playback = true)
    run(20)
    shot("media")
    if (empty) {
        model.makeThumbnails()
        run(28)
        shot("thumbnails-running")
        val started = System.nanoTime()
        while (model.thumbnailRun != null) run(1)
        println("thumbnails took ${(System.nanoTime() - started) / 1_000_000} ms, message=${model.message}")
        shot("thumbnails-done")
        println("thumbnails run=${model.thumbnailRun} playing=${model.state?.playback?.isPlaying}")
    }
    // Leave a real camera on its live view.
    model.setMode(playback = false)
    run(10)
    scene.close()
    model.close()
}
