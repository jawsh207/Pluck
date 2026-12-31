package app.music.pluck.data

import app.music.pluck.extract.Track
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

/** The downloads' index and the changes kept beside it. */
class DownloadsIndexTest {
    private fun song(id: String, state: DownloadState, file: String? = null) =
        Download(Track("https://music.youtube.com/watch?v=$id", id, "Title $id", "Artist", null, null, 200), state, file, progress = if (state == DownloadState.Done) 1f else 0f)

    @Test fun survivesSaving() {
        val songs = listOf(song("a", DownloadState.Done, "/a.webm"), song("b", DownloadState.Queued), song("c", DownloadState.Failed))
        assertEquals(songs, decodeDownloads(encodeDownloads(songs)))
    }

    @Test fun changesReplaceEarlierEntries() {
        val listed = listOf(song("a", DownloadState.Queued), song("b", DownloadState.Queued))
        val changed = listOf(song("a", DownloadState.Failed), song("a", DownloadState.Done, "/a.webm"))
        assertEquals(listOf(song("a", DownloadState.Done, "/a.webm"), song("b", DownloadState.Queued)), withChanges(listed, changed))
    }

    @Test fun aLostIndexIsMadeAgainFromTheFiles() {
        val dir = Files.createTempDirectory("downloads").toFile()
        listOf("abc_-123456.webm", "def_-123456.m4a").forEach { File(dir, it).writeText("sound") }
        listOf("ghi_-123456.webm.part", "index.json.damaged").forEach { File(dir, it).writeText("not a song") }
        File(dir, "jkl_-123456.webm").writeText("")
        val found = downloadsIn(dir)
        assertEquals(setOf("abc_-123456", "def_-123456"), found.map { it.track.id }.toSet())
        assertEquals(setOf(DownloadState.Done), found.map { it.state }.toSet())
        // What the changes still say of one is used.
        val named = song("abc_-123456", DownloadState.Done, "/a.webm")
        assertEquals("Title abc_-123456", withChanges(found, listOf(named)).first { it.track.id == "abc_-123456" }.track.title)
    }

    @Test fun signsInASearchAreJustSigns() {
        assertEquals("100\\%", likeText("100%"))
        assertEquals("a\\_b\\\\c", likeText("a_b\\c"))
        assertEquals("daft punk", likeText("daft punk"))
    }

    @Test fun songsTakenOutStayOut() {
        assertEquals(emptyList<Download>(), withChanges(emptyList(), listOf(song("a", DownloadState.Done, "/a.webm"))))
    }
}
