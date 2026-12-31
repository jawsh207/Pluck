package app.music.pluck.player

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

/** The order a shuffled queue plays in as songs come and go. */
class QueueOrderTest {
    private val random = Random(1)

    @Test fun shufflingStartsAtTheCurrentSongAndMissesNone() {
        val order = shuffledFrom(7, 50, random)
        assertEquals(7, order.first())
        assertEquals((0 until 50).toList(), order.sorted())
    }

    @Test fun aNewQueueIsShuffledWhole() {
        assertEquals((0 until 30).toList(), orderWith(emptyList(), 0, 30, current = 0, random).sorted())
    }

    @Test fun playNextPlaysNext() {
        // Song 0 is playing; one put in after it takes place 1, and moves the others along.
        assertEquals(listOf(3, 0, 1, 2), orderWith(listOf(2, 0, 1), 1, 1, current = 0))
        // The list's last song is playing, so it goes in front of it, and still plays next.
        assertEquals(listOf(3, 2, 0, 1), orderWith(listOf(2, 0, 1), 2, 1, current = 2))
    }

    @Test fun songsAddedAtTheEndPlayLastInOrder() {
        assertEquals(listOf(2, 0, 1, 3, 4), orderWith(listOf(2, 0, 1), 3, 2, current = 2))
    }

    @Test fun removingClosesTheGap() {
        assertEquals(listOf(1, 0), orderWithout(listOf(2, 0, 1), 1, 2))
        assertEquals(emptyList<Int>(), orderWithout(listOf(1, 0), 0, 2))
    }

    @Test fun aNewOrderDoesntAskThePlayer() {
        val order = QueueOrder(listOf(1, 0)) { error("asked") }
        assertEquals(5, order.cloneAndClear().cloneAndInsert(0, 5).length)
    }

    @Test fun walksTheOrderBothWays() {
        val order = QueueOrder(listOf(2, 0, 1)) { 0 }
        assertEquals(listOf(2, 0, 1, -1), listOf(order.firstIndex, order.getNextIndex(2), order.getNextIndex(0), order.getNextIndex(1)))
        assertEquals(listOf(1, 0, 2, -1), listOf(order.lastIndex, order.getPreviousIndex(1), order.getPreviousIndex(0), order.getPreviousIndex(2)))
        assertEquals(-1, QueueOrder(emptyList()) { 0 }.firstIndex)
    }
}
