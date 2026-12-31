package app.music.pluck.player

import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import kotlin.random.Random

/**
 * The order songs play in while shuffle is on: [order] holds each song's place in the queue, first
 * to last. ExoPlayer's own order puts songs added later anywhere at random, so "Play next" wouldn't
 * play next; here a song put into the middle of the queue plays after the current one, and songs
 * added at the end (Add to queue, radio) play last, in the order they were added. [current] is
 * asked for the place of the song playing, on the player's own thread.
 */
class QueueOrder(private val order: List<Int>, private val current: () -> Int) : ShuffleOrder {
    /** Where each song comes in [order], by its place in the queue. */
    private val turns = IntArray(order.size).also { turns -> order.forEachIndexed { turn, index -> turns[index] = turn } }

    override fun getLength(): Int = order.size

    override fun getNextIndex(index: Int): Int = order.getOrElse(turns[index] + 1) { NONE }

    override fun getPreviousIndex(index: Int): Int = order.getOrElse(turns[index] - 1) { NONE }

    override fun getFirstIndex(): Int = order.firstOrNull() ?: NONE

    override fun getLastIndex(): Int = order.lastOrNull() ?: NONE

    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int): ShuffleOrder =
        // The player is only asked when it matters: a new order can be made off its own thread.
        QueueOrder(orderWith(order, insertionIndex, insertionCount, if (order.isEmpty()) 0 else current()), current)

    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int): ShuffleOrder =
        QueueOrder(orderWithout(order, indexFrom, indexToExclusive), current)

    override fun cloneAndClear(): ShuffleOrder = QueueOrder(emptyList(), current)

    private companion object {
        /** ExoPlayer's "no such song" (C.INDEX_UNSET). */
        const val NONE = -1
    }
}

/** A [QueueOrder] playing this player's queue in [order]. */
fun ExoPlayer.queueOrder(order: List<Int>): QueueOrder = QueueOrder(order) { currentMediaItemIndex }

/**
 * [order] once [count] songs are put into the queue at [at], with the song at [current] playing: a
 * new queue is shuffled, songs added at the end go last, and any others straight after the current one.
 */
fun orderWith(order: List<Int>, at: Int, count: Int, current: Int, random: Random = Random): List<Int> {
    val added = (at until at + count).toList()
    if (order.isEmpty()) return added.shuffled(random)
    val moved = order.map { if (it >= at) it + count else it }
    if (at >= order.size) return moved + added
    val turn = order.indexOf(current) + 1
    return moved.take(turn) + added + moved.drop(turn)
}

/** [order] once the songs from [from] up to (not including) [until] are taken out of the queue. */
fun orderWithout(order: List<Int>, from: Int, until: Int): List<Int> =
    order.filter { it !in from until until }.map { if (it >= until) it - (until - from) else it }

/** A new shuffle of [size] songs that starts at [first], so every other song still gets its turn. */
fun shuffledFrom(first: Int, size: Int, random: Random = Random): List<Int> =
    listOf(first) + (0 until size).filter { it != first }.shuffled(random)
