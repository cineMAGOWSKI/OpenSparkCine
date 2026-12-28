package org.opensparkcine.desktop

// The STBY/REC chip with its timer, and the movable false color key drawn over the monitor.

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.opencapture.monitorui.MonitorFalseColorReference
import com.opencapture.monitorui.MonitorPalette
import com.opencapture.monitorui.MonitorScopePanelSize
import com.opencapture.monitorui.MonitorTypography
import org.opensparkcine.pixboom.TakeClock

/** Wide enough for "STBY 00:00.000 @23.976". */
private const val RECORD_STATUS_WIDTH = 196

/** What the timer counts; a tap moves to the next. */
enum class TimerMode { REAL, FRAMES, FILE }

/** One take as this device saw it: [ended] is null while the camera records. */
data class Take(
    val started: Long,
    val ended: Long? = null,
    val captureFps: Double? = null,
    /** We did not see the start or the end, so the numbers are only a lower or rough bound. */
    val partial: Boolean = false,
)

/**
 * The framework's STBY/REC chip with our timer in it, in the text size of the other status readouts.
 * The framework chip only counts whole minutes and seconds.
 */
@Composable
internal fun RecordStatus(model: CineViewModel, modifier: Modifier) {
    val take = model.take
    val assists = model.assists
    val recording = model.state?.isRecording
    val running = take != null && take.ended == null
    var now by remember { mutableLongStateOf(System.nanoTime()) }
    LaunchedEffect(running) {
        while (running) withFrameNanos { now = System.nanoTime() }
    }

    val elapsed = if (take == null) 0L else maxOf(0L, (take.ended ?: now) - take.started)
    val frames = take?.captureFps?.let { TakeClock.frames(elapsed, it) } ?: if (take == null) 0L else null
    val value = when (assists.timerMode) {
        TimerMode.REAL -> TakeClock.text(elapsed / 1_000_000)
        TimerMode.FRAMES -> "${frames ?: "--"} FR"
        TimerMode.FILE ->
            (frames?.let { TakeClock.text(TakeClock.fileMillis(it, assists.timerRate)) } ?: "--") + " @${assists.timerRate.title}"
    }
    // Fixed width and tabular digits: the chip must not resize while counting or between modes.
    val style = MonitorTypography.readout(13f, FontWeight.SemiBold).copy(fontFeatureSettings = "tnum")

    Row(
        modifier.width(RECORD_STATUS_WIDTH.dp).background(Color.Black.copy(alpha = .65f), RoundedCornerShape(50))
            .clickable {
                val next = TimerMode.entries[(model.assists.timerMode.ordinal + 1) % TimerMode.entries.size]
                model.updateAssists(model.assists.copy(timerMode = next))
            }
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        Text(
            when (recording) { true -> "REC"; false -> "STBY"; null -> "--" },
            color = if (recording == true) MonitorPalette.recording else MonitorPalette.text, style = style, maxLines = 1,
        )
        Text((if (take?.partial == true) "≈ " else "") + value, color = MonitorPalette.muted, style = style, maxLines = 1)
    }
}

/** The false color key; [width] and [height] are the picture it can be dragged around, in dp. */
@Composable
internal fun FalseColorKey(model: CineViewModel, width: Float, height: Float) {
    val assists = model.assists
    val density = LocalDensity.current.density
    val freeWidth = (width - MonitorScopePanelSize.falseColorReference.width.toFloat()).coerceAtLeast(1f)
    val freeHeight = (height - MonitorScopePanelSize.falseColorReference.height.toFloat()).coerceAtLeast(1f)
    var place by remember(assists.keyX, assists.keyY) { mutableStateOf(Offset(assists.keyX, assists.keyY)) }
    MonitorFalseColorReference(
        falseColorLegend,
        Modifier.offset((place.x * freeWidth).dp, (place.y * freeHeight).dp)
            .alpha(assists.keyOpacity / 100f)
            .pointerInput(assists.keyX, assists.keyY, freeWidth, freeHeight) {
                detectDragGestures(
                    onDragEnd = { model.updateAssists(model.assists.copy(keyX = place.x, keyY = place.y)) },
                ) { change, drag ->
                    change.consume()
                    place = Offset(
                        (place.x + drag.x / (freeWidth * density)).coerceIn(0f, 1f),
                        (place.y + drag.y / (freeHeight * density)).coerceIn(0f, 1f),
                    )
                }
            },
    )
}
