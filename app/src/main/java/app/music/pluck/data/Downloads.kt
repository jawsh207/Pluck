package app.music.pluck.data

import android.content.Context
import androidx.work.BackoffPolicy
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
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
 * pieces, the way YouTube's servers require ([fetchInPieces]), to a side file that's renamed when complete. The
 * player plays a downloaded song from its file, without asking YouTube. If the job is stopped
 * (the phone restarting, say), the rest are fetched next time.
 */
class Downloads(private val context: Context, private val client: OkHttpClient, private val scope: CoroutineScope) {
    private val dir = File(context.filesDir, "downloads")
    private val index = File(dir, "index.json")

    /** Whether the index was there and could be read. */
    private var indexRead = false
    private val state = MutableStateFlow(read())

    /** Held while songs are fetched, so a job being stopped and the next one never overlap. */
    private val running = Mutex()

    init {
        // Files left behind by a song taken out as it downloaded, or a stopped job. Not if the index
        // couldn't be read, since every download would look left behind.
        if (indexRead) scope.launch(Dispatchers.IO) { running.withLock { sweep() } }
    }

    /** Every song in the downloads, by video id, updating as they change. */
    val all: StateFlow<Map<String, Download>> = state.asStateFlow()

    /** The finished download for [videoId] as something the player can play, or null. */
    fun playable(videoId: String): PlayableAudio? {
        val download = state.value[videoId]?.takeIf { it.state == DownloadState.Done } ?: return null
        val file = download.file?.let(::File)?.takeIf { it.exists() } ?: return null
        return PlayableAudio(android.net.Uri.fromFile(file).toString(), download.mimeType, null, download.loudnessDb)
    }

    /** Where each song stands, by video id; unlike [all], it doesn't change as a song's progress does. */
    val states: Flow<Map<String, DownloadState>> = state.map { all -> all.mapValues { it.value.state } }.distinctUntilChanged()

    /** Adds [tracks] (those not already there, and failed ones again) to the downloads and starts fetching them. */
    fun enqueue(tracks: List<Track>) {
        state.update { now ->
            now + tracks.filter { now[it.id] == null || now[it.id]?.state == DownloadState.Failed }.associate { it.id to Download(it, DownloadState.Queued) }
        }
        scope.launch(Dispatchers.IO) { save() }
        val work = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 1, TimeUnit.MINUTES)
            .build()
        // After a job that's already going, which may be just finishing and miss these songs.
        WorkManager.getInstance(context).enqueueUniqueWork("downloads", ExistingWorkPolicy.APPEND_OR_REPLACE, work)
    }

    /** Takes a song out of the downloads, deleting its file. */
    fun remove(videoId: String) {
        val file = state.value[videoId]?.file
        state.update { it - videoId }
        scope.launch(Dispatchers.IO) {
            file?.let { File(it).delete() }
            save()
        }
    }

    /**
     * Fetches every queued song, one at a time. Run by [DownloadWorker]. If the connection drops,
     * YouTube is blocking, or Android stops the job, the song goes back in the queue for the next
     * run; only one that can't be fetched counts as failed.
     */
    suspend fun runQueue(source: MusicSource) = running.withLock {
        while (true) {
            val next = state.value.values.firstOrNull { it.state == DownloadState.Queued || it.state == DownloadState.Downloading }
                ?: return@withLock
            val id = next.track.id
            set(id) { it.copy(state = DownloadState.Downloading, progress = 0f) }
            try {
                val audio = source.audio(id, saveData = false)
                val loudness = try {
                    source.loudness(id)
                } catch (_: SourceException) {
                    null
                }
                val file = withContext(Dispatchers.IO) { fetch(id, audio, source) } ?: continue
                set(id) { it.copy(state = DownloadState.Done, file = file.path, mimeType = audio.mimeType, loudnessDb = loudness, progress = 1f) }
                // Taken out of the downloads just as it finished.
                if (id !in state.value) file.delete()
            } catch (e: Exception) {
                val later = e is CancellationException || e is SourceException.Offline || e is SourceException.Blocked
                set(id) { it.copy(state = if (later) DownloadState.Queued else DownloadState.Failed, progress = 0f) }
                if (later) throw e
            }
        }
    }

    /** Fetches [audio] for [videoId] to its file ([fetchInPieces]), or returns null if it was taken out of the downloads meanwhile. */
    private suspend fun fetch(videoId: String, audio: PlayableAudio, source: MusicSource): File? {
        dir.mkdirs()
        val ext = if (audio.mimeType.orEmpty().contains("webm")) "webm" else "m4a"
        val target = File(dir, "$videoId.$ext")
        val part = File(dir, "$videoId.$ext.part")
        try {
            val whole = fetchInPieces(
                client = client,
                address = audio.url,
                part = part,
                renew = { source.audio(videoId, saveData = false).url },
                wanted = { videoId in state.value },
                progress = { far -> change(videoId) { it.copy(progress = far) } },
            )
            if (!whole) return null
            if (!part.renameTo(target)) throw IOException("Couldn't save the download")
            return target
        } finally {
            part.delete()
        }
    }

    /** Changes one entry, without saving the index. */
    private fun change(videoId: String, how: (Download) -> Download) =
        state.update { now -> now[videoId]?.let { now + (videoId to how(it)) } ?: now }

    /** Changes one entry and saves the index. Called off the main thread. */
    private fun set(videoId: String, how: (Download) -> Download) {
        change(videoId, how)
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

    /** Deletes files of songs that aren't in the downloads, and pieces of unfinished ones. */
    private fun sweep() {
        dir.listFiles()?.forEach { file ->
            if (file.name.startsWith(index.name)) return@forEach
            if (file.name.endsWith(".part") || file.name.substringBefore('.') !in state.value) file.delete()
        }
    }

    /** Reads the index; a download in progress when the app stopped is queued again. */
    private fun read(): Map<String, Download> = runCatching {
        decodeDownloads(index.readText()).also { indexRead = true }.associateBy { it.track.id }.mapValues { (_, d) ->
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
        } catch (_: SourceException) {
            // No connection, or YouTube is blocking for now.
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
