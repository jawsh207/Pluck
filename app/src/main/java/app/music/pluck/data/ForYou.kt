package app.music.pluck.data

import app.music.pluck.extract.CollectionSummary
import app.music.pluck.extract.MusicSource
import app.music.pluck.extract.SearchFilter
import app.music.pluck.extract.Shelf
import app.music.pluck.extract.SourceException
import app.music.pluck.extract.Track
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** How many of the user's artists have their pages read. */
private const val ARTISTS = 4

/** How many of the user's songs have their radio asked for. */
private const val SEEDS = 3

/** How many of the user's playlists get a row of songs like theirs. */
private const val PLAYLISTS = 2

/** How many genres get a row of playlists. */
private const val GENRES = 2

/** How many entries a row has at most. */
private const val ROW = 20

/** One of the user's own playlists: its name and songs. */
data class OwnPlaylist(val name: String, val songs: List<Track>)

/** What Home's rows are called, in the phone's language. */
class ForYouTitles(
    val songs: String,
    val artists: String,
    val playlists: String,
    /** The row of an artist's albums, from their name. */
    val moreFrom: (String) -> String,
    /** The row of songs like one of the user's playlists, from its name. */
    val like: (String) -> String,
    /** The row of a genre's playlists, from its name. */
    val genre: (String) -> String,
)

/**
 * Makes Home's rows from the user's own music. YouTube Music gives no recommendations without an
 * account, so they're put together here: songs from the radio of a few of the user's songs, more
 * from their top artists, artists like those and playlists they're in (both listed on the
 * artists' pages), playlists of the genres those suggest ([genresIn]), and songs like the user's
 * own playlists. Music they already have is left out where new music is the point, and anything
 * they're not interested in ([HiddenSet]) everywhere.
 */
class ForYou(private val source: MusicSource, private val titles: ForYouTitles) {
    /**
     * The rows for [taste] and the user's [playlists], in order, leaving out any that came to
     * nothing. A page that can't be fetched only costs its own rows; if nothing could be, this
     * throws why.
     */
    suspend fun make(taste: Taste, playlists: List<OwnPlaylist>, hidden: HiddenSet = HiddenSet()): List<Shelf> = coroutineScope {
        // A few requests at a time, so YouTube Music isn't asked for everything at once.
        val gate = Semaphore(3)
        val failures = ConcurrentLinkedQueue<SourceException>()
        suspend fun <T> ask(load: suspend () -> T): T? = gate.withPermit {
            try {
                load()
            } catch (e: SourceException) {
                failures += e
                null
            }
        }

        // With little else to go on (an album saved, nothing played), saved music stands in.
        val fromSaved = if (taste.artists.size >= SEEDS) {
            emptyList()
        } else {
            taste.saved.take(2).map { async { ask { source.collection(it.url).tracks.items }.orEmpty() } }.awaitAll().flatten()
        }
        val songs = (taste.songs + fromSaved).filterNot(hidden::hides)
        val artists = (taste.artists + fromSaved.mapNotNull { song -> song.artistUrl?.let { TasteArtist(it, song.artist) } })
            .distinctBy { artistKey(it.url) }.filterNot { hidden.hidesArtist(it.url) }

        val pages = artists.take(ARTISTS).map { async { ask { source.artist(it.url) } } }
        // Different ones each time, by different artists, from the songs that say the most.
        val seeds = songs.take(ROW).shuffled().distinctBy { it.artistUrl?.let(::artistKey) ?: it.artist }.take(SEEDS)
        val mixes = seeds.map { async { ask { source.radio(it.id) }.orEmpty() } }
        val like = playlists.filter { it.songs.isNotEmpty() }.take(PLAYLISTS)
            .map { list -> async { list.name to ask { source.radio(list.songs.random().id) }.orEmpty() } }

        val had = (songs + playlists.flatMap { it.songs }).mapTo(HashSet()) { it.id }
        val read = pages.awaitAll().filterNotNull()
        val known = artists.mapTo(HashSet()) { artistKey(it.url) }
        val similar = inTurns(read.map { it.similar }).distinctBy { artistKey(it.url) }.filter { artistKey(it.url) !in known && !hidden.hides(it) }
        val saved = taste.saved.mapTo(HashSet()) { it.url }
        val featured = inTurns(read.map { it.playlists }).distinctBy { it.url }.filter { it.url !in saved && !hidden.hides(it) }
        val inRow = featured.take(ROW).mapTo(HashSet()) { it.url }
        val genres = genresIn(featured.map { it.title }, GENRES).map { genre ->
            async {
                val found = ask { source.search(genre, SearchFilter.Playlists).items }.orEmpty()
                Shelf(titles.genre(genre), found.filterIsInstance<CollectionSummary>().distinctBy { it.url }.filter { it.url !in inRow && it.url !in saved && !hidden.hides(it) }.take(ROW))
            }
        }
        val more = read.map { page -> Shelf(titles.moreFrom(page.name), page.albums.ifEmpty { page.songs }.take(ROW)) }

        val rows = buildList {
            add(Shelf(titles.songs, inTurns(mixes.awaitAll()).distinctBy { it.id }.filter { it.id !in had && !hidden.hides(it) }.take(ROW)))
            addAll(more.take(1))
            add(Shelf(titles.artists, similar.take(ROW)))
            addAll(more.drop(1).take(1))
            add(Shelf(titles.playlists, featured.take(ROW)))
            addAll(genres.awaitAll())
            like.awaitAll().forEach { (name, found) -> add(Shelf(titles.like(name), found.filter { it.id !in had && !hidden.hides(it) }.take(ROW))) }
            addAll(more.drop(2).take(1))
        }.filter { it.items.isNotEmpty() }
        if (rows.isEmpty()) failures.firstOrNull()?.let { throw it }
        rows
    }
}

/** The entries of [lists] taken in turns, one from each, so no single list comes first. */
fun <T> inTurns(lists: List<List<T>>): List<T> {
    val longest = lists.maxOfOrNull { it.size } ?: 0
    return (0 until longest).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }
}

/** Genres as they're searched for and shown, with the words in a playlist's name that point to each. */
private val GENRE_WORDS: Map<String, List<String>> = mapOf(
    "Hip-hop" to listOf("hip-hop", "hip hop", "rap"),
    "R&B" to listOf("r&b", "rnb"),
    "Rock" to listOf("rock"),
    "Metal" to listOf("metal"),
    "Punk" to listOf("punk"),
    "Indie" to listOf("indie"),
    "Alternative" to listOf("alternative"),
    "Pop" to listOf("pop"),
    "K-pop" to listOf("k-pop", "kpop"),
    "Country" to listOf("country"),
    "Folk" to listOf("folk"),
    "Jazz" to listOf("jazz"),
    "Blues" to listOf("blues"),
    "Classical" to listOf("classical"),
    "Electronic" to listOf("electronic", "electronica", "edm"),
    "House" to listOf("house"),
    "Techno" to listOf("techno"),
    "Drum and bass" to listOf("drum and bass", "drum & bass", "dnb"),
    "Reggae" to listOf("reggae", "dancehall"),
    "Latin" to listOf("latin", "reggaeton", "salsa"),
    "Soul" to listOf("soul"),
    "Funk" to listOf("funk"),
    "Disco" to listOf("disco"),
    "Gospel" to listOf("gospel", "worship"),
    "Ambient" to listOf("ambient"),
)

/** Each genre's words as whole words: "pop" isn't in "K-pop" or "popular". */
private val GENRE_PATTERNS: Map<String, Regex> = GENRE_WORDS.mapValues { (_, words) ->
    Regex("(?<![\\p{L}\\p{N}-])(?:${words.joinToString("|") { Regex.escape(it) }})(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
}

/**
 * The genres the playlist names [titles] point to, most often named first, at most [limit].
 * YouTube Music doesn't say what genre an artist is, but the playlists they're in usually do
 * ("Classic Rock Hits"). One mention could be chance, so it takes two. The words are English, as
 * genre names mostly are everywhere; where they aren't, there's just no genre row.
 */
fun genresIn(titles: List<String>, limit: Int): List<String> = GENRE_PATTERNS
    .mapValues { (_, pattern) -> titles.count { pattern.containsMatchIn(it) } }
    .filterValues { it >= 2 }
    .entries.sortedByDescending { it.value }.take(limit).map { it.key }
