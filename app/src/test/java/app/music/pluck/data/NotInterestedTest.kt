package app.music.pluck.data

import app.music.pluck.extract.ArtistSummary
import app.music.pluck.extract.CollectionKind
import app.music.pluck.extract.CollectionSummary
import app.music.pluck.extract.Track
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotInterestedTest {
    private val artist = "https://music.youtube.com/channel/UCabcdefghijklmnopqrstuv"
    private fun track(id: String, by: String? = null, name: String = "Someone") = Track("https://music.youtube.com/watch?v=$id", id, "Title", name, by, null, 200)
    private fun album(url: String, by: String?) = CollectionSummary(url, "Album", by, null, CollectionKind.Album, 9)
    private val hidden = hiddenSetOf(
        listOf(
            HiddenItem("song1", HiddenItem.SONG, "Title", 1),
            HiddenItem(artistKey(artist), HiddenItem.ARTIST, "The Band", 2),
            HiddenItem("https://music.youtube.com/playlist?list=PL1", HiddenItem.COLLECTION, "Mix", 3),
        ),
    )

    @Test fun hidesASongButNotOthersByItsArtist() {
        assertTrue(hidden.hides(track("song1")))
        assertFalse(hidden.hides(track("song2")))
    }

    @Test fun hidesEverythingByAnArtist() {
        assertTrue(hidden.hides(track("song3", artist)))
        assertTrue(hidden.hides(ArtistSummary(artist, "The Band", null, -1)))
        assertTrue(hidden.hides(ArtistSummary("https://www.youtube.com/channel/UCabcdefghijklmnopqrstuv", "The Band", null, -1)))
        // Albums only give the artist's name.
        assertTrue(hidden.hides(album("https://music.youtube.com/browse/MPREb_1", "the band ")))
        assertFalse(hidden.hides(album("https://music.youtube.com/browse/MPREb_1", null)))
    }

    @Test fun aNameOnlyCountsWhenTheArtistIsntKnown() {
        assertTrue(hidden.hides(track("song4", name = "The Band")))
        assertFalse(hidden.hides(track("song4", "https://music.youtube.com/channel/UCanotherbandofthesamenam", "The Band")))
    }

    @Test fun hidesAPlaylist() {
        assertTrue(hidden.hides(album("https://music.youtube.com/playlist?list=PL1", null)))
        assertFalse(HiddenSet().hides(album("https://music.youtube.com/playlist?list=PL1", null)))
    }
}
