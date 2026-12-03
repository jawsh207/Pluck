package app.music.pluck.player

import app.music.pluck.extract.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class RadioTest {
    private fun track(id: String) = Track("https://music.youtube.com/watch?v=$id", id, id, "", null, null, -1)

    @Test fun skipsSongsAlreadyQueuedAndRepeats() {
        val added = radioAdditions(setOf("a", "b"), listOf(track("b"), track("c"), track("c"), track("d"), track("a")))
        assertEquals(listOf("c", "d"), added.map { it.id })
    }

    @Test fun keepsToTheLimit() {
        val added = radioAdditions(emptySet(), (1..40).map { track("t$it") }, limit = 25)
        assertEquals(25, added.size)
        assertEquals("t1", added.first().id)
    }
}
