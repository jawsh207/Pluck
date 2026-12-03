package app.music.pluck.extract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistMatchTest {
    private val page = "https://www.youtube.com/channel/UCuAXFkgsw1L7xaCfnd5JJOw"

    @Test fun sameChannelCounts() {
        assertTrue(isByArtist("Daft Punk", page, "Someone Else", page))
    }

    @Test fun nameAmongCredits() {
        assertTrue(isByArtist("Daft Punk", page, "Daft Punk", null))
        assertTrue(isByArtist("Daft Punk", page, "Pharrell Williams & daft punk", null))
        assertTrue(isByArtist("Daft Punk", page, "The Weeknd, Daft Punk", null))
    }

    @Test fun otherArtistsDont() {
        assertFalse(isByArtist("Daft Punk", page, "Daft Punk Tribute Band", null))
        assertFalse(isByArtist("Daft Punk", page, null, null))
        assertFalse(isByArtist("Daft Punk", page, "Justice", "https://www.youtube.com/channel/UCxxxxxxxxxxxxxxxxxxxxxx"))
    }
}
