package app.music.pluck.data

import app.music.pluck.extract.CollectionKind
import app.music.pluck.extract.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryFilesTest {
    private fun track(id: String) = Track("https://music.youtube.com/watch?v=$id", id, "Title $id", "Artist", "https://music.youtube.com/channel/UC1", "https://i.ytimg.com/$id.jpg", 200)

    @Test fun roundTrip() {
        val snapshot = LibrarySnapshot(
            liked = listOf(track("a"), track("b")),
            playlists = listOf(SavedPlaylist("Mix", listOf(track("c")))),
            collections = listOf(SavedCollection("https://music.youtube.com/browse/MPREb_1", "Album", "Artist", null, CollectionKind.Album, 5)),
            artists = listOf(FollowedArtist("https://music.youtube.com/channel/UC1", "Artist", null, 7)),
        )
        val back = decodeLibrary(encodeLibrary(snapshot))!!
        assertEquals(snapshot.liked.map { it.id }, back.liked.map { it.id })
        assertEquals(snapshot.liked.first().title, back.liked.first().title)
        assertEquals(snapshot.playlists.single().name, back.playlists.single().name)
        assertEquals(listOf("c"), back.playlists.single().tracks.map { it.id })
        assertEquals(snapshot.collections, back.collections)
        assertEquals(snapshot.artists, back.artists)
    }

    @Test fun notALibraryFile() {
        assertNull(decodeLibrary("{}"))
        assertNull(decodeLibrary("nonsense"))
        assertNull(decodeLibrary("""{"format":"something-else"}"""))
    }

    @Test fun downloadsIndex() {
        val list = listOf(
            Download(track("a"), DownloadState.Done, "/files/downloads/a.m4a", "audio/mp4", -3.5f, 1f),
            Download(track("b"), DownloadState.Queued),
        )
        val back = decodeDownloads(encodeDownloads(list))
        assertEquals(list.map { it.track.id }, back.map { it.track.id })
        assertEquals(list[0].file, back[0].file)
        assertEquals(list[0].loudnessDb, back[0].loudnessDb)
    }
}
