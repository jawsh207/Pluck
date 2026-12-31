package app.music.pluck.extract

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsTest {
    @Test fun lrcLines() {
        val lines = parseLrc(
            """
            [ar: Someone]
            [00:12.34] First line
            [00:05.1]Earlier
            [01:02.345][01:30.00] Twice
            no time here
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                LyricLine(5_100, "Earlier"),
                LyricLine(12_340, "First line"),
                LyricLine(62_345, "Twice"),
                LyricLine(90_000, "Twice"),
            ),
            lines,
        )
    }

    @Test fun lineAtAPosition() {
        val lines = listOf(LyricLine(1000, "a"), LyricLine(5000, "b"))
        assertEquals(-1, lineAt(lines, 999))
        assertEquals(0, lineAt(lines, 1000))
        assertEquals(1, lineAt(lines, 60_000))
    }

    @Test fun titlesWithoutYouTubeExtras() {
        assertEquals("Get Lucky", cleanTitle("Get Lucky (Official Video)"))
        assertEquals("Hey Jude", cleanTitle("Hey Jude [Remastered 2015]"))
        assertEquals("Song (feat. Someone)", cleanTitle("Song (feat. Someone)"))
    }

    @Test fun searchedLyricsMatchTheSongsLength() {
        fun entry(length: Int, synced: String?, plain: String) =
            """{"duration":$length,"syncedLyrics":${synced?.let { "\"$it\"" }},"plainLyrics":"$plain"}"""
        fun best(seconds: Long, vararg entries: String) =
            bestLyrics(Json.parseToJsonElement(entries.joinToString(",", "[", "]")).jsonArray, seconds)

        val live = entry(300, "[00:09.00] Live", "Live")
        val album = entry(201, "[00:05.00] Album", "Album")
        val wordsOnly = entry(200, null, "Words")
        assertEquals("Album", best(200, live, wordsOnly, album)!!.lines.single().text)
        // Only a longer version is timed: its words are shown, but not its timings.
        val other = best(200, live)!!
        assertEquals(false, other.synced)
        assertEquals("Live", other.plain)
        assertEquals("Words", best(200, live, wordsOnly)!!.plain)
        assertEquals(true, best(-1, live)!!.synced)
        assertNull(best(200))
    }

    @Test fun playlistLinks() {
        assertEquals(playlistUrlOf("PL123"), collectionUrlFromLink("https://www.youtube.com/playlist?list=PL123"))
        assertEquals(playlistUrlOf("OLAK5uy_x"), collectionUrlFromLink(" https://music.youtube.com/playlist?list=OLAK5uy_x&si=abc "))
        assertEquals(playlistUrlOf("PL9"), collectionUrlFromLink("https://youtu.be/abc?list=PL9"))
        assertEquals(browseUrlOf("MPREb_abc"), collectionUrlFromLink("https://music.youtube.com/browse/MPREb_abc"))
        assertNull(collectionUrlFromLink("https://example.com/playlist?list=PL1"))
        assertNull(collectionUrlFromLink("https://music.youtube.com/watch?v=abc"))
        assertNull(collectionUrlFromLink("not a link"))
    }
}
