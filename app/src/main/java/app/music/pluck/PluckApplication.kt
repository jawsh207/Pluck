package app.music.pluck

import android.app.Application
import android.os.SystemClock
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import app.music.pluck.data.AudioMemory
import app.music.pluck.data.Downloads
import app.music.pluck.data.Library
import app.music.pluck.data.NotInterested
import app.music.pluck.data.PlaybackLog
import app.music.pluck.data.PluckDatabase
import app.music.pluck.data.ShelfCache
import app.music.pluck.extract.CachingMusicSource
import app.music.pluck.extract.LyricsSource
import app.music.pluck.extract.MusicSource
import app.music.pluck.extract.NewPipeMusicSource
import app.music.pluck.player.AudioEffects
import app.music.pluck.player.Connection
import app.music.pluck.player.PlayerPrefs
import app.music.pluck.player.QueueMemory
import app.music.pluck.player.SavedQueue
import app.music.pluck.player.SleepTimer
import app.music.pluck.ui.library.PlaylistImport
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** How much played music the song cache keeps before dropping the least recently played. */
private const val SONG_CACHE_BYTES = 512L * 1024 * 1024

/**
 * Holds the app's long-lived pieces, made the first time they're needed: the HTTP client, the
 * [source] that reads YouTube Music, the user's [library], the song cache and downloads, the
 * sound effects and the sleep timer. Starting the app also offers the icon's shortcuts. Screens and the playback service reach them through
 * [Application], so there's one of each however many are running.
 */
class PluckApplication : Application() {
    /** For work that outlives a screen (saving, timers), for as long as the app runs. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The app's one HTTP client, shared by the extractor, the player and artwork loading. */
    val httpClient: OkHttpClient by lazy { NewPipeMusicSource.httpClient(cacheDir) }

    /**
     * YouTube Music, read through NewPipe Extractor and the app's own YouTube Music client in the
     * phone's language and country, with recent answers kept for a while ([CachingMusicSource])
     * so going back to something doesn't download it again.
     */
    val source: MusicSource by lazy { CachingMusicSource(NewPipeMusicSource.start(httpClient, Locale.getDefault())) }

    /** Synced lyrics, from LRCLIB. */
    val lyrics: LyricsSource by lazy { LyricsSource(httpClient) }

    /** Home and Explore as last shown, kept on the phone so the next launch shows them at once. */
    val shelfCache: ShelfCache by lazy { ShelfCache(cacheDir) }

    /** The player's choices from Settings. */
    val playerPrefs: PlayerPrefs by lazy { PlayerPrefs(this) }

    private val database: PluckDatabase by lazy { PluckDatabase.open(this) }

    /** The user's library (liked songs, playlists, history and more), kept in pluck.db. */
    val library: Library by lazy { Library(database) }

    /** What the user doesn't want suggested. */
    val notInterested: NotInterested by lazy { NotInterested(database.hidden(), appScope) }

    /** The queue as last left, for the next start. */
    val queueMemory: QueueMemory by lazy { QueueMemory(this, appScope) }

    /**
     * Played songs' audio, kept in the cache folder (up to [SONG_CACHE_BYTES]) so playing one
     * again starts at once and uses no data. Android may clear it when space runs low.
     */
    val songCache: SimpleCache by lazy {
        val database = StandaloneDatabaseProvider(this)
        // The first song cache ("songs") may hold pieces saved wrongly by Pluck 0.1.3 and
        // earlier (whole files kept as parts of them), so it's thrown away and a new one started.
        val old = File(cacheDir, "songs")
        if (old.exists()) runCatching { SimpleCache.delete(old, database) }
        SimpleCache(File(cacheDir, "songs-2"), LeastRecentlyUsedCacheEvictor(SONG_CACHE_BYTES), database)
    }

    /** What went wrong while playing, for Settings → Playback log. */
    val playbackLog: PlaybackLog by lazy { PlaybackLog(filesDir) }

    /** The last audio file found for each song, so cached songs play offline. */
    val audioMemory: AudioMemory by lazy { AudioMemory(cacheDir) }

    /** Songs downloaded for offline listening. */
    val downloads: Downloads by lazy { Downloads(this, httpClient, appScope, wifiOnly = { playerPrefs.wifiOnlyDownloads }, known = { library.known(it) }) }

    /** Bringing in a YouTube playlist, for the Library tab. */
    val playlistImport: PlaylistImport by lazy { PlaylistImport(source, library, appScope) }

    /** Whether the phone is online. */
    val connection: Connection by lazy { Connection(this) }

    /** The equalizer and volume levelling. */
    val effects: AudioEffects by lazy { AudioEffects(playerPrefs) }

    /** The sleep timer. */
    val sleepTimer: SleepTimer by lazy { SleepTimer(appScope) }

    /** Whether music videos are shown (Settings), as state the screens follow. */
    val showVideos by lazy { androidx.compose.runtime.mutableStateOf(playerPrefs.showVideos) }

    /** The playback service's player while it runs (for the widget), or null. */
    @Volatile var servicePlayer: ExoPlayer? = null

    /** Puts a queue the user just closed back, playing if [play]; set by the playback service while it runs. */
    @Volatile var reopenQueue: ((queue: SavedQueue, play: Boolean) -> Unit)? = null

    /** Evens out the current song's volume again after the setting changes; set by the playback service while it runs. */
    @Volatile var applyLevel: (() -> Unit)? = null

    /** Whether the music is waiting for a lost connection to come back; set by the playback service, as state the screens follow. */
    val waitingForConnection = androidx.compose.runtime.mutableStateOf(false)

    /** Next (true) or previous pressed on the widget with the playback service gone, and when. */
    private var widgetSkip: Pair<Boolean, Long>? = null

    /** Has the playback service skip [forward] (or back) as it starts. */
    fun skipFromWidget(forward: Boolean) {
        widgetSkip = forward to SystemClock.elapsedRealtime()
    }

    /** The skip the service starting now was started for, once; null if there's none, or it's too old to be meant. */
    fun takeWidgetSkip(): Boolean? = widgetSkip?.takeIf { SystemClock.elapsedRealtime() - it.second < 10_000 }?.first.also { widgetSkip = null }

    /** Adds radio if the last song is already playing, after the setting is turned on; set by the playback service while it runs. */
    @Volatile var checkRadio: (() -> Unit)? = null

    override fun onCreate() {
        super.onCreate()
        // Read off the main thread, ready for the first screen and the playback service.
        appScope.launch(Dispatchers.IO) {
            queueMemory.preload()
            downloads
        }
        Shortcut.offer(this)
    }
}
