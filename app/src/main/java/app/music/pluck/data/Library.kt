package app.music.pluck.data

import androidx.room.withTransaction
import app.music.pluck.extract.Collection
import app.music.pluck.extract.CollectionKind
import app.music.pluck.extract.Track
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * The user's library, kept on the phone: liked songs, what's been played, their own playlists,
 * saved albums and playlists, followed artists, and past searches. Screens and the playback
 * service use this rather than the database directly.
 */
class Library(private val db: PluckDatabase) {
    private val liked = db.liked()
    private val history = db.history()
    private val playlists = db.playlists()
    private val saved = db.saved()
    private val searches = db.searches()

    private fun now() = System.currentTimeMillis()

    // Liked songs

    /** Liked songs, most recently liked first. */
    fun likedSongs(): Flow<List<Track>> = liked.observe().map { rows -> rows.map { it.fields().toTrack() } }

    /** The ids of liked songs, for hearts. */
    fun likedIds(): Flow<Set<String>> = liked.observeIds().map { it.toSet() }

    /** Likes or unlikes [track]. */
    suspend fun setLiked(track: Track, like: Boolean) {
        if (like) {
            liked.upsert(LikedSong(track.id, track.title, track.artist, track.artistUrl, track.artworkUrl, track.durationSeconds, now()))
        } else {
            liked.delete(track.id)
        }
    }

    /** What the library knows of the song [videoId]: it was played, liked or put in a playlist. Null if none of them. */
    suspend fun known(videoId: String): Track? =
        history.get(videoId)?.fields()?.toTrack() ?: liked.get(videoId)?.fields()?.toTrack() ?: playlists.find(videoId)?.toTrack()

    // History

    /** The [limit] most recently played songs, newest first. */
    fun recentlyPlayed(limit: Int = 200): Flow<List<Track>> = history.observeRecent(limit).map { rows -> rows.map { it.fields().toTrack() } }

    /** The [limit] most played songs. */
    fun mostPlayed(limit: Int = 50): Flow<List<Track>> = history.observeMostPlayed(limit).map { rows -> rows.map { it.fields().toTrack() } }

    /** Records that [track] was played. */
    suspend fun recordPlay(track: Track) = history.recordPlay(track.fields(), now())

    /** Takes one song out of the history. */
    suspend fun forgetPlay(videoId: String) = history.forget(videoId)

    /** Clears the history. */
    suspend fun clearHistory() = history.forgetAll()

    /** The songs of an automatic playlist, updating as the library changes. */
    fun automatic(which: AutoPlaylist): Flow<List<Track>> {
        val lately = now() - LATELY_MS
        return when (which) {
            AutoPlaylist.Month -> history.observeMostPlayedSince(lately, AUTO_SONGS).map { rows -> rows.map { it.fields().toTrack() } }
            AutoPlaylist.AllTime -> history.observeFavourites(AUTO_SONGS).map { rows -> rows.map { it.fields().toTrack() } }
            AutoPlaylist.Neglected -> liked.observeNeglected(lately, AUTO_SONGS).map { rows -> rows.map { it.fields().toTrack() } }
        }
    }

    /** The automatic playlists with enough songs to be worth showing, and their songs. */
    fun automaticPlaylists(): Flow<Map<AutoPlaylist, List<Track>>> = combine(AutoPlaylist.entries.map { automatic(it) }) { lists ->
        AutoPlaylist.entries.zip(lists).filter { (_, songs) -> songs.size >= AUTO_FEWEST }.toMap()
    }

    // Playlists

    /** Every playlist with its size and cover, most recently changed first. */
    fun playlists(): Flow<List<PlaylistSummaryRow>> = playlists.observeSummaries()

    /** One playlist (null once deleted). */
    fun playlist(id: Long): Flow<Playlist?> = playlists.observe(id)

    /** One playlist's rows in order. */
    fun playlistSongs(id: Long): Flow<List<PlaylistSong>> = playlists.observeSongs(id)

    /** The playlists that hold a song. */
    fun playlistsContaining(videoId: String): Flow<List<Long>> = playlists.observeContaining(videoId)

    /** Makes a playlist called [name] and returns its id. */
    suspend fun createPlaylist(name: String): Long = now().let { playlists.insert(Playlist(name = name.trim(), createdAt = it, updatedAt = it)) }

    /** Renames a playlist. */
    suspend fun renamePlaylist(id: Long, name: String) = playlists.rename(id, name.trim(), now())

    /** Deletes a playlist (the songs themselves are YouTube Music's and stay). */
    suspend fun deletePlaylist(id: Long) = playlists.delete(id)

    /** Adds [track] to the end of a playlist, unless it's in it already (tapped twice, say). */
    suspend fun addToPlaylist(id: Long, track: Track) = playlists.appendOnce(
        PlaylistSong(
            playlistId = id,
            position = 0,
            videoId = track.id,
            title = track.title,
            artist = track.artist,
            artistUrl = track.artistUrl,
            artworkUrl = track.artworkUrl,
            durationSeconds = track.durationSeconds,
            addedAt = now(),
        ),
    )

    /** Adds [tracks] to the end of a playlist, in order, all at once. */
    suspend fun addAllToPlaylist(id: Long, tracks: List<Track>) = db.withTransaction {
        val at = now()
        val first = playlists.nextPosition(id)
        playlists.insertSongs(
            tracks.mapIndexed { i, track ->
                PlaylistSong(
                    playlistId = id,
                    position = first + i,
                    videoId = track.id,
                    title = track.title,
                    artist = track.artist,
                    artistUrl = track.artistUrl,
                    artworkUrl = track.artworkUrl,
                    durationSeconds = track.durationSeconds,
                    addedAt = at,
                )
            },
        )
        playlists.touch(id, at)
    }

    /** Takes every copy of a song out of a playlist. */
    suspend fun removeFromPlaylist(id: Long, videoId: String) {
        playlists.removeFrom(id, videoId)
        playlists.touch(id, now())
    }

    /** Takes one row out of a playlist. */
    suspend fun removeRow(id: Long, rowId: Long) {
        playlists.removeRow(rowId)
        playlists.touch(id, now())
    }

    /** Saves a new order: the rows' ids from first to last. */
    suspend fun reorder(id: Long, rowIds: List<Long>) = playlists.reorder(id, rowIds, now())

    // Saved albums and playlists, followed artists

    /** Saved albums and playlists, most recently saved first. */
    fun savedCollections(): Flow<List<SavedCollection>> = saved.observeCollections()

    /** Whether the album or playlist at [url] is saved. */
    fun isSaved(url: String): Flow<Boolean> = saved.observeIsSaved(url)

    /** Saves or unsaves an album or playlist. */
    suspend fun setSaved(collection: Collection, kind: CollectionKind, save: Boolean) {
        if (save) {
            saved.upsert(SavedCollection(collection.url, collection.title, collection.artist, collection.artworkUrl, kind, now()))
        } else {
            saved.deleteCollection(collection.url)
        }
    }

    /** Followed artists, by name. */
    fun followedArtists(): Flow<List<FollowedArtist>> = saved.observeArtists()

    /** Whether the artist at [url] is followed. */
    fun isFollowed(url: String): Flow<Boolean> = saved.observeIsFollowed(url)

    /** Follows or unfollows an artist. */
    suspend fun setFollowed(url: String, name: String, pictureUrl: String?, follow: Boolean) {
        if (follow) saved.upsert(FollowedArtist(url, name, pictureUrl, now())) else saved.deleteArtist(url)
    }

    // Taste

    /** What the library says about the user's taste, updating as it changes. */
    fun taste(): Flow<Taste> = combine(
        combine(likedSongs(), mostPlayed(), recentlyPlayed(50), playlists.observeNewest(100)) { liked, most, recent, added ->
            listOf(liked, most, recent, added.map { it.toTrack() })
        },
        savedCollections(),
        followedArtists(),
    ) { (liked, most, recent, added), collections, artists -> tasteOf(liked, most, recent, added, collections, artists) }

    /** The user's playlists with something in them and their songs, most recently changed first, at most [limit]. */
    suspend fun ownPlaylists(limit: Int): List<OwnPlaylist> = playlists().first().filter { it.songCount > 0 }.take(limit)
        .map { summary -> OwnPlaylist(summary.name, playlistSongs(summary.id).first().map { it.toTrack() }) }

    // Library files

    /** Everything worth keeping in a library file (Settings → Export library). */
    suspend fun snapshot(): LibrarySnapshot = LibrarySnapshot(
        liked = likedSongs().first(),
        playlists = playlists().first().map { summary -> SavedPlaylist(summary.name, playlistSongs(summary.id).first().map { it.toTrack() }) },
        collections = savedCollections().first(),
        artists = followedArtists().first(),
    )

    /**
     * Adds a library file's contents to the library: its liked songs, saved albums and followed
     * artists join the ones here, and each of its playlists becomes a new playlist, unless there's
     * already one with the same name and songs. Nothing here is removed, and songs already liked
     * keep their dates. All of it is added or, if something goes wrong, none. Returns how many
     * playlists were added.
     */
    suspend fun restore(snapshot: LibrarySnapshot): Int {
        val here = playlists().first().mapTo(HashSet()) { row -> row.name to playlistSongs(row.id).first().map { it.videoId } }
        val added = snapshot.playlists.filter { playlist -> here.add(playlist.name.trim() to playlist.tracks.map { it.id }) }
        db.withTransaction {
            // Each a moment older than the one before, so they keep the file's order.
            val at = now()
            snapshot.liked.forEachIndexed { i, track ->
                liked.insertNew(LikedSong(track.id, track.title, track.artist, track.artistUrl, track.artworkUrl, track.durationSeconds, at - i))
            }
            snapshot.collections.forEach { saved.upsert(it) }
            snapshot.artists.forEach { saved.upsert(it) }
            added.forEach { addAllToPlaylist(createPlaylist(it.name), it.tracks) }
        }
        return added.size
    }

    // Searches

    /** Past searches starting with [prefix], newest first. */
    fun pastSearches(prefix: String, limit: Int = 8): Flow<List<String>> =
        searches.observeMatching(likeText(prefix.trim()), limit).map { rows -> rows.map { it.query } }

    /** Remembers a search. */
    suspend fun rememberSearch(query: String) {
        val text = query.trim()
        if (text.isNotEmpty()) searches.upsert(PastSearch(text, now()))
    }

    /** Forgets a past search. */
    suspend fun forgetSearch(query: String) = searches.delete(query)

    /** Forgets every past search. */
    suspend fun clearSearches() = searches.clear()
}

/** A stored liked song's shared fields. */
private fun LikedSong.fields() = SongFields(videoId, title, artist, artistUrl, artworkUrl, durationSeconds)

/** A stored played song's shared fields. */
private fun PlayedSong.fields() = SongFields(videoId, title, artist, artistUrl, artworkUrl, durationSeconds)

/** A playlist row as the app's [Track]. */
fun PlaylistSong.toTrack() = SongFields(videoId, title, artist, artistUrl, artworkUrl, durationSeconds).toTrack()

/** [rows] with the one at [from] moved to [to], for reordering a playlist. */
fun <T> moved(rows: List<T>, from: Int, to: Int): List<T> {
    if (from !in rows.indices || to !in rows.indices || from == to) return rows
    val list = rows.toMutableList()
    list.add(to, list.removeAt(from))
    return list
}
