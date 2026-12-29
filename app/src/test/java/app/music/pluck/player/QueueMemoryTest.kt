package app.music.pluck.player

import app.music.pluck.extract.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QueueMemoryTest {
    private fun track(id: String) = Track("https://music.youtube.com/watch?v=$id", id, "Title $id", "Artist", "https://music.youtube.com/channel/UC1", "https://i.ytimg.com/$id.jpg", 200)
    private val songs = listOf(track("a"), track("b"), track("c"))

    @Test fun roundTrip() {
        val queue = SavedQueue(songs, order = listOf(2, 0, 1), repeatMode = 2)
        assertEquals(queue, decodeQueue(encodeQueue(queue)))
        assertEquals(SavedQueue(songs), decodeQueue(encodeQueue(SavedQueue(songs))))
    }

    @Test fun notAQueue() {
        assertNull(decodeQueue(""))
        assertNull(decodeQueue("{}"))
        assertNull(decodeQueue(encodeQueue(SavedQueue(emptyList()))))
    }

    @Test fun anOrderThatDoesntFitIsDropped() {
        assertNull(decodeQueue(encodeQueue(SavedQueue(songs, order = listOf(0, 1))))!!.order)
        assertNull(decodeQueue(encodeQueue(SavedQueue(songs, order = listOf(0, 1, 1))))!!.order)
    }

    @Test fun placeIsFoundBySong() {
        val queue = SavedQueue(songs)
        assertEquals(1 to 5_000L, atPlace(queue, 1, "b", 5_000).let { it.index to it.positionMs })
        // The queue changed after the place was saved, or the other way round.
        assertEquals(2 to 5_000L, atPlace(queue, 0, "c", 5_000).let { it.index to it.positionMs })
        assertEquals(0 to 0L, atPlace(queue, 1, "gone", 5_000).let { it.index to it.positionMs })
        assertEquals(1 to 0L, atPlace(queue, 1, "b", -1).let { it.index to it.positionMs })
    }
}
