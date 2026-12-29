package app.music.pluck.data

import app.music.pluck.extract.Track
import app.music.pluck.extract.browseIdOf

/** An artist the user listens to: their page's address, and their name as far as it's known. */
data class TasteArtist(val url: String, val name: String)

/**
 * What the user's library says about their taste, for Home's rows ([ForYou]): their [artists],
 * favourite first, their [songs] (liked ones first), and the albums and playlists they saved.
 */
data class Taste(val artists: List<TasteArtist>, val songs: List<Track>, val saved: List<SavedCollection>) {
    /** Nothing has been played, liked, added to a playlist, saved or followed yet. */
    val isEmpty: Boolean get() = artists.isEmpty() && songs.isEmpty() && saved.isEmpty()
}

/** What identifies the artist whose page is at [url], however the address is written. */
fun artistKey(url: String): String = browseIdOf(url) ?: url

/**
 * Works out the user's [Taste]. Following an artist says the most about them, then liking their
 * songs, then playing them a lot; a song played lately or added to a playlist counts a little.
 */
fun tasteOf(
    liked: List<Track>,
    mostPlayed: List<Track>,
    recent: List<Track>,
    inPlaylists: List<Track>,
    saved: List<SavedCollection>,
    followed: List<FollowedArtist>,
): Taste {
    val artists = LinkedHashMap<String, TasteArtist>()
    val scores = HashMap<String, Int>()
    fun count(url: String?, name: String, points: Int) {
        val key = artistKey(url ?: return)
        artists.getOrPut(key) { TasteArtist(url, name) }
        scores[key] = (scores[key] ?: 0) + points
    }
    followed.forEach { count(it.url, it.name, 6) }
    liked.forEach { count(it.artistUrl, it.artist, 3) }
    mostPlayed.forEach { count(it.artistUrl, it.artist, 2) }
    (recent + inPlaylists).forEach { count(it.artistUrl, it.artist, 1) }
    return Taste(
        artists = artists.entries.sortedByDescending { scores.getValue(it.key) }.map { it.value },
        songs = (liked + mostPlayed + recent + inPlaylists).distinctBy { it.id },
        saved = saved,
    )
}
