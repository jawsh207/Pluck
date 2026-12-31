package app.music.pluck.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import app.music.pluck.PluckApplication
import app.music.pluck.extract.Track
import kotlinx.coroutines.delay

/** One song in the queue as the screens show it: where it sits in the player's list, and what it is. */
data class QueueEntry(val index: Int, val item: MediaItem)

/**
 * What the player is doing, as Compose state the screens can draw from: the current song, whether
 * it's playing, how far in, shuffle and repeat, the queue in play order, and any error. It
 * follows the player's events, and the position while playing (see [rememberPlayerState]).
 * Changes go through the player itself, or the helpers below.
 */
@Stable
class PlayerState(val player: Player, private val waitingForConnection: State<Boolean>) : Player.Listener {
    /** The song playing or paused, or null with an empty queue. */
    var current: MediaItem? by mutableStateOf(null)
        private set

    /** Whether sound is coming out. */
    var isPlaying by mutableStateOf(false)
        private set

    /** Whether the player means to play (true while it's still loading the song). */
    var playWhenReady by mutableStateOf(false)
        private set

    /** Whether the player is waiting for audio to arrive. */
    var isBuffering by mutableStateOf(false)
        private set

    /** How far into the song, in milliseconds. */
    var positionMs by mutableLongStateOf(0L)
        private set

    /** The song's length in milliseconds, or 0 while it isn't known. */
    var durationMs by mutableLongStateOf(0L)
        private set

    /** Whether shuffle is on. */
    var shuffle by mutableStateOf(false)
        private set

    /** Player.REPEAT_MODE_OFF, _ONE or _ALL. */
    var repeatMode by mutableStateOf(Player.REPEAT_MODE_OFF)
        private set

    /** The queue in the order it will play (shuffled when shuffle is on). */
    var queue: List<QueueEntry> by mutableStateOf(emptyList())
        private set

    /** The current song's place in the player's list, or -1. */
    var currentIndex by mutableStateOf(-1)
        private set

    /** Why playback stopped, or null. */
    var error: PlaybackException? by mutableStateOf(null)
        private set

    /** Whether the song stopped for want of a connection, and carries on when there's one again. */
    val waiting: Boolean get() = waitingForConnection.value

    /** Whether it's playing, or will by itself, so the play button pauses. */
    val going: Boolean get() = waiting || (playWhenReady && error == null)

    init {
        refresh()
    }

    override fun onEvents(player: Player, events: Player.Events) = refresh()

    /** Reads everything again from the player. */
    fun refresh() {
        current = player.currentMediaItem
        isPlaying = player.isPlaying
        playWhenReady = player.playWhenReady
        isBuffering = player.playbackState == Player.STATE_BUFFERING
        refreshPosition()
        shuffle = player.shuffleModeEnabled
        repeatMode = player.repeatMode
        currentIndex = if (player.mediaItemCount == 0) -1 else player.currentMediaItemIndex
        error = player.playerError
        queue = playOrder()
    }

    /** Reads the position and length again; called often while playing. */
    fun refreshPosition() {
        positionMs = player.currentPosition.coerceAtLeast(0)
        durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: (current?.mediaMetadata?.durationMs ?: 0L)
    }

    /** Every song in the queue, in the order the player will play them. */
    private fun playOrder(): List<QueueEntry> {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return emptyList()
        val out = ArrayList<QueueEntry>(timeline.windowCount)
        var index = timeline.getFirstWindowIndex(shuffle)
        while (index != C.INDEX_UNSET && out.size < timeline.windowCount) {
            out += QueueEntry(index, player.getMediaItemAt(index))
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, shuffle)
        }
        return out
    }

    /** Plays or pauses; after an error, tries the song again, unless it's waiting to by itself. */
    fun togglePlay() {
        when {
            waiting -> player.pause()
            player.playerError != null -> {
                player.prepare()
                player.play()
            }
            player.playbackState == Player.STATE_ENDED -> {
                player.seekToDefaultPosition()
                player.play()
            }
            player.playWhenReady -> player.pause()
            else -> play()
        }
    }

    /** Plays, loading the song first if the queue was only put back (after a restart). */
    fun play() {
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    /** Stops playback and empties the queue, so the mini player goes away. */
    fun close() {
        player.stop()
        player.clearMediaItems()
    }

    /** Off → all → one → off, the order music apps use. */
    fun cycleRepeat() {
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    /**
     * Replaces the queue with [tracks] and plays from [start]; with [shuffled], in random order
     * from whichever song comes first in it, so every song gets its turn.
     */
    fun play(tracks: List<Track>, start: Int = 0, shuffled: Boolean = false) {
        if (tracks.isEmpty()) return
        player.shuffleModeEnabled = shuffled
        val items = tracks.map(::mediaItemFor)
        if (shuffled) player.setMediaItems(items, /* resetPosition = */ true) else player.setMediaItems(items, start.coerceIn(tracks.indices), 0)
        player.prepare()
        player.play()
    }

    /** Puts [track] right after the current song, or plays it if nothing is queued. */
    fun playNext(track: Track) {
        if (player.mediaItemCount == 0) return play(listOf(track))
        val at = player.currentMediaItemIndex
        // Shuffled, a song put anywhere but the end of the list plays next (QueueOrder); after the
        // list's last song would be its end, so it goes in front of that one instead.
        val last = player.shuffleModeEnabled && at == player.mediaItemCount - 1
        player.addMediaItem(if (last) at else at + 1, mediaItemFor(track))
    }

    /** Adds [track] at the end of the queue, or plays it if nothing is queued. */
    fun addToQueue(track: Track) {
        if (player.mediaItemCount == 0) return play(listOf(track))
        player.addMediaItem(mediaItemFor(track))
    }
}

/**
 * Follows [player] as a [PlayerState] while the calling screen is shown, with the position read
 * four times a second while playing. Null until the player is connected.
 */
@Composable
fun rememberPlayerState(player: Player?): PlayerState? {
    val app = LocalContext.current.applicationContext as PluckApplication
    val state = remember(player) { player?.let { PlayerState(it, app.waitingForConnection) } } ?: return null
    DisposableEffect(state) {
        state.player.addListener(state)
        state.refresh()
        onDispose { state.player.removeListener(state) }
    }
    LaunchedEffect(state, state.isPlaying) {
        while (state.isPlaying) {
            state.refreshPosition()
            delay(250)
        }
    }
    return state
}

/** The app's [PlayerState], shared by every screen (null until the player is connected). */
val LocalPlayerState = staticCompositionLocalOf<PlayerState?> { null }
