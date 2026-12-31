package app.music.pluck.data

import app.music.pluck.extract.Track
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

    @Test fun songsTakenOutStayOut() {
        assertEquals(emptyList<Download>(), withChanges(emptyList(), listOf(song("a", DownloadState.Done, "/a.webm"))))
    }
}
