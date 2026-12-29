package app.music.pluck.data

import app.music.pluck.extract.ArtistSummary
import app.music.pluck.extract.CollectionSummary
import app.music.pluck.extract.MusicItem
import app.music.pluck.extract.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * What the user said they're not interested in: songs (by id), artists (by [artistKey], and by
 * name for albums, which only say who they're by) and albums and playlists (by address).
 */
data class HiddenSet(
    val songs: Set<String> = emptySet(),
    val artists: Set<String> = emptySet(),
    val artistNames: Set<String> = emptySet(),
    val collections: Set<String> = emptySet(),
) {
    /** Whether [item] shouldn't be suggested. */
    fun hides(item: MusicItem): Boolean = when (item) {
        is Track -> item.id in songs || item.artistUrl?.let(::hidesArtist) ?: (nameKey(item.artist) in artistNames)
        is CollectionSummary -> item.url in collections || item.artist?.let { nameKey(it) in artistNames } == true
        is ArtistSummary -> hidesArtist(item.url)
    }

    /** Whether the artist whose page is at [url] shouldn't be suggested. */
    fun hidesArtist(url: String): Boolean = artistKey(url) in artists
}

/** An artist's name as compared: capitals and stray spaces don't matter. */
private fun nameKey(name: String): String = name.trim().lowercase()

/** The [HiddenSet] of the database's rows. */
fun hiddenSetOf(rows: List<HiddenItem>): HiddenSet {
    val kinds = rows.groupBy { it.kind }
    fun keys(kind: String) = kinds[kind].orEmpty().mapTo(HashSet()) { it.key }
    return HiddenSet(
        songs = keys(HiddenItem.SONG),
        artists = keys(HiddenItem.ARTIST),
        artistNames = kinds[HiddenItem.ARTIST].orEmpty().map { nameKey(it.name) }.filterTo(HashSet()) { it.isNotEmpty() },
        collections = keys(HiddenItem.COLLECTION),
    )
}

/**
 * The suggestions the user doesn't want: songs, albums, playlists and whole artists, hidden from a
 * suggestion's long-press menu, as in Siphon. They're left out wherever Pluck suggests something
 * (Home's and Explore's rows, and radio), but still show where the user went looking: searches,
 * artists' pages, their own library.
 */
class NotInterested(private val dao: HiddenDao, scope: CoroutineScope) {
    /** Everything hidden, latest first, for Settings. */
    val all: Flow<List<HiddenItem>> = dao.observe()

    /** What to leave out, for the screens; empty for a moment at launch, until it's been read. */
    val hidden: StateFlow<HiddenSet> = all.map(::hiddenSetOf).stateIn(scope, SharingStarted.Eagerly, HiddenSet())

    /** What to leave out, read now, for making a list of suggestions. */
    suspend fun current(): HiddenSet = hiddenSetOf(dao.all())

    /** Hides [item] itself; for an artist, everything by them. */
    suspend fun hide(item: MusicItem): HiddenItem = when (item) {
        is Track -> save(item.id, HiddenItem.SONG, item.title)
        is CollectionSummary -> save(item.url, HiddenItem.COLLECTION, item.title)
        is ArtistSummary -> save(artistKey(item.url), HiddenItem.ARTIST, item.name)
    }

    /** Hides everything by [track]'s artist; null if their page isn't known. */
    suspend fun hideArtistOf(track: Track): HiddenItem? = track.artistUrl?.let { save(artistKey(it), HiddenItem.ARTIST, track.artist) }

    /** Lets something be suggested again. */
    suspend fun show(item: HiddenItem) = dao.delete(item.key)

    /** Lets everything be suggested again. */
    suspend fun showAll() = dao.clear()

    private suspend fun save(key: String, kind: String, name: String): HiddenItem =
        HiddenItem(key, kind, name, System.currentTimeMillis()).also { dao.upsert(it) }
}
