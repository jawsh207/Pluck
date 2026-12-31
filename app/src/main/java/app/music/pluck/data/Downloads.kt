package app.music.pluck.data

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import app.music.pluck.R
import app.music.pluck.extract.MusicSource
import app.music.pluck.extract.PlayableAudio
import app.music.pluck.extract.SourceException
import app.music.pluck.extract.Track
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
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

/** How many times a song is put off by a dropped connection or a block before it counts as failed. */
private const val MOST_TRIES = 5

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

/** The [DownloadJob]'s number, in a list of its own. */
private const val JOB = 1

/** Roughly how big a song is, for Android to plan the transfer by. */
private const val SONG_BYTES = 4L * 1024 * 1024

/**
 * Songs downloaded for offline listening, kept in the app's own files (`downloads/`), with an
 * index of them (`downloads/index.json`). [enqueue] adds songs and starts a background job
 * ([DownloadJob], which waits for a connection, or for Wi-Fi if [wifiOnly] says so); each song's
 * best audio file is fetched in pieces, the way YouTube's servers require ([fetchInPieces]), to a
 * side file that's renamed when complete. The player plays a downloaded song from its file,
 * without asking YouTube. If the job is stopped (the phone restarting, say), the rest are fetched
 * next time.
 *
 * The index can be long, so it's only written whole when songs are added or taken out. How each
 * song went is added to the end of a second file (`changes.jsonl`), and the two are put together
 * when the app starts. If the index can't be read, it's set aside and made again from the songs'
 * files, with what the library ([known]) says they are.
 */
class Downloads(
    private val context: Context,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
    private val wifiOnly: () -> Boolean,
    private val known: suspend (videoId: String) -> Track?,
) {
    private val dir = File(context.filesDir, "downloads")
    private val index = File(dir, "index.json")
    private val changes = File(dir, "changes.jsonl")

    /** Whether the index was there and could be read, or was damaged and made again from the files. */
    private var indexRead = false
    private var remade = false
    private val state = MutableStateFlow(read())

    /** How many times each song has been put off by a dropped connection or a block, since the app started. */
    private val putOff = ConcurrentHashMap<String, Int>()

    /** Held while songs are fetched, so a job being stopped and the next one never overlap. */
    private val running = Mutex()

    /** Whether something is already waiting to [follow] the run that's going. */
    private val following = AtomicBoolean(false)

    private val paused = MutableStateFlow(false)

    /** Whether the user stopped the downloads from Android's own controls. They wait for [resume]. */
    val stopped: StateFlow<Boolean> = paused.asStateFlow()

    private val scheduler get() = context.getSystemService(JobScheduler::class.java).forNamespace("downloads")

    init {
        scope.launch(Dispatchers.IO) {
            if (remade) nameRemade()
            // Files left behind by a song taken out as it downloaded, or a stopped job. Not without an
            // index that could be read, since every download would look left behind.
            if (indexRead) running.withLock { sweep() }
            if (changes.exists() || remade) save()
            // Stopping them there closes the app at once, so this is where it finds out.
            if (waiting() > 0 && scheduler.getPendingJobReason(JOB) == JobScheduler.PENDING_JOB_REASON_USER) paused.value = true
        }
    }

    /** Puts names to the songs of an index made again from their files. */
    private suspend fun nameRemade() {
        state.value.values.filter { it.track.title.isEmpty() }.forEach { nameless ->
            val id = nameless.track.id
            val track = known(id) ?: nameless.track.copy(title = context.getString(R.string.downloaded_song))
            change(id) { it.copy(track = track) }
        }
    }

    /** The user stopped the downloads from Android's own controls. */
    fun stoppedByUser() {
        paused.value = true
    }

    /** Carries on with downloads the user had stopped. */
    fun resume() {
        paused.value = false
        scope.launch(Dispatchers.IO) { if (waiting() > 0) start() }
    }

    /** Asks for songs left waiting with nothing to fetch them (the phone restarted, say), now that the app is on screen. */
    fun resumeOnScreen() {
        scope.launch(Dispatchers.IO) {
            if (waiting() > 0 && !paused.value && scheduler.getPendingJob(JOB) == null && scheduler.getPendingJobReason(JOB) != JobScheduler.PENDING_JOB_REASON_USER) start()
        }
    }

    /** Whether what the waiting songs are waiting for is Wi-Fi. */
    fun waitingForWifi(): Boolean = wifiOnly() && context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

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

    /**
     * Adds [tracks] (those not already there, and failed ones again) to the downloads and starts
     * fetching them, at once even if the job was waiting to try again.
     */
    fun enqueue(tracks: List<Track>) {
        tracks.forEach { putOff.remove(it.id) }
        paused.value = false
        state.update { now ->
            now + tracks.filter { now[it.id] == null || now[it.id]?.state == DownloadState.Failed }.associate { it.id to Download(it, DownloadState.Queued) }
        }
        scope.launch(Dispatchers.IO) {
            save()
            follow()
        }
    }

    /** Starts a job for the waiting songs: at once, or after the run that's going, if it leaves any (it takes new ones too). */
    private suspend fun follow() {
        if (!following.compareAndSet(false, true)) return
        running.withLock { following.set(false) }
        if (waiting() > 0) start()
    }

    /** Asks for the waiting songs again on the connections allowed now, after the setting changes. */
    fun connectionChoiceChanged() {
        scope.launch(Dispatchers.IO) { if (waiting() > 0 && !paused.value) start() }
    }

    /**
     * Asks Android to run a [DownloadJob] once there's a connection, in place of any asked for
     * before; or, when the app isn't on screen and it won't, a [DownloadWorker].
     */
    private fun start() {
        val work = WorkManager.getInstance(context)
        val asked = runCatching {
            scheduler.schedule(
                JobInfo.Builder(JOB, ComponentName(context, DownloadJob::class.java))
                    .setUserInitiated(true)
                    .setRequiredNetworkType(if (wifiOnly()) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
                    .setEstimatedNetworkBytes(waiting() * SONG_BYTES, JobInfo.NETWORK_BYTES_UNKNOWN.toLong())
                    .setBackoffCriteria(60_000, JobInfo.BACKOFF_POLICY_LINEAR)
                    .build(),
            ) == JobScheduler.RESULT_SUCCESS
        }.onFailure { Log.i("PluckDownloads", "Android won't start the transfer now", it) }.getOrDefault(false)
        Log.i("PluckDownloads", if (asked) "Asked for a transfer of ${waiting()} songs" else "Asked for an ordinary job instead")
        if (asked) {
            work.cancelUniqueWork("downloads")
            return
        }
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly()) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 1, TimeUnit.MINUTES)
            .build()
        work.enqueueUniqueWork("downloads", ExistingWorkPolicy.REPLACE, request)
    }

    /** How many songs are waiting or being fetched. */
    fun waiting(): Int = countLeft(state.value)

    /** [waiting], updating as it changes. */
    val left: Flow<Int> = state.map(::countLeft).distinctUntilChanged()

    private fun countLeft(all: Map<String, Download>) = all.values.count { it.state == DownloadState.Queued || it.state == DownloadState.Downloading }

    /** Takes out every song that hasn't been fetched yet (and stops the one that's being), and returns them. */
    fun cancelWaiting(): List<Track> {
        val stopped = state.value.values.filter { it.state == DownloadState.Queued || it.state == DownloadState.Downloading }.map { it.track }
        val ids = stopped.mapTo(HashSet()) { it.id }
        state.update { now -> now.filterNot { (id, download) -> id in ids && download.state != DownloadState.Done } }
        scope.launch(Dispatchers.IO) { save() }
        return stopped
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
     * Fetches every queued song, one at a time. Run by [DownloadJob]. If the connection drops,
     * YouTube is blocking, or Android stops the job, the song goes back in the queue for the next
     * run. One put off like that goes behind the others, so it can't hold them up, and after
     * [MOST_TRIES] times it counts as failed, as does one that can't be fetched.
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
                if (e is CancellationException) {
                    set(id) { it.copy(state = DownloadState.Queued, progress = 0f) }
                    throw e
                }
                val passing = e is SourceException.Offline || e is SourceException.Blocked
                val tries = if (passing) putOff.merge(id, 1, Int::plus) ?: 1 else 0
                if (!passing || tries >= MOST_TRIES) {
                    set(id) { it.copy(state = DownloadState.Failed, progress = 0f) }
                } else {
                    state.update { now -> now[id]?.let { (now - id) + (id to it.copy(state = DownloadState.Queued, progress = 0f)) } ?: now }
                }
                // Not the next song straight away: it would most likely go the same way.
                if (passing) throw e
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

    /** Changes one entry, and notes how it went if it's finished with. Called off the main thread. */
    private fun set(videoId: String, how: (Download) -> Download) {
        change(videoId, how)
        val download = state.value[videoId] ?: return
        // One waiting or under way is queued again when the app starts, whichever the index says.
        if (download.state == DownloadState.Done || download.state == DownloadState.Failed) note(download)
    }

    /** Adds [download], as it is now, to the end of the changes. */
    @Synchronized
    private fun note(download: Download) {
        // On a line of its own even if the last one was cut short.
        runCatching { changes.appendText("\n" + encodeDownloads(listOf(download))) }
    }

    /** Writes the whole index, via a side file so it's never half written, and starts the changes afresh. */
    @Synchronized
    private fun save() {
        runCatching {
            dir.mkdirs()
            val temp = File(dir, "index.json.tmp")
            temp.writeText(encodeDownloads(state.value.values.toList()))
            if (temp.renameTo(index)) changes.delete()
        }
    }

    /** Deletes files of songs that aren't in the downloads, and pieces of unfinished ones. */
    private fun sweep() {
        dir.listFiles()?.forEach { file ->
            if (file.name.startsWith(index.name) || file == changes) return@forEach
            if (file.name.endsWith(".part") || file.name.substringBefore('.') !in state.value) file.delete()
        }
    }

    /** Reads the index; a download in progress when the app stopped is queued again. */
    private fun read(): Map<String, Download> {
        val changed = runCatching { changes.readLines() }.getOrDefault(emptyList()).flatMap { runCatching { decodeDownloads(it) }.getOrDefault(emptyList()) }
        val listed = runCatching { decodeDownloads(index.readText()) }.onSuccess { indexRead = true }.getOrElse {
            // Damaged, or gone while there are songs: kept to look at, and made again from the files.
            if (index.exists()) index.renameTo(File(dir, "index.json.damaged"))
            downloadsIn(dir).also { remade = it.isNotEmpty() }
        }
        return withChanges(listed, changed).associateBy { it.track.id }.mapValues { (_, d) ->
            if (d.state == DownloadState.Downloading) d.copy(state = DownloadState.Queued) else d
        }
    }
}

/** The finished downloads whose files are in [dir], with nothing known of them but their ids. */
fun downloadsIn(dir: File): List<Download> = dir.listFiles().orEmpty()
    .filter { it.isFile && it.length() > 0 && it.extension in setOf("webm", "m4a") }.sortedBy { it.lastModified() }
    .map { file ->
        val track = SongFields(file.nameWithoutExtension, "", "", null, null, -1).toTrack()
        Download(track, DownloadState.Done, file.path, if (file.extension == "webm") "audio/webm" else "audio/mp4", progress = 1f)
    }

/** [listed] (the index) with each of [changed] in place of its earlier entry, latest last; ones no longer listed were taken out. */
fun withChanges(listed: List<Download>, changed: List<Download>): List<Download> {
    val latest = changed.associateBy { it.track.id }
    return listed.map { latest[it.track.id] ?: it }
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
