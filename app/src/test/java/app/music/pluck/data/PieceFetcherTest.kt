package app.music.pluck.data

import app.music.pluck.extract.SourceException
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Downloads against a pretend YouTube, with nothing sent over the network. */
class PieceFetcherTest {
    private val song = ByteArray((PIECE * 2 + 500).toInt()) { (it % 251).toByte() }
    private val part = File.createTempFile("song", ".part").apply { deleteOnExit() }

    private fun address(name: String, length: Int? = song.size) =
        "https://a.googlevideo.com/videoplayback?itag=251&name=$name" + (length?.let { "&clen=$it" } ?: "")

    private fun reply(request: Request, code: Int, bytes: ByteArray = ByteArray(0), range: String? = null) =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("-").body(bytes.toResponseBody())
            .apply { range?.let { header("Content-Range", it) } }.build()

    /** The piece of the song asked for. */
    private fun piece(request: Request): Response {
        val from = start(request)
        val until = minOf(from + PIECE, song.size.toLong())
        return reply(request, 206, song.copyOfRange(from.toInt(), until.toInt()))
    }

    private fun start(request: Request) = request.header("Range")!!.removePrefix("bytes=").substringBefore('-').toLong()

    private fun fetch(url: String = address("first"), renew: () -> String = { error("not asked") }, wanted: () -> Boolean = { true }, answer: (Request) -> Response): Boolean {
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { answer(it.request()) }).build()
        return runBlocking { fetchInPieces(client, url, part, { renew() }, wanted) {} }
    }

    @Test fun fetchesEveryPiece() {
        assertTrue(fetch(answer = ::piece))
        assertArrayEquals(song, part.readBytes())
    }

    @Test fun findsTheEndWhenTheLengthIsntGiven() {
        assertTrue(fetch(address("first", length = null), answer = ::piece))
        assertArrayEquals(song, part.readBytes())
    }

    @Test fun carriesOnFromAFreshAddress() {
        val whole = fetch(renew = { address("fresh") }) { request ->
            if (request.url.queryParameter("name") == "first" && start(request) > 0) reply(request, 403) else piece(request)
        }
        assertTrue(whole)
        assertArrayEquals(song, part.readBytes())
    }

    @Test fun aRefusalAtTheFreshAddressFails() {
        assertThrows(DownloadFailed::class.java) { fetch(renew = { address("fresh") }) { reply(it, 403) } }
    }

    @Test fun aFileThatKeepsStartingAgainFails() {
        var asked = 0
        assertThrows(DownloadFailed::class.java) {
            // No length in the address, so a fresh one can't be known to be the same file.
            fetch(address("first", length = null), renew = { address("fresh", length = null) }) {
                check(++asked < 50) { "Never stops" }
                if (start(it) > 0) reply(it, 403) else piece(it)
            }
        }
    }

    @Test fun aSongCutShortFails() {
        assertThrows(DownloadFailed::class.java) { fetch { if (start(it) == 0L) piece(it) else reply(it, 206) } }
        assertThrows(DownloadFailed::class.java) { fetch { reply(it, 200, song.copyOf(1000)) } }
    }

    @Test fun aDroppedConnectionIsntAFailure() {
        assertThrows(SourceException.Offline::class.java) { fetch { throw IOException("gone") } }
        assertThrows(SourceException.Blocked::class.java) { fetch { reply(it, 429) } }
    }

    @Test fun stopsWhenNoLongerWanted() {
        var asked = 0
        assertFalse(fetch(wanted = { asked == 0 }) { asked++; piece(it) })
        assertTrue(asked == 1)
    }

    @Test fun takesTheWholeFileAtOnce() {
        assertTrue(fetch { reply(it, 200, song) })
        assertArrayEquals(song, part.readBytes())
    }
}
