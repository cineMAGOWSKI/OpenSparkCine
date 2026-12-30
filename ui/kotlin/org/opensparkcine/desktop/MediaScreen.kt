package org.opensparkcine.desktop

// Media library and player built from OpenCine `monitor-ui` page and playback components.

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalConfiguration
import com.opencapture.monitorui.MonitorAssistPalette
import com.opencapture.monitorui.MonitorCatalogGrid
import com.opencapture.monitorui.MonitorClipCard
import com.opencapture.monitorui.MonitorClipValue
import com.opencapture.monitorui.MonitorIcon
import com.opencapture.monitorui.MonitorMediaNavigation
import com.opencapture.monitorui.MonitorMediaNavigationCategory
import com.opencapture.monitorui.MonitorMetadataRow
import com.opencapture.monitorui.MonitorPageHeading
import com.opencapture.monitorui.MonitorPageScaffold
import com.opencapture.monitorui.MonitorPalette
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import com.opencapture.monitorui.MonitorPlaybackActionChip
import com.opencapture.monitorui.MonitorPlaybackActions
import com.opencapture.monitorui.MonitorPlaybackPresentation
import com.opencapture.monitorui.MonitorPlaybackScreen
import com.opencapture.monitorui.MonitorTypography
import com.opencapture.opencine.media.MonitorConformPreview
import com.opencapture.opencine.media.MonitorPlaybackItemToken
import com.opencapture.opencine.media.MonitorPlaybackScrubToken
import org.opensparkcine.pixboom.Clip
import org.opensparkcine.pixboom.PLAYBACK_FPS
import org.opensparkcine.pixboom.PixboomState
import org.opensparkcine.pixboom.WhiteBalanceLabel
import java.util.UUID

private const val ALL = "all"

@Composable
fun MediaScreen(model: CineViewModel, state: PixboomState) {
    val clip = state.playback.files.firstOrNull { it.name == model.openedClip }
    Box(Modifier.fillMaxSize().background(MonitorPalette.background)) {
        if (clip == null) {
            Library(model, state, onOpen = model::openClip)
        } else {
            Player(model, state, clip, onBack = {
                if (state.playback.isPlaying) model.togglePlay()
                model.openedClip = null
            }, onAdjacent = model::openClip)
        }
        LinkNotice(model)
        model.message?.let { Toast(it) }
    }
}

private fun Clip.detail(): String = listOfNotNull(
    resolution, fps?.let { "${it}p" }, iso?.let { "ISO $it" }, fileSize,
).joinToString(" · ")

private fun time(seconds: Float): String {
    val total = seconds.toInt().coerceAtLeast(0)
    return "%02d:%02d".format(total / 60, total % 60)
}

/** Length on playback; the camera's own duration is the time it took to shoot. */
private fun Clip.playbackSeconds(): Float? = totalFrames?.let { (it / PLAYBACK_FPS).toFloat() }

/** "M0001C136_261222_071807GD_SPARK.pxbc" -> "M0001C136". */
private fun Clip.title(): String = name.substringBefore('_').substringBefore('.')

@Composable
private fun Library(model: CineViewModel, state: PixboomState, onOpen: (Clip) -> Unit) {
    var category by remember { mutableStateOf(ALL) }
    val files = state.playback.files
    val reels = files.map { it.name.take(5) }.distinct().sorted()
    val categories = listOf(MonitorMediaNavigationCategory(ALL, "All Clips", files.size)) +
        reels.map { reel -> MonitorMediaNavigationCategory(reel, "Reel $reel", files.count { it.name.startsWith(reel) }) }
    val shown = files.filter { category == ALL || it.name.startsWith(category) }.sortedByDescending { it.recordTime }
    val width = LocalConfiguration.current.screenWidthDp

    // Looks again every so often: the camera may be busy now, and the list can grow.
    LaunchedEffect(model.assists.autoThumbnails) {
        while (model.assists.autoThumbnails) {
            model.autoMakeThumbnails()
            delay(1_500)
        }
    }

    MonitorPageScaffold(
        modifier = Modifier.padding(12.dp),
        heading = { MonitorPageHeading("Media", state.storageFreeGb?.let { "${it.toInt()} GB free" } ?: "Camera") },
        back = {
            Box(Modifier.size(44.dp)) {
                ChromeButton(MonitorIcon.CHEVRON_LEFT, "Back to live view") { model.setMode(playback = false) }
            }
        },
        navigation = { portrait ->
            MonitorMediaNavigation(categories, category, vertical = !portrait, onSelect = { category = it })
        },
    ) {
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No clips on camera", color = MonitorPalette.muted, style = MonitorTypography.text(14f))
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "${shown.size} clips", color = MonitorPalette.muted,
                        style = MonitorTypography.text(12f, FontWeight.Medium),
                    )
                    Spacer(Modifier.weight(1f))
                    ThumbnailControl(model, files)
                }
                MonitorCatalogGrid(shown, columns = (width / 280).coerceIn(2, 5), key = { it.name }) { clip ->
                    MonitorClipCard(
                        MonitorClipValue(
                            id = clip.name,
                            title = clip.title(),
                            detail = clip.detail(),
                            duration = clip.playbackSeconds()?.let(::time),
                            source = clip.recordTime,
                            favorite = clip.name in model.favorites,
                        ),
                        list = false,
                        selecting = false,
                        selected = false,
                        onOpen = { onOpen(clip) },
                        onSelect = {},
                        artworkAspect = 16.0 / 9.0,
                    ) {
                        // The camera serves no thumbnails: clips played here have one of ours.
                        val store = model.thumbnails
                        val thumbnail = remember(clip.name, store.revision) { store.load(clip.name) }
                        if (thumbnail != null) {
                            Image(thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        } else {
                            MonitorIcon(
                                MonitorIcon.FILM, null, Modifier.align(Alignment.Center).size(34.dp), MonitorPalette.muted,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The camera sends no thumbnails: this plays the clips that lack one, or stops doing so. */
@Composable
private fun ThumbnailControl(model: CineViewModel, files: List<Clip>) {
    val run = model.thumbnailRun
    if (run != null) {
        Text(
            "Thumbnails ${run.done + 1} of ${run.total}", color = MonitorPalette.muted,
            style = MonitorTypography.text(12f, FontWeight.Medium),
        )
        MonitorPlaybackActionChip(
            MonitorIcon.X, "Stop making thumbnails", onClick = { model.stopThumbnails() }, title = "Stop",
        )
        return
    }
    val store = model.thumbnails
    val missing = remember(files, store.revision) { files.count { !store.has(it.name) } }
    if (missing > 0) {
        MonitorPlaybackActionChip(
            MonitorIcon.FILM, "Make the missing thumbnails by playing each clip on the camera",
            onClick = model::makeThumbnails, title = "Make $missing thumbnails",
        )
    }
}

@Composable
private fun Player(
    model: CineViewModel,
    state: PixboomState,
    clip: Clip,
    onBack: () -> Unit,
    onAdjacent: (Clip) -> Unit,
) {
    val owner = remember { UUID.randomUUID() }
    val token = MonitorPlaybackItemToken(owner, clip.index.toLong())
    val playback = state.playback
    val loaded = playback.selectedFile == clip.name
    val total = if (loaded) playback.totalFrames else clip.totalFrames ?: 0
    val fps = PLAYBACK_FPS.toFloat()
    val duration = total / fps
    var scrub by remember(clip.name) { mutableStateOf<Float?>(null) }
    val position = scrub ?: if (loaded) playback.currentFrames / fps else 0f
    val files = state.playback.files.sortedByDescending { it.recordTime }
    val index = files.indexOfFirst { it.name == clip.name }

    // The camera acts on whatever it has selected, so never seek or play before this clip is loaded.
    fun seekTo(seconds: Double) {
        if (loaded) model.seek((seconds * fps).toLong().coerceIn(0, total))
    }

    val value = MonitorPlaybackPresentation(
        item = token,
        title = clip.title(),
        subtitle = clip.detail(),
        source = "Camera",
        metadata = listOfNotNull(
            MonitorMetadataRow("File", clip.name),
            clip.recordTime?.let { MonitorMetadataRow("Recorded", it) },
            clip.resolution?.let { MonitorMetadataRow("Resolution", it) },
            clip.fps?.let { MonitorMetadataRow("Frame rate", it) },
            clip.shutter?.let { MonitorMetadataRow("Shutter", it) },
            clip.iso?.let { MonitorMetadataRow("ISO", it) },
            clip.whiteBalance?.let { MonitorMetadataRow("White balance", WhiteBalanceLabel.parse(it)?.kelvinText ?: it) },
            clip.whiteBalance?.let(WhiteBalanceLabel::parse)?.let { MonitorMetadataRow("Tint", it.tintText) },
            clip.fileSize?.let { MonitorMetadataRow("Size", it) },
            clip.totalFrames?.let { MonitorMetadataRow("Frames", "$it") },
            clip.durationSeconds?.let { MonitorMetadataRow("Shot over", "%.2f s".format(java.util.Locale.ROOT, it)) },
        ),
        aspect = model.assists.presentedAspect(state.pictureAspect?.toFloat() ?: (16f / 9f)),
        ready = loaded && model.frame != null,
        error = null,
        progress = null,
        position = position,
        duration = duration,
        positionLabel = time(position),
        durationLabel = time(duration),
        playing = loaded && playback.isPlaying,
        // The camera repeats a clip by itself, so playback never ends.
        reachedEnd = false,
        scrubbing = scrub != null,
        muted = true,
        looping = true,
        previous = index > 0,
        next = index in 0 until files.lastIndex,
        favorite = clip.name in model.favorites,
        conform = MonitorConformPreview.Source(),
        conformTarget = null,
        loopAvailable = false,
        shareEnabled = false,
    )

    val actions = MonitorPlaybackActions(
        back = onBack,
        play = { _, play ->
            if (!loaded) model.openClip(clip) else if (play != playback.isPlaying) model.togglePlay()
        },
        restart = { seekTo(0.0) },
        seekBy = { _, seconds -> seekTo(position + seconds) },
        mute = { _, _ -> },
        loop = { _, _ -> },
        conform = { _, _ -> },
        adjacent = { _, delta -> files.getOrNull(index + delta)?.let(onAdjacent) },
        favorite = { model.favorites = if (clip.name in model.favorites) model.favorites - clip.name else model.favorites + clip.name },
        share = {},
        delete = null,
        beginScrub = { item -> scrub = position; MonitorPlaybackScrubToken(item) },
        updateScrub = { _, seconds -> scrub = seconds.toFloat() },
        updateFrameScrub = { _, seconds, _ -> scrub = seconds.toFloat() },
        commitScrub = { _ -> scrub?.let { seekTo(it.toDouble()) }; scrub = null },
        cancelScrub = { _, _ -> scrub = null },
    )

    MonitorPlaybackScreen(
        value,
        actions,
        picture = { geometry ->
            model.frame?.takeIf { loaded }?.let { image ->
                // Desqueeze applies to playback as well as to the live view.
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Image(
                        image, "Clip picture",
                        Modifier.aspectRatio(model.assists.presentedAspect(image.width.toFloat() / image.height))
                            .graphicsLayer {
                                scaleX = geometry.zoom.scale
                                scaleY = geometry.zoom.scale
                                translationX = geometry.zoom.offsetX
                                translationY = geometry.zoom.offsetY
                            },
                        contentScale = ContentScale.FillBounds,
                    )
                }
            }
        },
        feedAssists = {},
        canvasAssists = {},
        tools = {},
        assistInspector = {},
    )
}
