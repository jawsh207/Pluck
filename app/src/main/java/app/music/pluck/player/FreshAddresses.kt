package app.music.pluck.player

import java.util.concurrent.ConcurrentHashMap
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

/** How soon the same file may be looked up again after a refusal. */
private const val REFRESH_GAP_MS = 20_000L

/**
 * Swaps in a fresh address when YouTube refuses one part way through a song, so the song carries
 * on without a gap. YouTube's audio addresses sometimes stop being accepted after about the first
 * megabyte (about a minute of music), answering 403; a newly looked-up address for the same file
 * works. The player reads ahead by most of a minute, so when a request is refused this looks the
 * song up again at once, checks it's the same file (format and length), and repeats the request
 * at the new address, while what's already loaded keeps playing. Later requests for that file go
 * to the new address straight away.
 *
 * [remember] is told each song's address as it's found; [lookUp] finds a song's address afresh
 * (blocking; it's called on a loading thread), or returns null; [note] writes to the playback log.
 */
class FreshAddresses(
    private val lookUp: (videoId: String) -> String?,
    private val note: (String) -> Unit,
) : Interceptor {
    /** The song each file belongs to, by [fileOf]. */
    private val songs = ConcurrentHashMap<String, String>()

    /** The newest address for each file, by [fileOf] of its first address. */
    private val newest = ConcurrentHashMap<String, HttpUrl>()

    /** When each file was last looked up again. */
    private val refreshedAt = ConcurrentHashMap<String, Long>()

    /** Notes that [url] is the address found for [videoId]. */
    fun remember(videoId: String, url: String) {
        val address = url.toHttpUrlOrNull() ?: return
        val file = fileOf(address) ?: return
        if (songs.size > 500) songs.clear()
        songs[file] = videoId
        // A newly found address replaces any earlier swap for the same file.
        newest.remove(file)
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val file = fileOf(original.url) ?: return chain.proceed(original)
        val address = newest[file] ?: original.url
        val response = chain.proceed(if (address == original.url) original else original.newBuilder().url(address).build())
        if (response.code != 403) return response
        val fresh = refresh(file, address) ?: return response
        response.close()
        note("Swapped in a fresh address for ${songs[file]} and carried on")
        return chain.proceed(original.newBuilder().url(fresh).build())
    }

    /**
     * A new address for [file] after [refused] was turned down: one another request already found,
     * or a new lookup. Null if the song isn't known, it was looked up too recently, or the new
     * address isn't the same file.
     */
    @Synchronized
    private fun refresh(file: String, refused: HttpUrl): HttpUrl? {
        newest[file]?.takeIf { it != refused }?.let { return it }
        val videoId = songs[file] ?: return null
        val now = System.currentTimeMillis()
        if (now - (refreshedAt[file] ?: 0) < REFRESH_GAP_MS) return null
        refreshedAt[file] = now
        val fresh = runCatching { lookUp(videoId) }.getOrNull()?.toHttpUrlOrNull() ?: return null
        if (!sameFile(refused, fresh)) {
            note("The fresh address for $videoId is a different file, so it's reloaded instead")
            return null
        }
        newest[file] = fresh
        return fresh
    }
}

/**
 * Which file a YouTube audio address is for (its "id", "itag" and "clen"), or null for other
 * addresses or ones without them.
 */
fun fileOf(url: HttpUrl): String? {
    if (!url.encodedPath.endsWith("/videoplayback")) return null
    val id = url.queryParameter("id") ?: return null
    val itag = url.queryParameter("itag") ?: return null
    return "$id:$itag:${url.queryParameter("clen").orEmpty()}"
}

/** Whether two addresses serve the same bytes: the same format and length. */
fun sameFile(a: HttpUrl, b: HttpUrl): Boolean {
    val length = a.queryParameter("clen")
    return a.queryParameter("itag") == b.queryParameter("itag") && length != null && length == b.queryParameter("clen") &&
        a.queryParameter("xtags").orEmpty() == b.queryParameter("xtags").orEmpty()
}
