package app.music.pluck.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.music.pluck.extract.CollectionKind
import app.music.pluck.extract.Track

/*
 * The library's tables (see PluckDatabase). Times are milliseconds since 1970 (UTC). Songs are
 * keyed by their 11-character video id. Each row copies the title, artist and artwork it needs,
 * so the library shows (and its songs queue) without going online.
 */

/** The parts of a song every table keeps, the same as the app's [Track]. */
data class SongFields(
    val videoId: String,
    val title: String,
    val artist: String,
    val artistUrl: String?,
    val artworkUrl: String?,
    val durationSeconds: Long,
) {
    /** The song as the app's [Track], to show and play. */
    fun toTrack() = Track(
        url = "https://music.youtube.com/watch?v=$videoId",
        id = videoId,
        title = title,
        artist = artist,
        artistUrl = artistUrl,
        artworkUrl = artworkUrl,
        durationSeconds = durationSeconds,
    )
}

/** [Track]'s fields as stored. */
fun Track.fields() = SongFields(id, title, artist, artistUrl, artworkUrl, durationSeconds)

/** A song the user liked (the heart). */
@Entity(tableName = "liked", indices = [Index("likedAt")])
data class LikedSong(
    @PrimaryKey val videoId: String,
    val title: String,
    val artist: String,
    val artistUrl: String?,
    val artworkUrl: String?,
    val durationSeconds: Long,
    val likedAt: Long,
)

/**
 * A song the user has played, one row per song however often: [playCount] times, most recently at
 * [lastPlayedAt].
 */
@Entity(tableName = "history", indices = [Index("lastPlayedAt")])
data class PlayedSong(
    @PrimaryKey val videoId: String,
    val title: String,
    val artist: String,
    val artistUrl: String?,
    val artworkUrl: String?,
    val durationSeconds: Long,
    val lastPlayedAt: Long,
    val playCount: Int,
)

/**
 * One time a song was played, for lists of what's been played lately ([AutoPlaylist]); the song
 * itself is in [PlayedSong], which only knows the total. Kept for about a year.
 */
@Entity(tableName = "plays", indices = [Index("playedAt")])
data class Play(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val videoId: String,
    val playedAt: Long,
)

/**
 * Something the user doesn't want suggested ([NotInterested]): a song by its id, an artist by
 * [artistKey], or an album or playlist by its address. [name] is what it's called, to list it in
 * Settings.
 */
@Entity(tableName = "hidden")
data class HiddenItem(
    @PrimaryKey val key: String,
    val kind: String,
    val name: String,
    val hiddenAt: Long,
) {
    /** The kinds of thing hidden. */
    companion object {
        const val SONG = "song"
        const val ARTIST = "artist"
        const val COLLECTION = "collection"
    }
}

/** A playlist the user made in the app (not a YouTube playlist). */
@Entity(tableName = "playlists")
data class Playlist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * A song in one of the user's playlists, at [position] (0 first). The same song can be in a
 * playlist more than once, so rows have their own [id]. Removed with the playlist.
 */
@Entity(tableName = "playlist_songs", foreignKeys = [ForeignKey(Playlist::class, ["id"], ["playlistId"], onDelete = ForeignKey.CASCADE)], indices = [Index(value = ["playlistId", "position"]), Index("videoId")])
data class PlaylistSong(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val position: Int,
    val videoId: String,
    val title: String,
    val artist: String,
    val artistUrl: String?,
    val artworkUrl: String?,
    val durationSeconds: Long,
    val addedAt: Long,
)

/** An album or YouTube playlist the user saved to their library, by its address. */
@Entity(tableName = "saved_collections", indices = [Index("savedAt")])
data class SavedCollection(
    @PrimaryKey val url: String,
    val title: String,
    val artist: String?,
    val artworkUrl: String?,
    val kind: CollectionKind,
    val savedAt: Long,
)

/** An artist the user follows, by their page's address. */
@Entity(tableName = "followed_artists", indices = [Index("followedAt")])
data class FollowedArtist(
    @PrimaryKey val url: String,
    val name: String,
    val pictureUrl: String?,
    val followedAt: Long,
)

/** Something the user searched for, offered again under the search field. */
@Entity(tableName = "searches", indices = [Index("searchedAt")])
data class PastSearch(
    @PrimaryKey val query: String,
    val searchedAt: Long,
)

/** A playlist with how many songs it holds and the first one's artwork, for the Library list. */
data class PlaylistSummaryRow(
    val id: Long,
    val name: String,
    val updatedAt: Long,
    val songCount: Int,
    val artworkUrl: String?,
)
