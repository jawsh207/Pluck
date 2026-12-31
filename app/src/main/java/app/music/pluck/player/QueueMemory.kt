package app.music.pluck.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.music.pluck.data.decodeTrack
import app.music.pluck.data.encodeTrack
import app.music.pluck.extract.Track
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * The queue as it was: its songs, the one it was at ([index]) and how far in, the order they were
 * shuffled in (null when shuffle was off) and the repeat mode (Player.REPEAT_MODE_*).
 */
data class SavedQueue(
    val tracks: List<Track>,
    val index: Int = 0,
    val positionMs: Long = 0,
    val order: List<Int>? = null,
    val repeatMode: Int = 0,
)

/** What [player] has queued and where it is, or null with nothing queued. */
fun savedQueueOf(player: Player): SavedQueue? {
    if (player.currentTimeline.isEmpty) return null
    return SavedQueue(
        tracks = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).toTrack() },
        index = player.currentMediaItemIndex,
        positionMs = placeIn(player),
        order = if (player.shuffleModeEnabled) shuffledOrderOf(player) else null,
        repeatMode = player.repeatMode,
    )
}

/** The order [player]'s queue plays in when shuffled, as each song's place in the queue. */
fun shuffledOrderOf(player: Player): List<Int> {
    val timeline = player.currentTimeline
    return generateSequence(timeline.getFirstWindowIndex(true)) { timeline.getNextWindowIndex(it, Player.REPEAT_MODE_OFF, true) }
        .takeWhile { it != C.INDEX_UNSET }.take(timeline.windowCount).toList()
}

/** How far into its song [player] is; the start once the queue has finished, so playing again isn't over at once. */
fun placeIn(player: Player): Long = if (player.playbackState == Player.STATE_ENDED) 0 else player.currentPosition.coerceAtLeast(0)

/** Queues [queue] again where it was, shuffled the same way, without playing it. */
fun ExoPlayer.putBack(queue: SavedQueue) {
    setMediaItems(queue.tracks.map(::mediaItemFor), queue.index, queue.positionMs)
    // A new shuffle would bring round songs already played, so the old order comes back.
    queue.order?.let { setShuffleOrder(queueOrder(it)) }
    shuffleModeEnabled = queue.order != null
    repeatMode = queue.repeatMode
}

/** [queue]'s songs, order and repeat mode as text; where it was is kept separately ([QueueMemory]). */
fun encodeQueue(queue: SavedQueue): String = buildJsonObject {
    put("songs", buildJsonArray { queue.tracks.forEach { add(encodeTrack(it)) } })
    queue.order?.let { order -> put("order", buildJsonArray { order.forEach { add(JsonPrimitive(it)) } }) }
    put("repeat", queue.repeatMode)
}.toString()

/** A queue written by [encodeQueue], at its first song, or null if [text] isn't one or it's empty. */
fun decodeQueue(text: String): SavedQueue? {
    val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
    val tracks = (root["songs"] as? JsonArray)?.mapNotNull(::decodeTrack).orEmpty()
    if (tracks.isEmpty()) return null
    val order = (root["order"] as? JsonArray)?.map { (it as? JsonPrimitive)?.intOrNull ?: -1 }
    return SavedQueue(
        tracks = tracks,
        // An order that doesn't cover exactly these songs is no use: play them as listed.
        order = order?.takeIf { it.sorted() == tracks.indices.toList() },
        repeatMode = (root["repeat"] as? JsonPrimitive)?.intOrNull?.takeIf { it in 0..2 } ?: 0,
    )
}

/**
 * [queue] at the place last saved: song [id] at [index], [positionMs] in. The place is saved more
 * often than the queue, so if they don't match, the song is looked for; failing that, the queue
 * starts from the top.
 */
fun atPlace(queue: SavedQueue, index: Int, id: String, positionMs: Long): SavedQueue {
    val at = if (queue.tracks.getOrNull(index)?.id == id) index else queue.tracks.indexOfFirst { it.id == id }
    return if (at < 0) queue else queue.copy(index = at, positionMs = positionMs.coerceAtLeast(0))
}

/**
 * Keeps the queue on the phone, so it's there again after the app is closed or the phone restarts.
 * The songs go in a file, written when the queue changes; the song and position, which change all
 * the time while playing, in small preferences beside it.
 */
class QueueMemory(context: Context, private val scope: CoroutineScope) {
    private val file = File(context.filesDir, "queue.json")
    private val place = context.getSharedPreferences("queue", Context.MODE_PRIVATE)

    // One write at a time, in the order they were asked for, so an older queue never lands last.
    private val writer = Dispatchers.IO.limitedParallelism(1)

    // The songs as last read or written, so the file is only read once.
    private var loaded = false
    private var kept: SavedQueue? = null

    /** The kept songs, from the file the first time. */
    @Synchronized
    private fun songs(): SavedQueue? {
        if (!loaded) {
            kept = runCatching { decodeQueue(file.readText()) }.getOrNull()
            loaded = true
        }
        return kept
    }

    /** Reads the file ahead of [read], off the main thread, since a long queue takes a moment. */
    fun preload() {
        songs()
    }

    /** The queue last saved, or null. */
    fun read(): SavedQueue? {
        val queue = songs() ?: return null
        val id = place.getString("song", null) ?: return queue
        return atPlace(queue, place.getInt("index", 0), id, place.getLong("position", 0))
    }

    /** Saves [queue], or forgets the last one when there's nothing queued. */
    fun write(queue: SavedQueue?) {
        synchronized(this) {
            kept = queue
            loaded = true
        }
        queue?.let { writePlace(it.index, it.tracks.getOrNull(it.index)?.id, it.positionMs) }
        scope.launch(writer) {
            runCatching {
                if (queue == null) {
                    file.delete()
                } else {
                    // Written aside first, so being stopped half way can't lose the last one.
                    val temp = File(file.path + ".tmp")
                    temp.writeText(encodeQueue(queue))
                    temp.renameTo(file)
                }
            }
        }
    }

    /** Saves where the queue is: song [id] at [index], [positionMs] in. */
    fun writePlace(index: Int, id: String?, positionMs: Long) {
        place.edit().putInt("index", index).putString("song", id).putLong("position", positionMs).apply()
    }
}
