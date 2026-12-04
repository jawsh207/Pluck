package app.music.pluck.player

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.music.pluck.extract.Track
import app.music.pluck.extract.videoUrlOf

/*
 * How a song travels from the screens to the playback service: as a MediaItem keyed by its video
 * id, with its title, artist and artwork. No audio address goes with it; the service asks for
 * one just before the song plays (ResolvingAudioSource), because YouTube's addresses expire.
 */

private const val ARTIST_URL = "pluck.artistUrl"

/** A MediaItem for [track], for the queue, the notification and the lock screen. */
fun mediaItemFor(track: Track): MediaItem {
    val extras = Bundle().apply { track.artistUrl?.let { putString(ARTIST_URL, it) } }
    return MediaItem.Builder()
        .setMediaId(track.id)
        .setUri(videoUrlOf(track.id))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(track.artist)
                .setArtworkUri(track.artworkUrl?.let(Uri::parse))
                .setDurationMs(if (track.durationSeconds > 0) track.durationSeconds * 1000 else null)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setExtras(extras)
                .build(),
        )
        .build()
}

/** The artist's page address saved by [mediaItemFor], or null if the song didn't have one. */
val MediaItem.artistUrl: String? get() = mediaMetadata.extras?.getString(ARTIST_URL)

/** The song a MediaItem made by [mediaItemFor] stands for, as the app's [Track]. */
fun MediaItem.toTrack(): Track = Track(
    url = "https://music.youtube.com/watch?v=$mediaId",
    id = mediaId,
    title = mediaMetadata.title?.toString().orEmpty(),
    artist = mediaMetadata.artist?.toString().orEmpty(),
    artistUrl = artistUrl,
    artworkUrl = mediaMetadata.artworkUri?.toString(),
    durationSeconds = mediaMetadata.durationMs?.let { it / 1000 } ?: -1,
)

/**
 * The songs [radio] adds to a queue that already holds [queued] (by video id): those not already
 * in it, without repeats, at most [limit].
 */
fun radioAdditions(queued: Set<String>, radio: List<Track>, limit: Int = 25): List<Track> {
    val seen = HashSet(queued)
    return radio.filter { seen.add(it.id) }.take(limit)
}
