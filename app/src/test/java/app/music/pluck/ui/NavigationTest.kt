package app.music.pluck.ui

import app.music.pluck.data.AutoPlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavigationTest {
    @Test fun everyScreenSurvivesSaving() {
        val screens = listOf(
            Screen.Home,
            Screen.Search,
            Screen.Settings,
            Screen.NowPlaying,
            Screen.Collection("https://music.youtube.com/playlist?list=OLAK5uy_x|y"),
            Screen.Artist("https://www.youtube.com/channel/UCabc"),
            Screen.Liked,
            Screen.History,
            Screen.Downloads,
            Screen.Equalizer,
            Screen.MyPlaylist(42),
            Screen.Automatic(AutoPlaylist.Neglected),
        )
        screens.forEach { assertEquals(it, decodeScreen(it.encode())) }
    }

    @Test fun unknownTextIsDropped() {
        assertNull(decodeScreen("video|abc"))
        assertNull(decodeScreen("collection"))
        assertNull(decodeScreen("automatic|Gone"))
    }
}
