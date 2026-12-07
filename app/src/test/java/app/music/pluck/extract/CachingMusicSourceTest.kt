package app.music.pluck.extract

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class CachingMusicSourceTest {
    /** A source that counts how often it's asked for an artist, answering a new name each time. */
    private class Counting : MusicSource {
        var asked = 0
        override suspend fun artist(url: String): Artist {
            asked++
            return Artist(url, "Artist $asked", null, null, null, null, emptyList(), emptyList())
        }
        override suspend fun search(query: String, filter: SearchFilter) = Results<MusicItem>(emptyList(), null)
        override suspend fun moreSearch(query: String, filter: SearchFilter, page: NextPage) = Results<MusicItem>(emptyList(), null)
        override suspend fun home() = emptyList<Shelf>()
        override suspend fun explore() = emptyList<Shelf>()
        override suspend fun suggestions(query: String) = emptyList<String>()
        override suspend fun collection(url: String) = error("not used")
        override suspend fun moreTracks(collectionUrl: String, page: NextPage) = error("not used")
        override suspend fun radio(videoId: String) = emptyList<Track>()
        override suspend fun audio(videoId: String, saveData: Boolean) = PlayableAudio("https://example.com/$videoId", null, null)
    }

    @Test fun answersAreKeptUntilTheyGoStale() = runBlocking {
        val counting = Counting()
        var now = 0L
        val source = CachingMusicSource(counting) { now }
        assertEquals("Artist 1", source.artist("u").name)
        now += 29 * 60_000L
        assertEquals("Artist 1", source.artist("u").name)
        assertEquals(1, counting.asked)
        now += 2 * 60_000L
        assertEquals("Artist 2", source.artist("u").name)
        // A different page is its own answer.
        assertEquals("Artist 3", source.artist("other").name)
    }

    @Test fun audioIsNeverKept() = runBlocking {
        val source = CachingMusicSource(Counting())
        assertEquals("https://example.com/x", source.audio("x").url)
    }
}
