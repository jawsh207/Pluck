package app.music.pluck.extract

import java.nio.file.Files
import java.util.Locale
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * Checks against the real YouTube Music that everything the app needs still works with the
 * current extractor and YouTube Music client: search for songs, albums and artists, suggestions,
 * an album's songs, an artist's page and one of their albums, radio, and a song's audio
 * (including that it actually downloads).
 *
 * Skipped unless Gradle runs with -Plive. CI runs it before every release, on every extractor
 * update, and nightly; a failure there means YouTube has changed something.
 *
 * YouTube asks servers in data centres (such as GitHub's) to "sign in to confirm you're not a
 * bot" before it gives out a song's audio, whichever extractor is used, and now and then answers
 * them with a web page instead of data. Neither is a breakage the app can fix, so those checks
 * are skipped (reported as "couldn't check") rather than failed when it happens. On a machine
 * with a home connection they run in full.
 */
class LiveYouTubeMusicTest {
    /** Sets up the source once for all the checks. */
    companion object {
        private lateinit var source: MusicSource

        /** Skips everything unless live tests were asked for. */
        @JvmStatic
        @BeforeClass
        fun setUp() {
            assumeTrue("live YouTube tests run with -Plive", System.getProperty("pluck.live") == "true")
            source = NewPipeMusicSource.start(NewPipeMusicSource.httpClient(Files.createTempDirectory("pluck-live").toFile()), Locale.US)
        }

        /** Rick Astley's "Never Gonna Give You Up": long-lived and everywhere. */
        const val SONG = "dQw4w9WgXcQ"
    }

    @Test fun searchSongs() = runBlocking {
        val results = source.search("daft punk", SearchFilter.Songs)
        val tracks = results.items.filterIsInstance<Track>()
        assertTrue("no songs found", tracks.isNotEmpty())
        assertTrue("songs without a video id", tracks.all { videoIdOf(it.url) == it.id })
        assertTrue("songs without an artist", tracks.any { it.artist.isNotBlank() })
        assertTrue("search has no next page", results.next != null)
        val more = source.moreSearch("daft punk", SearchFilter.Songs, results.next!!)
        assertTrue("second page of search is empty", more.items.isNotEmpty())
    }

    @Test fun homeAndExplorePages() = runBlocking {
        val home = source.home()
        assertTrue("Home has no shelves", home.isNotEmpty())
        assertTrue("Home's shelves are empty", home.all { it.items.isNotEmpty() })
        val explore = source.explore()
        assertTrue("Explore has no shelves", explore.isNotEmpty())
        // A playlist from either page opens, YouTube Music's own ones included.
        val playlist = (home + explore).flatMap { it.items }.filterIsInstance<CollectionSummary>().firstOrNull { it.kind == CollectionKind.Playlist }
        if (playlist != null) assertTrue("a Home or Explore playlist has no songs", source.collection(playlist.url).tracks.items.isNotEmpty())
    }

    @Test fun suggestions() = runBlocking {
        assertTrue("no suggestions", source.suggestions("daft p").isNotEmpty())
    }

    @Test fun albumAndItsSongs() = runBlocking {
        val albums = source.search("random access memories", SearchFilter.Albums).items.filterIsInstance<CollectionSummary>()
        assertTrue("no albums found", albums.isNotEmpty())
        val album = source.collection(albums.first().url)
        assertTrue("album has no title", album.title.isNotBlank())
        assertTrue("album has no songs", album.tracks.items.isNotEmpty())
    }

    @Test fun artistPageAndTheirAlbum() = runBlocking {
        val artists = source.search("daft punk", SearchFilter.Artists).items.filterIsInstance<ArtistSummary>()
        assertTrue("no artists found", artists.isNotEmpty())
        val artist = source.artist(artists.first().url)
        assertTrue("artist has no name", artist.name.isNotBlank())
        assertTrue("artist has no songs", artist.songs.isNotEmpty())
        assertTrue("artist has no albums", artist.albums.isNotEmpty())
        // Home's rows come from these.
        assertTrue("artist page suggests no artists", artist.similar.isNotEmpty())
        assertTrue("artist page lists no playlists", artist.playlists.isNotEmpty())
        // Albums on an artist's page are YouTube Music album pages, read by the app's own client.
        val album = source.collection(artist.albums.first().url)
        assertTrue("artist's album has no songs", album.tracks.items.isNotEmpty())
    }

    @Test fun radio() = runBlocking {
        val radio = unlessBlocked { source.radio(SONG) }
        assertTrue("radio is empty", radio.isNotEmpty())
        assertTrue("radio repeats the song it's for", radio.none { it.id == SONG })
    }

    @Test fun audioStreamDownloads() = runBlocking {
        val audio = unlessBlocked { source.audio(SONG) }
        // YouTube can hand out addresses that then refuse to play (HTTP 403), so fetch the
        // first bytes to be sure.
        val reply = NewPipeMusicSource.httpClient(Files.createTempDirectory("pluck-live").toFile()).newCall(
            Request.Builder().url(audio.url).header("Range", "bytes=0-1023").build(),
        ).execute()
        reply.use { assertTrue("audio refused: HTTP ${it.code}", it.code == 200 || it.code == 206) }
    }

    /**
     * Runs [block], skipping the test (rather than failing it) when YouTube refuses this machine
     * with its bot check, since that says nothing about whether the app works on a phone.
     */
    private suspend fun <T> unlessBlocked(block: suspend () -> T): T = try {
        block()
    } catch (e: SourceException.Blocked) {
        assumeTrue("BLOCKED: YouTube asked this machine to sign in (${e.cause?.javaClass?.simpleName}); couldn't check", false)
        throw e
    }
}
