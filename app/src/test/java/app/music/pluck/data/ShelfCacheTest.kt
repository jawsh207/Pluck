package app.music.pluck.data

import app.music.pluck.extract.ArtistSummary
import app.music.pluck.extract.CollectionKind
import app.music.pluck.extract.CollectionSummary
import app.music.pluck.extract.Shelf
import app.music.pluck.extract.Track
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfCacheTest {
    private val shelves = listOf(
        Shelf(
            "Quick picks",
            listOf(
                Track("https://music.youtube.com/watch?v=a1", "a1", "Get Lucky", "Daft Punk", "https://www.youtube.com/channel/UCdp", "https://lh3.googleusercontent.com/a", 369),
                Track("https://music.youtube.com/watch?v=a2", "a2", "Unknown length", "", null, null, -1, isVideo = true),
            ),
        ),
        Shelf(
            "New releases",
            listOf(
                CollectionSummary("https://music.youtube.com/browse/MPREb_x", "Homework", "Daft Punk", null, CollectionKind.Album, -1),
                CollectionSummary("https://music.youtube.com/playlist?list=RDCLAK5uy_x", "Hits", null, "https://lh3.googleusercontent.com/p", CollectionKind.Playlist, 50),
                ArtistSummary("https://www.youtube.com/channel/UCtb", "Thomas Bangalter", null, -1),
            ),
        ),
    )

    @Test fun shelvesSurviveSaving() {
        val cache = ShelfCache(Files.createTempDirectory("shelves").toFile())
        assertNull(cache.read("home"))
        cache.write("home", shelves)
        val read = cache.read("home")!!
        assertEquals(shelves, read.shelves)
        assertTrue(read.savedAt > 0)
    }

    @Test fun unreadableEntriesAreSkipped() {
        val text = """{"savedAt":5,"shelves":[{"title":"A","items":[{"url":"u","kind":"podcast"}]},
            {"title":"B","items":[{"kind":"track"},{"url":"https://music.youtube.com/browse/MPREb_y","kind":"collection","title":"Y"}]}]}"""
        val read = decodeShelves(text)
        assertEquals(5L, read.savedAt)
        assertEquals(listOf("B"), read.shelves.map { it.title })
        assertEquals(CollectionKind.Playlist, (read.shelves[0].items[0] as CollectionSummary).kind)
    }
}
