package app.music.pluck.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import app.music.pluck.extract.PlayableAudio
import java.util.concurrent.ExecutorService

/**
 * Turns each queued song (see [mediaItemFor]) into what ExoPlayer loads (a downloaded song from
 * its file, through [localDataSourceFactory]; others through [dataSourceFactory], the song cache): a [ResolvingAudioSource]
 * that looks up the song's audio file with [resolve] when the player gets to it, then plays it
 * through its DASH manifest, so it's fetched in small ranges the way YouTube's servers require,
 * or as a plain file when there's no manifest. The real source keeps the song's title and
 * artwork, so the notification shows them. [onWait] is told of each wait before a refused piece is
 * asked for again.
 */
class AudioSourceFactory(
    dataSourceFactory: DataSource.Factory,
    localDataSourceFactory: DataSource.Factory,
    private val executor: ExecutorService,
    private val resolve: (videoId: String) -> PlayableAudio,
    onWait: (ms: Long) -> Unit = {},
) : MediaSource.Factory {
    // Waits and tries again when YouTube says "too many requests" (YouTubeRetryPolicy).
    private val retry = YouTubeRetryPolicy(onWait)
    private val progressive = ProgressiveMediaSource.Factory(dataSourceFactory).setLoadErrorHandlingPolicy(retry)
    private val dash = DashMediaSource.Factory(dataSourceFactory).setLoadErrorHandlingPolicy(retry)
    // Downloaded songs play from their file, past the song cache (they're kept already).
    private val local = ProgressiveMediaSource.Factory(localDataSourceFactory)

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory = apply {
        progressive.setDrmSessionManagerProvider(provider)
        dash.setDrmSessionManagerProvider(provider)
    }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory = apply {
        progressive.setLoadErrorHandlingPolicy(policy)
        dash.setLoadErrorHandlingPolicy(policy)
    }

    override fun getSupportedTypes(): IntArray = intArrayOf(C.CONTENT_TYPE_OTHER, C.CONTENT_TYPE_DASH)

    override fun createMediaSource(mediaItem: MediaItem): MediaSource =
        ResolvingAudioSource(mediaItem, executor, resolve, ::sourceFor)

    /** The source that plays [audio] for [item]: DASH when there's a manifest, a plain file otherwise. */
    private fun sourceFor(item: MediaItem, audio: PlayableAudio): MediaSource {
        val withUri = item.buildUpon().setUri(audio.url).build()
        if (audio.url.startsWith("file:")) return local.createMediaSource(withUri)
        val manifest = audio.dashManifest?.let { text ->
            runCatching { DashManifestParser().parse(Uri.parse(audio.url), text.byteInputStream()) }.getOrNull()
        }
        return if (manifest != null) dash.createMediaSource(manifest, withUri) else progressive.createMediaSource(withUri)
    }
}
