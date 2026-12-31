package app.music.pluck.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** How long each play is kept, in milliseconds: a little over a year. */
private const val KEEP_PLAYS_MS = 400L * 24 * 60 * 60_000

/** [text] for a LIKE with `\` as its escape, so the signs that stand for anything there ("%", "_") only match themselves. */
fun likeText(text: String): String = text.replace(Regex("[\\\\%_]")) { "\\" + it.value }

/** Liked songs. */
@Dao
interface LikedDao {
    /** Liked songs, most recently liked first, updating as they change. */
    @Query("SELECT * FROM liked ORDER BY likedAt DESC")
    fun observe(): Flow<List<LikedSong>>

    /**
     * The songs liked before [before] and not played since, those left alone the longest first,
     * updating as they change.
     */
    @Query(
        """
        SELECT l.* FROM liked l LEFT JOIN history h ON h.videoId = l.videoId
        WHERE l.likedAt < :before AND (h.lastPlayedAt IS NULL OR h.lastPlayedAt < :before)
        ORDER BY COALESCE(h.lastPlayedAt, 0), l.likedAt LIMIT :limit
        """,
    )
    fun observeNeglected(before: Long, limit: Int): Flow<List<LikedSong>>

    /** The ids of every liked song, for hearts in lists. */
    @Query("SELECT videoId FROM liked")
    fun observeIds(): Flow<List<String>>

    /** Likes a song (or likes it again, moving it to the top). */
    @Upsert
    suspend fun upsert(song: LikedSong)

    /** Likes a song, unless it's liked already. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNew(song: LikedSong)

    /** One liked song, or null. */
    @Query("SELECT * FROM liked WHERE videoId = :videoId")
    suspend fun get(videoId: String): LikedSong?

    /** Unlikes a song. */
    @Query("DELETE FROM liked WHERE videoId = :videoId")
    suspend fun delete(videoId: String)
}

/** What's been played. */
@Dao
interface HistoryDao {
    /** Played songs, most recent first, updating as they change. */
    @Query("SELECT * FROM history ORDER BY lastPlayedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<PlayedSong>>

    /** The most played songs, most played first, updating as they change. */
    @Query("SELECT * FROM history ORDER BY playCount DESC, lastPlayedAt DESC LIMIT :limit")
    fun observeMostPlayed(limit: Int): Flow<List<PlayedSong>>

    /** The songs played more than once, most played first, updating as they change. */
    @Query("SELECT * FROM history WHERE playCount > 1 ORDER BY playCount DESC, lastPlayedAt DESC LIMIT :limit")
    fun observeFavourites(limit: Int): Flow<List<PlayedSong>>

    /** The songs played most since [since], most played first, updating as they change. */
    @Query(
        """
        SELECT h.* FROM plays p JOIN history h ON h.videoId = p.videoId
        WHERE p.playedAt >= :since GROUP BY h.videoId
        ORDER BY COUNT(*) DESC, h.lastPlayedAt DESC LIMIT :limit
        """,
    )
    fun observeMostPlayedSince(since: Long, limit: Int): Flow<List<PlayedSong>>

    /** Records one play. */
    @Insert
    suspend fun insertPlay(play: Play)

    /** Forgets the plays before [before]. */
    @Query("DELETE FROM plays WHERE playedAt < :before")
    suspend fun forgetPlaysBefore(before: Long)

    /** Forgets when one song was played. */
    @Query("DELETE FROM plays WHERE videoId = :videoId")
    suspend fun deletePlays(videoId: String)

    /** Forgets when everything was played. */
    @Query("DELETE FROM plays")
    suspend fun clearPlays()

    /** One song's entry, or null if it was never played. */
    @Query("SELECT * FROM history WHERE videoId = :videoId")
    suspend fun get(videoId: String): PlayedSong?

    /** Records a play, or updates one. */
    @Upsert
    suspend fun upsert(song: PlayedSong)

    /** Removes one song from the history. */
    @Query("DELETE FROM history WHERE videoId = :videoId")
    suspend fun delete(videoId: String)

    /** Clears the whole history. */
    @Query("DELETE FROM history")
    suspend fun clear()

    /** Records playing [song] at [at]: its first play, or one more. */
    @Transaction
    suspend fun recordPlay(song: SongFields, at: Long) {
        val count = get(song.videoId)?.playCount ?: 0
        upsert(
            PlayedSong(
                videoId = song.videoId,
                title = song.title,
                artist = song.artist,
                artistUrl = song.artistUrl,
                artworkUrl = song.artworkUrl,
                durationSeconds = song.durationSeconds,
                lastPlayedAt = at,
                playCount = count + 1,
            ),
        )
        insertPlay(Play(videoId = song.videoId, playedAt = at))
        forgetPlaysBefore(at - KEEP_PLAYS_MS)
    }

    /** Takes a song out of the history, with every play of it. */
    @Transaction
    suspend fun forget(videoId: String) {
        delete(videoId)
        deletePlays(videoId)
    }

    /** Forgets everything played. */
    @Transaction
    suspend fun forgetAll() {
        clear()
        clearPlays()
    }
}

/** What the user doesn't want suggested. */
@Dao
interface HiddenDao {
    /** Everything hidden, latest first, updating as it changes. */
    @Query("SELECT * FROM hidden ORDER BY hiddenAt DESC")
    fun observe(): Flow<List<HiddenItem>>

    /** Everything hidden, once. */
    @Query("SELECT * FROM hidden")
    suspend fun all(): List<HiddenItem>

    /** Hides something. */
    @Upsert
    suspend fun upsert(item: HiddenItem)

    /** Stops hiding one thing. */
    @Query("DELETE FROM hidden WHERE `key` = :key")
    suspend fun delete(key: String)

    /** Stops hiding everything. */
    @Query("DELETE FROM hidden")
    suspend fun clear()
}

/** The user's own playlists. */
@Dao
interface PlaylistDao {
    /** Every playlist with its size and cover, most recently changed first. */
    @Query(
        """
        SELECT p.id, p.name, p.updatedAt,
               (SELECT COUNT(*) FROM playlist_songs s WHERE s.playlistId = p.id) AS songCount,
               (SELECT s.artworkUrl FROM playlist_songs s WHERE s.playlistId = p.id ORDER BY s.position LIMIT 1) AS artworkUrl
        FROM playlists p ORDER BY p.updatedAt DESC
        """,
    )
    fun observeSummaries(): Flow<List<PlaylistSummaryRow>>

    /** One playlist, updating as it changes (null once deleted). */
    @Query("SELECT * FROM playlists WHERE id = :id")
    fun observe(id: Long): Flow<Playlist?>

    /** The playlists that hold [videoId], for ticks in the Add to playlist sheet. */
    @Query("SELECT DISTINCT playlistId FROM playlist_songs WHERE videoId = :videoId")
    fun observeContaining(videoId: String): Flow<List<Long>>

    /** One playlist's songs in order, updating as they change. */
    @Query("SELECT * FROM playlist_songs WHERE playlistId = :playlistId ORDER BY position")
    fun observeSongs(playlistId: Long): Flow<List<PlaylistSong>>

    /** The [limit] songs most recently added to any playlist, updating as they change. */
    @Query("SELECT * FROM playlist_songs ORDER BY addedAt DESC LIMIT :limit")
    fun observeNewest(limit: Int): Flow<List<PlaylistSong>>

    /** Makes a playlist and returns its id. */
    @Insert
    suspend fun insert(playlist: Playlist): Long

    /** Renames a playlist. */
    @Query("UPDATE playlists SET name = :name, updatedAt = :at WHERE id = :id")
    suspend fun rename(id: Long, name: String, at: Long)

    /** Deletes a playlist and its songs. */
    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun delete(id: Long)

    /** The position after the last song, where a new one goes. */
    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun nextPosition(playlistId: Long): Int

    /** Inserts a playlist row as given. */
    @Insert
    suspend fun insertSong(song: PlaylistSong): Long

    /** Inserts playlist rows as given. */
    @Insert
    suspend fun insertSongs(songs: List<PlaylistSong>)

    /** Marks a playlist as changed, so it moves to the top of the list. */
    @Query("UPDATE playlists SET updatedAt = :at WHERE id = :id")
    suspend fun touch(id: Long, at: Long)

    /** Adds a song to the end of a playlist. */
    @Transaction
    suspend fun append(song: PlaylistSong) {
        insertSong(song.copy(id = 0, position = nextPosition(song.playlistId)))
        touch(song.playlistId, song.addedAt)
    }

    /** A playlist's entry for [videoId], from any of them, or null. */
    @Query("SELECT * FROM playlist_songs WHERE videoId = :videoId LIMIT 1")
    suspend fun find(videoId: String): PlaylistSong?

    /** Whether a playlist has [videoId] in it. */
    @Query("SELECT EXISTS(SELECT 1 FROM playlist_songs WHERE playlistId = :playlistId AND videoId = :videoId)")
    suspend fun holds(playlistId: Long, videoId: String): Boolean

    /** Adds a song to the end of a playlist it isn't in yet. */
    @Transaction
    suspend fun appendOnce(song: PlaylistSong) {
        if (!holds(song.playlistId, song.videoId)) append(song)
    }

    /** Takes every copy of [videoId] out of a playlist. */
    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND videoId = :videoId")
    suspend fun removeFrom(playlistId: Long, videoId: String)

    /** Takes one entry out of a playlist. Positions keep their gaps; order is all they're for. */
    @Query("DELETE FROM playlist_songs WHERE id = :rowId")
    suspend fun removeRow(rowId: Long)

    /** Sets one entry's position, for reordering. */
    @Query("UPDATE playlist_songs SET position = :position WHERE id = :rowId")
    suspend fun setPosition(rowId: Long, position: Int)

    /** Saves a new order for a playlist: [rowIds] from first to last. */
    @Transaction
    suspend fun reorder(playlistId: Long, rowIds: List<Long>, at: Long) {
        rowIds.forEachIndexed { index, rowId -> setPosition(rowId, index) }
        touch(playlistId, at)
    }
}

/** Saved albums and playlists, and followed artists. */
@Dao
interface SavedDao {
    /** Saved albums and playlists, most recently saved first, updating as they change. */
    @Query("SELECT * FROM saved_collections ORDER BY savedAt DESC")
    fun observeCollections(): Flow<List<SavedCollection>>

    /** Whether the album or playlist at [url] is saved, updating as that changes. */
    @Query("SELECT EXISTS(SELECT 1 FROM saved_collections WHERE url = :url)")
    fun observeIsSaved(url: String): Flow<Boolean>

    /** Saves an album or playlist. */
    @Upsert
    suspend fun upsert(collection: SavedCollection)

    /** Takes an album or playlist out of the library. */
    @Query("DELETE FROM saved_collections WHERE url = :url")
    suspend fun deleteCollection(url: String)

    /** Followed artists, by name, updating as they change. */
    @Query("SELECT * FROM followed_artists ORDER BY name COLLATE NOCASE")
    fun observeArtists(): Flow<List<FollowedArtist>>

    /** Whether the artist at [url] is followed, updating as that changes. */
    @Query("SELECT EXISTS(SELECT 1 FROM followed_artists WHERE url = :url)")
    fun observeIsFollowed(url: String): Flow<Boolean>

    /** Follows an artist. */
    @Upsert
    suspend fun upsert(artist: FollowedArtist)

    /** Unfollows an artist. */
    @Query("DELETE FROM followed_artists WHERE url = :url")
    suspend fun deleteArtist(url: String)
}

/** Past searches. */
@Dao
interface SearchDao {
    /** Recent searches starting with [prefix] (all of them for ""), newest first; [prefix] is as [likeText] makes it. */
    @Query("SELECT * FROM searches WHERE `query` LIKE :prefix || '%' ESCAPE '\\' ORDER BY searchedAt DESC LIMIT :limit")
    fun observeMatching(prefix: String, limit: Int): Flow<List<PastSearch>>

    /** Records a search, or moves it back to the top. */
    @Upsert
    suspend fun upsert(search: PastSearch)

    /** Forgets one search. */
    @Query("DELETE FROM searches WHERE `query` = :query")
    suspend fun delete(query: String)

    /** Forgets every search. */
    @Query("DELETE FROM searches")
    suspend fun clear()
}
