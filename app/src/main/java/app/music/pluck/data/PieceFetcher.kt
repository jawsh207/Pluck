package app.music.pluck.data

import app.music.pluck.extract.SourceException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** How much of a song is fetched per request: YouTube's servers refuse or slow whole-file requests. */
internal const val PIECE = 1L shl 20

/** How many times a file is started again from the beginning because its fresh address was for a different one. */
private const val MOST_RESTARTS = 2

/** A download YouTube refused, or that came out incomplete; trying again at once wouldn't help. */
class DownloadFailed(message: String) : Exception(message)

/**
 * Fetches the file at [address] into [part], a piece at a time, telling [progress] how far along it
 * is (0 to 1). YouTube often stops accepting an address after the first megabyte or so; when it does,
 * [renew] finds the song's address again and the rest is fetched from there (from the start, if
 * it's now a different file).
 *
 * Returns false if [wanted] says the song isn't wanted any more. Throws [SourceException.Offline]
 * if the connection drops, [SourceException.Blocked] if YouTube asks to slow down, and
 * [DownloadFailed] if YouTube refuses the same piece twice, keeps giving a different file
 * ([MOST_RESTARTS]), or the file comes out short, so half a
 * song is never taken for a whole one. Blocks while fetching.
 */
suspend fun fetchInPieces(
    client: OkHttpClient,
    address: String,
    part: File,
    renew: suspend () -> String,
    wanted: () -> Boolean,
    progress: (Float) -> Unit,
): Boolean {
    var url = address
    // YouTube's addresses say how long the file is ("clen"); otherwise the replies do.
    var length = lengthIn(url)
    var at = 0L
    var renewedAt = -1L
    var restarts = 0
    FileOutputStream(part).use { out ->
        while (length < 0 || at < length) {
            currentCoroutineContext().ensureActive()
            if (!wanted()) return false
            val piece = network { ask(client, url, at) }
            when {
                piece.code == 403 || piece.code == 410 -> {
                    // Refused even at a fresh address, with nothing fetched since.
                    if (renewedAt == at) throw DownloadFailed("HTTP ${piece.code}")
                    val fresh = renew()
                    if (!sameAudio(url, fresh)) {
                        if (at > 0 && ++restarts > MOST_RESTARTS) throw DownloadFailed("A different file each time")
                        out.channel.truncate(0)
                        at = 0
                        length = lengthIn(fresh)
                    }
                    renewedAt = at
                    url = fresh
                }
                piece.code == 429 -> throw SourceException.Blocked(IOException("HTTP 429"))
                // Past the end of a file whose length was never given.
                piece.code == 416 && length < 0 && at > 0 -> length = at
                piece.code !in 200..299 -> throw DownloadFailed("HTTP ${piece.code}")
                // A server that ignores the range sends the whole file at once.
                piece.code == 200 -> {
                    out.channel.truncate(0)
                    out.write(piece.bytes)
                    at = piece.bytes.size.toLong()
                    if (length < 0) length = at
                    if (at < length) throw DownloadFailed("Only $at of $length bytes came")
                }
                else -> {
                    out.write(piece.bytes)
                    at += piece.bytes.size
                    if (length < 0) length = piece.total
                    // Still no length: a short piece is the last one.
                    if (length < 0 && piece.bytes.size < PIECE) length = at
                    if (piece.bytes.isEmpty() && at < length) throw DownloadFailed("Only $at of $length bytes came")
                }
            }
            if (length > 0) progress((at.toFloat() / length).coerceIn(0f, 1f))
        }
    }
    if (at == 0L) throw DownloadFailed("The file is empty")
    return true
}

/** One reply: its status, what it held, and the whole file's length if it says (-1 if not). */
private class Piece(val code: Int, val bytes: ByteArray, val total: Long)

/** Asks for the piece of the file at [url] that starts at [at]. */
private fun ask(client: OkHttpClient, url: String, at: Long): Piece {
    val request = Request.Builder().url(url).header("Range", "bytes=$at-${at + PIECE - 1}").build()
    return client.newCall(request).execute().use { reply ->
        val total = reply.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: -1
        Piece(reply.code, if (reply.isSuccessful) reply.body.bytes() else ByteArray(0), total)
    }
}

/** Runs [request], telling a dropped connection from trouble writing the file. */
private inline fun <T> network(request: () -> T): T = try {
    request()
} catch (e: IOException) {
    throw SourceException.Offline(e)
}

/** The file length in a YouTube address, or -1. */
private fun lengthIn(url: String): Long = url.toHttpUrlOrNull()?.queryParameter("clen")?.toLongOrNull() ?: -1

/** Whether two addresses are for the same bytes: the same format, version and length. */
private fun sameAudio(a: String, b: String): Boolean {
    val one = a.toHttpUrlOrNull() ?: return false
    val other = b.toHttpUrlOrNull() ?: return false
    return one.queryParameter("clen") != null && listOf("clen", "itag", "xtags").all { one.queryParameter(it) == other.queryParameter(it) }
}
