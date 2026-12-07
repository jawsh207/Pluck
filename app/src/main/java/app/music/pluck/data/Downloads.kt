package app.music.pluck.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.music.pluck.PluckApplication
import app.music.pluck.extract.MusicSource
import app.music.pluck.extract.PlayableAudio
import app.music.pluck.extract.SourceException
import app.music.pluck.extract.Track
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request

/** How much of a song is fetched per request: YouTube's servers refuse or slow whole-file requests. */
private const val PIECE = 1L shl 20

/** Where a song stands in the download queue. */
enum class DownloadState { Queued, Downloading, Done, Failed }

/**
 * A song kept (or being kept) on the phone for offline listening: its details for the lists, its
 * [file] once done, its type, how loud it is (for volume levelling) and how far along it is.
 */
data class Download(
    val track: Track,
    val state: DownloadState,
    val file: String? = null,
    val mimeType: String? = null,
    val loudnessDb: Float? = null,
    val progress: Float = 0f,
)

/**
 * Songs downloaded for offline listening, kept in the app's own files (`downloads/`), with an
 * index of them (`downloads/index.json`). [enqueue] adds songs and starts a background job
 * ([DownloadWorker], which waits for a connection); each song's best audio file is fetched in
 * pieces, the way YouTube's servers require, to a side file that's renamed when complete. The
 * player plays a downloaded song from its file, without asking YouTube. If the job is stopped
 * (the phone restarting, say), the rest are fetched next time.
 */
class Downloads(private val context: Context, private val client: OkHttpClient) {
    private val dir = File(context.filesDir, "downloads")
    private val index = File(dir, "index.json")
    private val state = MutableStateFlow(read())

    /** Every song in the downloads, by video id, updating as they change. */
    val all: StateFlow<Map<String, Download>> = state.asStateFlow()

    /** The finished download for [videoId] as something the player can play, or null. */
    fun playable(videoId: String): PlayableAudio? {
        val download = state.value[videoId]?.takeIf { it.state == DownloadState.Done } ?: return null
        val file = download.file?.let(::File)?.takeIf { it.exists() } ?: return null
        return PlayableAudio(android.net.Uri.fromFile(file).toString(), download.mimeType, null, download.loudnessDb)
    }

    /** Adds [tracks] (those not already there) to the downloads and starts fetching them. */
    fun enqueue(tracks: List<Track>) {
        state.update { now ->
            now + tracks.filter { now[it.id]?.state != DownloadState.Done }.associate { it.id to Download(it, DownloadState.Queued) }
        }
        save()
        val work = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("downloads", ExistingWorkPolicy.KEEP, work)
    }

    /** Takes a song out of the downloads, deleting its file. */
    fun remove(videoId: String) {
        state.value[videoId]?.file?.let { File(it).delete() }
        state.update { it - videoId }
        save()
    }

    /** Fetches every queued song (and retries failed ones), one at a time. Run by [DownloadWorker]. */
    suspend fun runQueue(source: MusicSource) {
        while (true) {
            val next = state.value.values.firstOrNull { it.state == DownloadState.Queued || it.state == DownloadState.Downloading }
                ?: return
            val id = next.track.id
            set(id) { it.copy(state = DownloadState.Downloading, progress = 0f) }
            try {
                val audio = source.audio(id, saveData = false).let { found ->
                    found.copy(loudnessDb = runCatching { source.loudness(id) }.getOrNull())
                }
                val file = withContext(Dispatchers.IO) { fetch(id, audio) }
                set(id) { it.copy(state = DownloadState.Done, file = file.path, mimeType = audio.mimeType, loudnessDb = audio.loudnessDb, progress = 1f) }
            } catch (e: SourceException.Offline) {
                // Waits for the connection to come back; the job is started again then.
                set(id) { it.copy(state = DownloadState.Queued) }
                throw e
            } catch (_: Exception) {
                set(id) { it.copy(state = DownloadState.Failed) }
            }
        }
    }

    /** Fetches [audio] for [videoId] in pieces to its file, reporting progress. */
    private fun fetch(videoId: String, audio: PlayableAudio): File {
        dir.mkdirs()
        val ext = if (audio.mimeType.orEmpty().contains("webm")) "webm" else "m4a"
        val target = File(dir, "$videoId.$ext")
        val part = File(dir, "$videoId.$ext.part")
        // YouTube's addresses say how long the file is ("clen"); otherwise the first reply does.
        var length = android.net.Uri.parse(audio.url).getQueryParameter("clen")?.toLongOrNull() ?: -1L
        part.outputStream().use { out ->
            var at = 0L
            while (length < 0 || at < length) {
                val end = at + PIECE - 1
                val request = Request.Builder().url(audio.url).header("Range", "bytes=$at-$end").build()
                val got = client.newCall(request).execute().use { reply ->
                    if (!reply.isSuccessful) throw IOException("HTTP ${reply.code}")
                    if (length < 0) {
                        length = reply.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                            ?: reply.body.contentLength().takeIf { reply.code == 200 } ?: -1
                    }
                    val bytes = reply.body.bytes()
                    out.write(bytes)
                    at += bytes.size
                    // A server that ignores the range sends the whole file at once.
                    if (reply.code == 200) length = at
                    bytes.size
                }
                if (got == 0) break
                if (length > 0) set(videoId) { it.copy(progress = (at.toFloat() / length).coerceIn(0f, 1f)) }
                if (length < 0) break
            }
        }
        if (!part.renameTo(target)) throw IOException("Couldn't save the download")
        return target
    }

    /** Changes one entry and saves the index. */
    private fun set(videoId: String, change: (Download) -> Download) {
        state.update { now -> now[videoId]?.let { now + (videoId to change(it)) } ?: now }
        save()
    }

    /** Writes the index, via a side file so it's never half written. */
    @Synchronized
    private fun save() {
        runCatching {
            dir.mkdirs()
            val temp = File(dir, "index.json.tmp")
            temp.writeText(encodeDownloads(state.value.values.toList()))
            temp.renameTo(index)
        }
    }

    /** Reads the index; a download in progress when the app stopped is queued again. */
    private fun read(): Map<String, Download> = runCatching {
        decodeDownloads(index.readText()).associateBy { it.track.id }.mapValues { (_, d) ->
            if (d.state == DownloadState.Downloading) d.copy(state = DownloadState.Queued) else d
        }
    }.getOrDefault(emptyMap())
}

/** The background job that fetches queued downloads (see [Downloads]); it runs when there's a connection. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as PluckApplication
        return try {
            app.downloads.runQueue(app.source)
            Result.success()
        } catch (_: SourceException.Offline) {
            Result.retry()
        }
    }
}

/** [downloads] as JSON text, for the index. */
fun encodeDownloads(downloads: List<Download>): String = buildJsonArray {
    downloads.forEach { d ->
        add(
            buildJsonObject {
                put("id", d.track.id)
                put("title", d.track.title)
                put("artist", d.track.artist)
                put("artistUrl", d.track.artistUrl)
                put("artworkUrl", d.track.artworkUrl)
                put("durationSeconds", d.track.durationSeconds)
                put("state", d.state.name)
                put("file", d.file)
                put("mimeType", d.mimeType)
                d.loudnessDb?.let { put("loudnessDb", it) }
            },
        )
    }
}.toString()

/** An index written by [encodeDownloads]; entries it can't read are skipped. */
fun decodeDownloads(text: String): List<Download> = Json.parseToJsonElement(text).jsonArray.mapNotNull { element ->
    runCatching {
        val o: JsonObject = element.jsonObject
        fun s(key: String) = (o[key] as? JsonPrimitive)?.contentOrNull
        val id = s("id") ?: error("no id")
        Download(
            track = SongFields(id, s("title").orEmpty(), s("artist").orEmpty(), s("artistUrl"), s("artworkUrl"), (o["durationSeconds"] as? JsonPrimitive)?.longOrNull ?: -1).toTrack(),
            state = DownloadState.entries.firstOrNull { it.name == s("state") } ?: DownloadState.Queued,
            file = s("file"),
            mimeType = s("mimeType"),
            loudnessDb = (o["loudnessDb"] as? JsonPrimitive)?.floatOrNull,
            progress = if (s("state") == DownloadState.Done.name) 1f else 0f,
        )
    }.getOrNull()
}
