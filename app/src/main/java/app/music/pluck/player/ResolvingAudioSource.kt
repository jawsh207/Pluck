package app.music.pluck.player

import android.os.Handler
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.Util
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.source.CompositeMediaSource
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.Allocator
import app.music.pluck.extract.PlayableAudio
import app.music.pluck.extract.SourceException
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future

/**
 * One song in the player's queue, which only finds out which audio file to play when the player
 * gets to it. ExoPlayer prepares a song when it starts playing it, or a little before the
 * previous one ends, so the address is fetched then rather than when the song was queued:
 * YouTube's addresses stop working after some hours, and a long queue would otherwise wait on
 * every song up front.
 *
 * [resolve] runs on [executor] (it blocks while the extractor reads YouTube); [build] then makes
 * the real source from the address, back on the player's thread. If [resolve] fails, the error is
 * reported through the player like any loading error, as an [IOException] whose cause is the
 * [SourceException], so the screens can explain it.
 */
class ResolvingAudioSource(
    private val mediaItem: MediaItem,
    private val executor: ExecutorService,
    private val resolve: (videoId: String) -> PlayableAudio,
    private val build: (MediaItem, PlayableAudio) -> MediaSource,
) : CompositeMediaSource<Unit>() {
    private var handler: Handler? = null
    private var pending: Future<*>? = null
    private var child: MediaSource? = null
    private var error: IOException? = null

    @Volatile private var released = false

    override fun getMediaItem(): MediaItem = mediaItem

    override fun prepareSourceInternal(mediaTransferListener: TransferListener?) {
        super.prepareSourceInternal(mediaTransferListener)
        released = false
        handler = Util.createHandlerForCurrentLooper()
        lookUp()
    }

    /** Looks the song's audio up (on [executor]) and prepares the real source from it. */
    private fun lookUp() {
        val playerThread = handler ?: return
        error = null
        pending = executor.submit {
            val result = runCatching { resolve(mediaItem.mediaId) }
            playerThread.post {
                if (released) return@post
                result.fold(
                    onSuccess = { audio ->
                        val source = build(mediaItem, audio)
                        child = source
                        prepareChildSource(Unit, source)
                    },
                    onFailure = { e -> error = e as? IOException ?: IOException(e.message, e) },
                )
            }
        }
    }

    /**
     * Reports a failed lookup once. The player stays prepared after an error, so this source isn't
     * prepared again when play is pressed; the lookup is started again here instead, so trying
     * again really does try again (a passing hiccup doesn't leave the song stuck).
     */
    override fun maybeThrowSourceInfoRefreshError() {
        error?.let {
            lookUp()
            throw it
        }
        super.maybeThrowSourceInfoRefreshError()
    }

    override fun onChildSourceInfoRefreshed(childSourceId: Unit, mediaSource: MediaSource, newTimeline: Timeline) {
        refreshSourceInfo(newTimeline)
    }

    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod =
        checkNotNull(child) { "The song's audio wasn't found yet" }.createPeriod(id, allocator, startPositionUs)

    override fun releasePeriod(mediaPeriod: MediaPeriod) {
        child?.releasePeriod(mediaPeriod)
    }

    override fun releaseSourceInternal() {
        released = true
        pending?.cancel(true)
        pending = null
        handler?.removeCallbacksAndMessages(null)
        handler = null
        child = null
        error = null
        super.releaseSourceInternal()
    }
}

/** The [SourceException] behind a playback error, if it came from looking up a song's audio. */
fun Throwable.sourceException(): SourceException? =
    generateSequence(this) { it.cause }.firstNotNullOfOrNull { it as? SourceException }

/**
 * A song's audio couldn't be looked up, with the reason to show ([message], from the
 * [SourceException] behind it). Its own type because a playback error reaches the screens through
 * the media session, which keeps only the type and message of what caused it.
 */
class AudioLookupException(message: String, cause: Throwable? = null) : IOException(message, cause) {
    /** The form the media session rebuilds it in, from the message alone. */
    constructor(message: String) : this(message, null)
}

/**
 * What to tell the listener about a playback error: why the song's audio couldn't be looked up,
 * if that's what happened, or null for anything else.
 */
fun Throwable.lookupProblem(): String? =
    generateSequence(this) { it.cause }.firstNotNullOfOrNull { (it as? AudioLookupException)?.message ?: (it as? SourceException)?.message }

