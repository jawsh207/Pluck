package app.music.pluck.extract

/*
 * The app's own picture of YouTube Music: plain Kotlin types the screens and the player use.
 * NewPipe Extractor's types stay inside this package (CI checks nothing outside it imports
 * them), so when an extractor release changes its API, only this package needs fixing.
 */

/** Something that can appear in a list of results: a song, an album or playlist, or an artist. */
sealed interface MusicItem {
    /** The item's YouTube address, which also identifies it. */
    val url: String
}

/**
 * A song (or a music video, which plays the same way). [id] is YouTube's 11-character video id,
 * which the queue and the player key it by. [durationSeconds] is -1 when YouTube didn't say.
 * [isVideo] marks a music video or someone's upload rather than the song's own audio track, as
 * YouTube Music labels them; Settings can hide those.
 */
data class Track(
    override val url: String,
    val id: String,
    val title: String,
    val artist: String,
    val artistUrl: String?,
    val artworkUrl: String?,
    val durationSeconds: Long,
    val isVideo: Boolean = false,
) : MusicItem

/** Whether a collection is an album (or single or EP) or a playlist someone made. */
enum class CollectionKind { Album, Playlist }

/** An album or playlist as it appears in a list. [trackCount] is -1 when YouTube didn't say. */
data class CollectionSummary(
    override val url: String,
    val title: String,
    val artist: String?,
    val artworkUrl: String?,
    val kind: CollectionKind,
    val trackCount: Long,
) : MusicItem

/** An artist as they appear in a list. [subscriberCount] is -1 when YouTube didn't say. */
data class ArtistSummary(
    override val url: String,
    val name: String,
    val pictureUrl: String?,
    val subscriberCount: Long,
) : MusicItem

/**
 * Where to carry on a list from. Opaque to the screens: they only hand it back to the
 * [MusicSource] call that gave it out, to load the next part.
 */
class NextPage internal constructor(internal val value: Any)

/** One part of a long list, and where the next part starts (null at the end). */
data class Results<T>(val items: List<T>, val next: NextPage?)

/** What sort of search to run, matching YouTube Music's own search filters. */
enum class SearchFilter { Songs, Videos, Albums, Artists, Playlists }

/** An album or playlist's page: its header and the first part of its tracks. */
data class Collection(
    val url: String,
    val title: String,
    val artist: String?,
    val artworkUrl: String?,
    val trackCount: Long,
    val tracks: Results<Track>,
)

/**
 * An artist's page on YouTube Music: their picture, their top songs, and their albums and
 * singles. [allSongsUrl] is the playlist of all their songs (the top songs' "Show all"), when
 * YouTube Music has one. [subscribers] is YouTube's own short count ("1.2M"), already in the phone's language;
 * [audience] YouTube's whole "monthly audience" line, when it gives one. [similar]
 * are the artists their page suggests, and [playlists] the ones it lists (ones they're in, or
 * made). Any list may be empty.
 */
data class Artist(
    val url: String,
    val name: String,
    val pictureUrl: String?,
    val bannerUrl: String?,
    val subscribers: String?,
    val audience: String?,
    val songs: List<Track>,
    val albums: List<CollectionSummary>,
    val allSongsUrl: String? = null,
    val similar: List<ArtistSummary> = emptyList(),
    val playlists: List<CollectionSummary> = emptyList(),
)

/**
 * A titled row of music from YouTube Music's Home or Explore page ("Quick picks", "New albums &
 * singles", "Trending"…): songs, albums, playlists and artists, in YouTube Music's order.
 */
data class Shelf(val title: String, val items: List<MusicItem>)

/** What an audio track is: the song's own sound, a dub in another language, or a described version. */
enum class AudioKind { Original, Dubbed, Descriptive, Other }

/**
 * One of a song's audio files. [audioKind] tells its own sound from dubs (null when YouTube gives
 * one track only). [dashManifest] describes the file as a DASH stream, which is how the player
 * fetches it: in small pieces, as YouTube's servers require.
 */
data class AudioOption(
    val url: String,
    val mimeType: String?,
    val bitrate: Int,
    val codec: String?,
    val audioKind: AudioKind? = null,
    val dashManifest: String? = null,
)

/**
 * Everything the player needs to start a song: which file to load, and how. [loudnessDb] is how
 * much louder than YouTube's reference level the song is (negative when quieter), for evening out
 * the volume between songs; null when YouTube didn't say.
 */
data class PlayableAudio(val url: String, val mimeType: String?, val dashManifest: String?, val loudnessDb: Float? = null)
