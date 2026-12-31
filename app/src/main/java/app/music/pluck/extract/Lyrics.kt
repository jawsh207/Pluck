package app.music.pluck.extract

import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** One line of synced lyrics: when it starts, in milliseconds into the song, and its words. */
data class LyricLine(val timeMs: Long, val text: String)

/**
 * A song's lyrics: [lines] timed to the song when they're synced (empty otherwise), and [plain]
 * text when only that is known.
 */
data class Lyrics(val lines: List<LyricLine>, val plain: String?) {
    /** Whether the lines are timed, so the screen can follow along. */
    val synced: Boolean get() = lines.isNotEmpty()
}

/**
 * Lyrics from LRCLIB (lrclib.net), a free, open collection of lyrics with timings, which needs
 * no account or key. Looked up by title, artist and length (which tells versions apart); if that
 * finds nothing, a search by title and artist takes the version closest in length ([bestLyrics]). Null when there are none.
 */
class LyricsSource(private val client: OkHttpClient) {
    /**
     * The lyrics for a song, or null if LRCLIB has none. Throws [SourceException.Offline] without a
     * connection, and [LyricsUnavailable] if LRCLIB can't answer just now.
     */
    suspend fun lyrics(title: String, artist: String, durationSeconds: Long): Lyrics? = withContext(Dispatchers.IO) {
        try {
            val name = cleanTitle(title)
            val exact = if (durationSeconds > 0) {
                get(
                    "https://lrclib.net/api/get".toHttpUrl().newBuilder()
                        .addQueryParameter("track_name", name)
                        .addQueryParameter("artist_name", artist)
                        .addQueryParameter("duration", durationSeconds.toString())
                        .build().toString(),
                )?.let { Json.parseToJsonElement(it) as? JsonObject }?.let(::lyricsOf)
            } else {
                null
            }
            if (exact?.synced == true) return@withContext exact
            // None, or only words: another entry for the same version may have timings.
            val searched = try {
                get(
                    "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                        .addQueryParameter("track_name", name)
                        .addQueryParameter("artist_name", artist)
                        .build().toString(),
                )?.let { text -> (Json.parseToJsonElement(text) as? JsonArray)?.let { bestLyrics(it, durationSeconds) } }
            } catch (e: Exception) {
                if (exact == null || e is CancellationException) throw e
                null
            }
            searched?.takeIf { it.synced } ?: exact ?: searched
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw SourceException.Offline(e)
        } catch (e: LyricsUnavailable) {
            throw e
        } catch (_: RuntimeException) {
            null
        }
    }

    /** The body of a GET to [url], or null for "not found". Any other refusal is [LyricsUnavailable]. */
    private fun get(url: String): String? =
        client.newCall(Request.Builder().url(url).header("User-Agent", "Pluck (https://github.com/jawsh207/Pluck)").build()).execute().use { reply ->
            when {
                reply.isSuccessful -> reply.body.string()
                reply.code == 404 || reply.code == 400 -> null
                else -> throw LyricsUnavailable("LRCLIB answered HTTP ${reply.code}")
            }
        }
}

/** LRCLIB can't answer just now (it's down, or asks to slow down), which isn't the same as having no lyrics. */
class LyricsUnavailable(message: String) : Exception(message)

/** An LRCLIB entry as [Lyrics], or null if it has neither synced nor plain lyrics. */
internal fun lyricsOf(entry: JsonObject): Lyrics? {
    val synced = entry["syncedLyrics"].str()?.let(::parseLrc).orEmpty()
    val plain = entry["plainLyrics"].str()?.takeIf { it.isNotBlank() }
    if (synced.isEmpty() && plain == null) return null
    return Lyrics(synced, plain)
}

/** How far apart in length, in seconds, two versions can be for one's timings to fit the other. */
private const val SAME_VERSION_SECONDS = 3.0

/**
 * The lyrics to show from LRCLIB's search results for a song [durationSeconds] long (not positive
 * when unknown): timed ones if there's a version of the same length, otherwise the words of the
 * version closest in length, without its timings, since they'd drift from the song.
 */
internal fun bestLyrics(results: JsonArray, durationSeconds: Long): Lyrics? {
    val found = results.mapNotNull { entry ->
        val o = entry as? JsonObject ?: return@mapNotNull null
        val length = (o["duration"] as? JsonPrimitive)?.content?.toDoubleOrNull()
        lyricsOf(o)?.let { it to if (length == null) Double.MAX_VALUE else abs(length - durationSeconds) }
    }
    if (durationSeconds <= 0) return found.firstOrNull()?.first
    found.filter { (lyrics, off) -> lyrics.synced && off <= SAME_VERSION_SECONDS }.minByOrNull { it.second }?.let { return it.first }
    val (lyrics, off) = found.minByOrNull { it.second } ?: return null
    if (off <= SAME_VERSION_SECONDS) return lyrics
    return Lyrics(emptyList(), lyrics.plain ?: lyrics.lines.joinToString("\n") { it.text })
}

private val LRC_TIME = Regex("""\[(\d+):(\d+)(?:[.:](\d+))?]""")

/**
 * Lines of LRC text ("[01:02.34] words") as timed [LyricLine]s, in order. A line with several
 * times gives one entry for each; lines without a time (or the [ar:]-style tags) are skipped.
 */
fun parseLrc(text: String): List<LyricLine> = text.lineSequence().flatMap { raw ->
    val times = LRC_TIME.findAll(raw).toList()
    if (times.isEmpty()) return@flatMap emptySequence()
    val words = raw.substring(times.last().range.last + 1).trim()
    times.asSequence().map { match ->
        val (minutes, seconds, fraction) = match.destructured
        val ms = when (fraction.length) {
            0 -> 0L
            1 -> fraction.toLong() * 100
            2 -> fraction.toLong() * 10
            else -> fraction.take(3).toLong()
        }
        LyricLine(minutes.toLong() * 60_000 + seconds.toLong() * 1000 + ms, words)
    }
}.sortedBy { it.timeMs }.toList()

/** The index of the line playing at [positionMs], or -1 before the first. */
fun lineAt(lines: List<LyricLine>, positionMs: Long): Int = lines.indexOfLast { it.timeMs <= positionMs }

/**
 * A title without the parts YouTube adds that lyrics sites don't have: "(Official Video)",
 * "[Lyrics]", "(Remastered 2009)" and the like.
 */
fun cleanTitle(title: String): String =
    title.replace(Regex("""\s*[(\[][^)\]]*(official|video|lyric|audio|remaster|visualizer|hd|4k)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "").trim()
        .ifEmpty { title }
