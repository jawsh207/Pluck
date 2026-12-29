package app.music.pluck.data

import app.music.pluck.extract.Artist
import app.music.pluck.extract.ArtistSummary
import app.music.pluck.extract.Collection
import app.music.pluck.extract.CollectionKind
import app.music.pluck.extract.CollectionSummary
import app.music.pluck.extract.MusicItem
import app.music.pluck.extract.MusicSource
import app.music.pluck.extract.NextPage
import app.music.pluck.extract.PlayableAudio
import app.music.pluck.extract.Results
import app.music.pluck.extract.SearchFilter
import app.music.pluck.extract.Shelf
import app.music.pluck.extract.SourceException
import app.music.pluck.extract.Track
import app.music.pluck.ui.explore.explorePage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForYouTest {
    private fun artistUrl(name: String) = "https://music.youtube.com/channel/UC$name"

    private fun song(id: String, artist: String) = Track("https://music.youtube.com/watch?v=$id", id, id, artist, artistUrl(artist), null, 1)

    private fun list(name: String) = CollectionSummary("https://music.youtube.com/playlist?list=$name", name, null, null, CollectionKind.Playlist, -1)

    private fun album(name: String) = CollectionSummary("https://music.youtube.com/browse/MPREb_$name", name, null, null, CollectionKind.Album, -1)

    private val titles = ForYouTitles("Songs", "Artists", "Playlists", { "More from $it" }, { "Like $it" }, { "$it playlists" })

    /** YouTube Music with a page for every artist, or nothing at all when [offline]. */
    private inner class Fake(val offline: Boolean = false, val homeFails: Boolean = false) : MusicSource {
        private fun <T> answer(value: T): T = if (offline) throw SourceException.Offline(Exception()) else value
        override suspend fun artist(url: String): Artist {
            val name = url.substringAfterLast("UC")
            return answer(
                Artist(
                    url, name, null, null, null, null, listOf(song("$name-top", name)), listOf(album("$name album")),
                    similar = listOf(ArtistSummary(artistUrl("Queen"), "Queen", null, -1), ArtistSummary(artistUrl("$name-like"), "$name-like", null, -1)),
                    playlists = listOf(list("Classic Rock $name"), list("Best of $name")),
                ),
            )
        }
        override suspend fun radio(videoId: String) = answer(listOf(song("liked", "Queen"), song("$videoId-next", "Other")))
        override suspend fun search(query: String, filter: SearchFilter) = answer(Results<MusicItem>(listOf(list("Found $query"), list("Best of Queen")), null))
        override suspend fun collection(url: String) = answer(Collection(url, "", null, null, 1, Results(listOf(song("from-album", "Abba")), null)))
        override suspend fun home() = if (homeFails) throw SourceException.Offline(Exception()) else answer(listOf(Shelf("Mixes", listOf(list("m"))), Shelf("Charts", listOf(list("home")))))
        override suspend fun explore() = answer(listOf(Shelf("Charts", listOf(list("explore")))))
        override suspend fun moreSearch(query: String, filter: SearchFilter, page: NextPage) = error("unused")
        override suspend fun suggestions(query: String) = error("unused")
        override suspend fun moreTracks(collectionUrl: String, page: NextPage) = error("unused")
        override suspend fun audio(videoId: String, saveData: Boolean): PlayableAudio = error("unused")
    }

    private val nobody = emptyList<Track>()

    @Test fun nothingYet() {
        assertTrue(tasteOf(nobody, nobody, nobody, nobody, emptyList(), emptyList()).isEmpty)
        assertFalse(tasteOf(nobody, nobody, listOf(song("a", "Abba")), nobody, emptyList(), emptyList()).isEmpty)
    }

    @Test fun favouritesComeFirst() {
        val taste = tasteOf(
            liked = listOf(song("a", "Queen")),
            mostPlayed = listOf(song("b", "Abba"), song("a", "Queen")),
            recent = listOf(song("c", "Muse"), song("b", "Abba")),
            inPlaylists = nobody,
            saved = emptyList(),
            // The same artist by YouTube's other address is still one artist.
            followed = listOf(FollowedArtist("https://www.youtube.com/channel/UCMuse", "Muse", null, 0)),
        )
        assertEquals(listOf("Muse", "Queen", "Abba"), taste.artists.map { it.name })
        assertEquals(listOf("a", "b", "c"), taste.songs.map { it.id })
    }

    @Test fun rowsFromTheirMusic() = runBlocking {
        val taste = tasteOf(listOf(song("liked", "Queen"), song("b", "Muse")), nobody, nobody, nobody, emptyList(), emptyList())
        val rows = ForYou(Fake(), titles).make(taste, listOf(OwnPlaylist("Gym", listOf(song("g", "Gojira"))))).associateBy { it.title }
        assertEquals(
            listOf("Songs", "More from Queen", "Artists", "More from Muse", "Playlists", "Rock playlists", "Like Gym"),
            rows.keys.toList(),
        )
        // Not songs, artists or playlists that are already theirs or already shown.
        assertEquals(setOf("liked-next", "b-next"), rows.getValue("Songs").items.map { (it as Track).id }.toSet())
        assertEquals(listOf("Queen-like", "Muse-like"), rows.getValue("Artists").items.map { (it as ArtistSummary).name })
        assertEquals(listOf("Found Rock"), rows.getValue("Rock playlists").items.map { (it as CollectionSummary).title })
    }

    @Test fun onlyAnAlbumSaved() = runBlocking {
        val taste = tasteOf(nobody, nobody, nobody, nobody, listOf(SavedCollection("u", "Gold", "Abba", null, CollectionKind.Album, 0)), emptyList())
        assertFalse(taste.isEmpty)
        assertTrue(ForYou(Fake(), titles).make(taste, emptyList()).any { it.title == "More from Abba" })
    }

    @Test fun saysWhyWhenNothingLoads() {
        val taste = tasteOf(listOf(song("a", "Queen")), nobody, nobody, nobody, emptyList(), emptyList())
        assertTrue(runCatching { runBlocking { ForYou(Fake(offline = true), titles).make(taste, emptyList()) } }.exceptionOrNull() is SourceException.Offline)
    }

    @Test fun genresFromPlaylistNames() {
        val names = listOf("Classic Rock Hits", "Rock Workout", "Soft rock", "K-Pop Party", "Popular now", "Pop Hits", "90s Hip-Hop", "Rap Life", "Jazz")
        assertEquals(listOf("Rock", "Hip-hop"), genresIn(names, 3))
        assertEquals(listOf("Rock"), genresIn(names, 1))
    }

    @Test fun exploreHasBothPages() = runBlocking {
        val shelves = explorePage(Fake())
        assertEquals(listOf("Charts", "Mixes"), shelves.map { it.title })
        assertEquals("explore", (shelves[0].items[0] as CollectionSummary).title)
        assertEquals(listOf("Charts"), explorePage(Fake(homeFails = true)).map { it.title })
        assertTrue(runCatching { explorePage(Fake(offline = true)) }.exceptionOrNull() is SourceException.Offline)
    }
}
