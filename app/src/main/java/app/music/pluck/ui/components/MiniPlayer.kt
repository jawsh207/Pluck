package app.music.pluck.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.music.pluck.R
import app.music.pluck.player.LocalPlayerState

/**
 * Where the mini player's artwork is on screen (in the window's coordinates), so Now playing can
 * shrink into it when it's dragged down, as Siphon's video page shrinks into its mini player.
 * Null while no mini player is showing.
 */
@Stable
class MiniPlayerSpot {
    /** The artwork's bounds, or null. */
    var bounds: Rect? by mutableStateOf(null)
        private set

    private var owner: Any? = null

    /** The mini player [from] has its artwork at [at]. */
    fun report(from: Any, at: Rect) {
        owner = from
        bounds = at
    }

    /**
     * The mini player [from] is gone. Ignored if another has reported since: moving between
     * screens, the new screen's mini player arrives before the old one's leaves.
     */
    fun clear(from: Any) {
        if (owner !== from) return
        owner = null
        bounds = null
    }
}

/** The app's [MiniPlayerSpot], provided by the app's frame. */
val LocalMiniPlayerSpot = staticCompositionLocalOf<MiniPlayerSpot?> { null }

/** What dragging the mini player up does, step by step; the app frame moves the page (ScreenPull). */
interface MiniPlayerPull {
    /** A drag up began: Now playing opens in the mini player's place. */
    fun start()

    /** The finger moved [amount] pixels (negative upwards). */
    fun drag(amount: Float)

    /** The finger let go at [velocity] pixels a second, having to be [far] pixels up to open the page. */
    fun release(far: Float, velocity: Float)

    /** The drag was cut off with the mini player going away: the page opens. */
    fun interrupted()
}

/**
 * Dragging up from here pulls Now playing open. The finger's movements keep
 * coming here after the page opens over the mini player, since this is where it went down.
 */
@Composable
private fun Modifier.pullUp(pull: MiniPlayerPull): Modifier {
    val currentPull by rememberUpdatedState(pull)
    return pointerInput(Unit) {
        val far = 96.dp.toPx()
        val tracker = VelocityTracker()
        var pulling = false
        val letGo = { velocity: Float ->
            if (pulling) {
                pulling = false
                currentPull.release(far, velocity)
            }
        }
        try {
            detectVerticalDragGestures(
                onDragStart = { tracker.resetTracking() },
                onDragEnd = { letGo(tracker.calculateVelocity().y) },
                onDragCancel = { letGo(0f) },
                onVerticalDrag = { change, amount ->
                    change.consume()
                    tracker.addPointerInputChange(change)
                    // Downwards does nothing until the page has been pulled up some.
                    if (!pulling && amount < 0) {
                        pulling = true
                        currentPull.start()
                    }
                    if (pulling) currentPull.drag(amount)
                },
            )
        } finally {
            if (pulling) currentPull.interrupted()
        }
    }
}

/**
 * The bar at the bottom of every screen while something is queued: the song's artwork, title and
 * artist, play/pause, next and close, with a thin line showing how far in it is. Tapping it opens the
 * now-playing screen, and so does dragging it up, the screen following the finger ([pull]). Close ([onClose]) stops
 * playback and empties the queue. Shows nothing with an empty queue.
 */
@Composable
fun MiniPlayer(onOpen: () -> Unit, onClose: () -> Unit, pull: MiniPlayerPull, modifier: Modifier = Modifier) {
    val state = LocalPlayerState.current ?: return
    val item = state.current ?: return
    val meta = item.mediaMetadata
    Surface(
        color = MaterialTheme.colorScheme.surfaceBright,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier.pullUp(pull).fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onOpen)) {
            Row(Modifier.padding(start = 8.dp, top = 8.dp, bottom = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val spot = LocalMiniPlayerSpot.current
                val me = remember { Any() }
                DisposableEffect(spot) { onDispose { spot?.clear(me) } }
                Artwork(
                    meta.artworkUri?.toString(),
                    44.dp,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.onGloballyPositioned { spot?.report(me, it.boundsInRoot()) },
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        meta.title?.toString().orEmpty(),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (state.waiting) stringResource(R.string.waiting_for_connection) else meta.artist?.toString().orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = state::togglePlay) {
                    if (state.going) {
                        Icon(Icons.Rounded.Pause, stringResource(R.string.pause))
                    } else {
                        Icon(Icons.Rounded.PlayArrow, stringResource(R.string.play))
                    }
                }
                IconButton(onClick = { state.player.seekToNextMediaItem() }, enabled = state.queue.size > 1) {
                    Icon(Icons.Rounded.SkipNext, stringResource(R.string.next))
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.close))
                }
            }
            LinearProgressIndicator(
                // Read here, so only the line is redrawn as the song plays.
                progress = { if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 6.dp).height(3.dp),
            )
        }
    }
}
