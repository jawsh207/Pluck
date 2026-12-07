package app.music.pluck.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The sleep timer: pauses the music after a while, or when the current song ends. Lives with the
 * app, so it keeps counting with the screen off; the playback service hands it the [player] it
 * pauses. Choosing again replaces the timer; [cancel] stops it.
 */
class SleepTimer(private val scope: CoroutineScope) {
    /** The player to pause, set by the playback service while it runs. */
    var player: ExoPlayer? = null

    /** When the timer pauses the music (milliseconds since 1970), or null. */
    var endsAt: Long? by mutableStateOf(null)
        private set

    /** Whether the music pauses when the current song ends. */
    var atEndOfSong by mutableStateOf(false)
        private set

    private var job: Job? = null

    /** Pauses the music in [minutes]. */
    fun start(minutes: Int) {
        cancel()
        val end = System.currentTimeMillis() + minutes * 60_000L
        endsAt = end
        job = scope.launch(Dispatchers.Main) {
            delay(end - System.currentTimeMillis())
            player?.pause()
            endsAt = null
        }
    }

    /** Pauses the music when the song playing now ends. */
    fun startEndOfSong() {
        cancel()
        atEndOfSong = true
        player?.pauseAtEndOfMediaItems = true
    }

    /** Called by the playback service when a song ends: the end-of-song timer has done its job. */
    fun songEnded() {
        if (!atEndOfSong) return
        atEndOfSong = false
        player?.pauseAtEndOfMediaItems = false
    }

    /** Stops the timer. */
    fun cancel() {
        job?.cancel()
        job = null
        endsAt = null
        if (atEndOfSong) {
            atEndOfSong = false
            player?.pauseAtEndOfMediaItems = false
        }
    }
}
