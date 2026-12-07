package app.music.pluck.player

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import app.music.pluck.MainActivity
import app.music.pluck.PluckApplication
import app.music.pluck.extract.SourceException
import app.music.pluck.extract.videoUrlOf
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Plays music, on screen or in the background. Running as a media session service is what lets
 * playback carry on with the screen off or the app in the background, with controls in the
 * notification, on the lock screen and on headphones and watches; Android shows the
 * notification by itself while something plays. The app's screens control it through a
 * MediaController (see rememberPlayer). It's a media library service, the kind Android Auto
 * browses, so Auto can be added later.
 *
 * It also looks after the queue:
 * - each song's audio is looked up just before it plays ([AudioSourceFactory]);
 * - if a song's address has expired (YouTube answers 403 after some hours), it's looked up again
 *   and the song carries on from where it stopped;
 * - a song YouTube won't play is skipped when there's another after it;
 * - as the last song in the queue starts, radio for it is added after it, so music keeps going,
 *   unless a repeat mode is on or radio is off in Settings;
 * - each song that starts is recorded in the library's history (Recently played), unless the
 *   history is off in Settings;
 * - songs play from the smallest audio file when Save data is on in Settings.
 *
 * Audio pauses when headphones are unplugged and for calls.
 */
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val lookups: ExecutorService = Executors.newFixedThreadPool(2)
    private var radioJob: Job? = null
    private var radioSeed: String? = null
    private var retriedId: String? = null

    override fun onCreate() {
        super.onCreate()
        val app = application as PluckApplication
        val resolve = { videoId: String ->
            try {
                runBlocking { app.source.audio(videoId, saveData = app.playerPrefs.saveData) }
            } catch (e: SourceException) {
                throw IOException(e.message, e)
            }
        }
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(AudioSourceFactory(OkHttpDataSource.Factory(app.httpClient), lookups, resolve))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(QueueKeeper(player, app))
        // Tapping the notification brings the app back where it was.
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, player, Callback())
            .setSessionActivity(open)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    /** Swiping the app away from recents stops playback, unless music is playing. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        lookups.shutdownNow()
        super.onDestroy()
    }

    /** Retries expired songs, skips unplayable ones, and keeps the queue going with radio. */
    private inner class QueueKeeper(private val player: ExoPlayer, private val app: PluckApplication) : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (mediaItem?.mediaId != retriedId) retriedId = null
            // Each song that starts (or starts again) counts as played, for Recently played.
            if (mediaItem != null && app.playerPrefs.keepHistory) {
                val track = mediaItem.toTrack()
                scope.launch { app.library.recordPlay(track) }
            }
            topUpWithRadio()
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) topUpWithRadio()
        }

        override fun onPlayerError(error: PlaybackException) {
            val item = player.currentMediaItem ?: return
            val index = player.currentMediaItemIndex
            when {
                // A new source for the same song looks its address up again.
                isExpired(error) && retriedId != item.mediaId -> {
                    retriedId = item.mediaId
                    val position = player.currentPosition
                    player.replaceMediaItem(index, item)
                    player.seekTo(index, position)
                    player.prepare()
                }
                error.sourceException() is SourceException.Unavailable && player.hasNextMediaItem() -> {
                    player.seekToNextMediaItem()
                    player.prepare()
                }
            }
        }

        /** Adds radio after the last song once it's playing, once per song. */
        private fun topUpWithRadio() {
            val count = player.mediaItemCount
            if (count == 0 || player.repeatMode != Player.REPEAT_MODE_OFF || !app.playerPrefs.radio) return
            if (player.currentMediaItemIndex != count - 1) return
            val seed = player.getMediaItemAt(count - 1).mediaId
            if (seed == radioSeed) return
            radioSeed = seed
            radioJob?.cancel()
            radioJob = scope.launch {
                val radio = try {
                    app.source.radio(seed)
                } catch (_: SourceException) {
                    // No radio this time; the next song that ends the queue tries again.
                    radioSeed = null
                    return@launch
                }
                val queued = (0 until player.mediaItemCount).mapTo(HashSet()) { player.getMediaItemAt(it).mediaId }
                player.addMediaItems(radioAdditions(queued, radio).map(::mediaItemFor))
            }
        }

        /** Whether [error] is YouTube refusing an address that has expired. */
        private fun isExpired(error: PlaybackException): Boolean =
            generateSequence<Throwable>(error) { it.cause }.any {
                it is HttpDataSource.InvalidResponseCodeException && (it.responseCode == 403 || it.responseCode == 410)
            }
    }

    /**
     * Accepts the app's MediaItems. Media3 strips the address from items a controller sends, for
     * safety, so it's put back from the video id; the audio itself is looked up later.
     */
    private class Callback : MediaLibrarySession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
            mediaItems.map { it.buildUpon().setUri(videoUrlOf(it.mediaId)).build() }.toMutableList(),
        )
    }
}
