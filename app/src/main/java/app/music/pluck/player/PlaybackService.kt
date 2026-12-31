package app.music.pluck.player

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import app.music.pluck.MainActivity
import app.music.pluck.PluckApplication
import app.music.pluck.R
import app.music.pluck.data.AutoPlaylist
import app.music.pluck.data.DownloadState
import app.music.pluck.data.describeError
import app.music.pluck.data.toTrack
import app.music.pluck.extract.PlayableAudio
import app.music.pluck.extract.SearchFilter
import app.music.pluck.extract.SourceException
import app.music.pluck.extract.Track
import app.music.pluck.extract.videoUrlOf
import app.music.pluck.ui.library.label
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** Playback that's waited for data this long without moving is treated as stuck. */
private const val STALL_MS = 15_000L

/** How long to wait before asking YouTube again when it asks to confirm we're not a bot. */
private val BLOCKED_RETRY_MS = longArrayOf(3_000, 8_000)

/** How many songs in a row may fail and be skipped before playback stops instead. */
private const val MAX_SKIPS = 3

/** After a reload, the same song isn't reloaded again for this long, so a real outage doesn't loop. */
private const val RELOAD_GAP_MS = 120_000L

/** How long to wait before asking for radio again when it couldn't be fetched, and the longest that grows to. */
private const val RADIO_RETRY_MS = 10_000L
private const val RADIO_RETRY_MOST_MS = 60_000L

/** Radio that arrives this long after the queue finished waits for play to be pressed, rather than starting by itself. */
private const val RADIO_LATE_MS = 30_000L

/** How long music stopped by a lost connection waits for it to come back, and how often it tries once it has. */
private const val CONNECTION_WAIT_MS = 10 * 60_000L
private const val CONNECTION_RETRY_MS = 5_000L
private const val CONNECTION_RETRY_MOST_MS = 60_000L

/** How often the place in the song is saved while it plays. */
private const val SAVE_PLACE_MS = 10_000L

/**
 * Plays music, on screen or in the background. Running as a media session service is what lets
 * playback carry on with the screen off or the app in the background, with controls in the
 * notification, on the lock screen and on headphones and watches; Android shows the
 * notification by itself while something plays. The app's screens control it through a
 * MediaController (see rememberPlayer). It's a media library service, so Android Auto can browse
 * the library (Liked songs, Recently played, Downloads, your playlists) and play from it. The
 * notification also has a heart for the song playing.
 *
 * Where each song's audio comes from:
 * - a downloaded song plays from its file;
 * - otherwise its audio is looked up just before it plays ([AudioSourceFactory]), the smallest
 *   file when Save data is on, and played through the song cache, so a song played before
 *   starts at once and uses no data; with no connection, the file last found for it is used,
 *   so cached songs play offline too.
 *
 * It also looks after the queue, as Siphon's PlaybackCare does for videos:
 * - if YouTube says "too many requests", the piece is tried again after a wait
 *   ([YouTubeRetryPolicy]), which doesn't count as being stuck;
 * - with shuffle on, the song playing comes first and every other song after it ([QueueOrder]);
 * - if a song fails to load or play (its address expired, a piece of it failed), or playback has
 *   waited [STALL_MS] for data, the song's audio is looked up again and it carries on from the
 *   same point (at most once every two minutes per song, so a real outage doesn't loop);
 * - if the connection goes, the song waits for it to come back and carries on, for up to ten
 *   minutes, unless it's paused or something else is playing by then;
 * - a song YouTube won't play, or one that fails again, is skipped when there's another after it
 *   (but after [MAX_SKIPS] in a row it stops and says so), and moving to another song after an
 *   error plays it;
 * - what goes wrong is written to the playback log (Settings → Playback log).
 * - as the last song to play starts, radio for it is added after it, so music keeps going,
 *   unless a repeat mode is on or radio is off in Settings (music videos left out if Settings
 *   hides them);
 * - each song that starts is recorded in the library's history, unless that's off in Settings;
 * - the queue and the place in it are saved as they change ([QueueMemory]) and put back, paused,
 *   when the service starts, so closing the app or restarting the phone doesn't lose them, and
 *   play on headphones carries on with it ([ResumeReceiver]).
 *
 * And the sound: the equalizer and volume levelling ([AudioEffects]) are attached to the player,
 * each song's volume evened out from its loudness; the sleep timer ([SleepTimer]) pauses it; and
 * the home-screen widget ([PlayerWidget]) is redrawn as the song or play state changes.
 *
 * Audio pauses when headphones are unplugged and for calls.
 */
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val lookups: ExecutorService = Executors.newFixedThreadPool(2)
    private val loudness = ConcurrentHashMap<String, Float>()
    private val fresh = FreshAddresses(
        lookUp = { videoId -> runBlocking { app.source.audio(videoId, saveData = app.playerPrefs.saveData) }.also { app.audioMemory.remember(videoId, it) }.url },
        note = ::note,
    )
    private val lastReload = HashMap<String, Long>()

    /** Until when (by the phone's running clock) a wait before asking YouTube again is under way. */
    @Volatile private var waitingUntil = 0L

    /** A whole new queue is on its way in, to be shuffled from the song it starts at. */
    private var newQueue = false

    /** A saved queue is being put back, whose order mustn't be shuffled again. */
    private var puttingBack = false
    private var radioJob: Job? = null
    private var radioSeed: String? = null
    private var artworkJob: Job? = null

    /** Waiting for the connection to come back, to carry on by itself. */
    private var connectionJob: Job? = null
    private var offlineSince = 0L
    private var connectionTries = 0
    private var failedInARow = 0
    private var likedIds: Set<String> = emptySet()

    /** The song a queue was just put back at, or that was reloaded: it starting isn't it being played again. */
    private var putBackAt: String? = null
    private lateinit var app: PluckApplication

    override fun onCreate() {
        super.onCreate()
        app = application as PluckApplication
        val resolve = { videoId: String -> resolveAudio(videoId) }
        // Network requests go through the song cache, keyed by the song and file rather than the
        // address (which changes each time it's looked up), so cached pieces are found again.
        // Refused or failed audio requests are written to the log, to see why a song stopped.
        // When YouTube turns an address down part way through a song, a fresh one is swapped in.
        val audioClient = app.httpClient.newBuilder().addInterceptor(fresh).addNetworkInterceptor { chain ->
            val response = chain.proceed(chain.request())
            if (response.code >= 400) {
                val url = chain.request().url
                note("Audio request refused with ${response.code} (itag ${url.queryParameter("itag")}, client ${url.queryParameter("c")}, range ${url.queryParameter("range")})")
            }
            response
        }.build()
        val network = DefaultDataSource.Factory(this, OkHttpDataSource.Factory(audioClient))
        val cached = CacheDataSource.Factory()
            .setCache(app.songCache)
            .setUpstreamDataSourceFactory(network)
            .setCacheKeyFactory(::songCacheKey)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(AudioSourceFactory(cached, DefaultDataSource.Factory(this), lookups, resolve, ::waitFor))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.setShuffleOrder(player.queueOrder(emptyList()))
        val keeper = QueueKeeper(player)
        player.addListener(keeper)
        app.effects.attach(player.audioSessionId)
        app.servicePlayer = player
        app.sleepTimer.player = player
        watchForStalls(player)
        // Tapping the notification brings the app back where it was.
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, player, Callback())
            .setSessionActivity(open)
            .build()
        // Paused and not loading anything, so it shows no notification until it's played.
        app.queueMemory.read()?.let { putBack(player, it) }
        // Next or previous on the widget, pressed with the service gone.
        app.takeWidgetSkip()?.let { forward -> if (forward) player.seekToNext() else player.seekToPrevious() }
        app.reopenQueue = { queue, play ->
            // Something else may have been started since it was closed.
            if (player.mediaItemCount == 0) {
                putBack(player, queue)
                if (play) {
                    player.prepare()
                    player.play()
                }
            }
        }
        // Radio was turned on in Settings, perhaps with the last song already playing.
        app.checkRadio = keeper::topUpWithRadio
        // Volume levelling was turned on or off in Settings.
        app.applyLevel = {
            player.currentMediaItem?.mediaId?.let(::findLoudness)
            applyLevel()
        }
        scope.launch {
            app.library.likedIds().collect {
                likedIds = it
                showHeart()
            }
        }
        scope.launch {
            while (true) {
                delay(SAVE_PLACE_MS)
                if (player.isPlaying) savePlace(player)
            }
        }
    }

    /** Queues [queue] where it was, paused, without counting its song as played again. */
    private fun putBack(player: ExoPlayer, queue: SavedQueue) {
        putBackAt = queue.tracks.getOrNull(queue.index)?.id
        puttingBack = true
        try {
            player.putBack(queue)
        } finally {
            puttingBack = false
        }
    }

    /** Saves which song the queue is at and how far in. */
    private fun savePlace(player: Player) {
        val item = player.currentMediaItem ?: return
        app.queueMemory.writePlace(player.currentMediaItemIndex, item.mediaId, placeIn(player))
    }

    /** Shows the heart in the notification, filled when the song playing is liked. */
    private fun showHeart() {
        val session = session ?: return
        val id = session.player.currentMediaItem?.mediaId
        val liked = id != null && id in likedIds
        val heart = CommandButton.Builder(if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
            .setDisplayName(getString(if (liked) R.string.unlike else R.string.like))
            .setSessionCommand(LIKE_COMMAND)
            .build()
        session.setMediaButtonPreferences(if (id == null) ImmutableList.of() else ImmutableList.of(heart))
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    /** Swiping the app away from recents stops playback, unless music is playing or waiting for a connection. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || player.mediaItemCount == 0 || !(PlayerWidget.isGoing(player) || app.waitingForConnection.value)) pauseAllPlayersAndStopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        session?.player?.let(::savePlace)
        app.reopenQueue = null
        app.applyLevel = null
        app.checkRadio = null
        app.effects.release()
        app.servicePlayer = null
        app.sleepTimer.player = null
        PlayerWidget.show(this, null, null, false, null)
        stopWaiting()
        session?.run {
            player.release()
            release()
        }
        session = null
        lookups.shutdownNow()
        super.onDestroy()
    }

    /**
     * Finds the audio to play for [videoId] (on a lookup thread): its download, or YouTube's file.
     * If YouTube asks to confirm we're not a bot, which it does now and then after several songs,
     * it's asked again after a short wait, twice. With no connection, or still blocked, the file
     * last found for the song is used, so a song in the song cache still plays. Its loudness is
     * looked up alongside when volume levelling is on.
     */
    private fun resolveAudio(videoId: String): PlayableAudio {
        val started = System.currentTimeMillis()
        val audio = app.downloads.playable(videoId) ?: lookUpAudio(videoId)
        fresh.remember(videoId, audio.url)
        val uri = android.net.Uri.parse(audio.url)
        note("Found $videoId in ${System.currentTimeMillis() - started} ms (itag ${uri.getQueryParameter("itag")}, client ${uri.getQueryParameter("c")})")
        audio.loudnessDb?.let { loudness[videoId] = it }
        findLoudness(videoId)
        // The current song may have been waiting on this to even out its volume.
        scope.launch { applyLevel() }
        return audio
    }

    /** Asks how loud [videoId] is, if levelling is on and that isn't known, and evens out the volume by it. */
    private fun findLoudness(videoId: String) {
        if (!app.playerPrefs.levelVolume || loudness.containsKey(videoId)) return
        scope.launch(Dispatchers.IO) {
            runCatching { app.source.loudness(videoId) }.getOrNull()?.let { loudness[videoId] = it }
            launch(Dispatchers.Main) { applyLevel() }
        }
    }

    /** Notes a wait of [ms] before asking YouTube again, so it isn't taken for being stuck. */
    private fun waitFor(ms: Long) {
        waitingUntil = SystemClock.elapsedRealtime() + ms
    }

    /** YouTube's audio for [videoId], trying again when blocked; see [resolveAudio]. */
    private fun lookUpAudio(videoId: String): PlayableAudio {
        var attempt = 0
        while (true) {
            try {
                return runBlocking { app.source.audio(videoId, saveData = app.playerPrefs.saveData) }
                    .also { app.audioMemory.remember(videoId, it) }
            } catch (e: SourceException) {
                Log.w(TAG, "Looking up $videoId failed (attempt ${attempt + 1})", e)
                note("Looking up $videoId failed (attempt ${attempt + 1}): ${describeError(e)}")
                if (e is SourceException.Blocked && attempt < BLOCKED_RETRY_MS.size) {
                    val wait = BLOCKED_RETRY_MS[attempt++]
                    waitFor(wait)
                    Thread.sleep(wait)
                    continue
                }
                // The last file found, but only when the song cache holds all of it: its address
                // has likely expired, so anything not cached would only fail again.
                val fallback = if (e is SourceException.Offline || e is SourceException.Blocked) {
                    app.audioMemory.recall(videoId)?.takeIf(::fullyCached)
                } else {
                    null
                }
                if (fallback != null) note("Playing $videoId from the song cache")
                return fallback ?: throw AudioLookupException(e.message ?: getString(R.string.playback_failed), e)
            }
        }
    }

    /** Writes [text] to the playback log (Settings → Playback log) and Android's log. */
    private fun note(text: String) {
        Log.i(TAG, text)
        app.playbackLog.add(text)
    }

    /** Whether the song cache holds all of [audio]'s file, so it plays without YouTube. */
    private fun fullyCached(audio: PlayableAudio): Boolean {
        val uri = android.net.Uri.parse(audio.url)
        val length = runCatching { uri.getQueryParameter("clen")?.toLong() }.getOrNull() ?: return false
        return runCatching { app.songCache.isCached(songCacheKey(DataSpec(uri)), 0, length) }.getOrDefault(false)
    }

    /** Sets the player's volume (and the enhancer) for the current song's loudness. */
    private fun applyLevel() {
        val player = session?.player ?: return
        player.volume = app.effects.level(player.currentMediaItem?.mediaId?.let(loudness::get))
    }

    /**
     * Watches for playback that's stuck waiting for data: after [STALL_MS] of buffering while
     * meant to be playing, the song is looked up again. Waits YouTube asked for don't count.
     */
    private fun watchForStalls(player: ExoPlayer) {
        scope.launch {
            var bufferingSince = 0L
            while (true) {
                delay(1_000)
                val stuck = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING
                when {
                    !stuck || SystemClock.elapsedRealtime() < waitingUntil -> bufferingSince = 0
                    bufferingSince == 0L -> bufferingSince = SystemClock.elapsedRealtime()
                    SystemClock.elapsedRealtime() - bufferingSince > STALL_MS -> {
                        bufferingSince = 0
                        reload(player)
                    }
                }
            }
        }
    }

    /**
     * Looks the current song's audio up again and carries on from the same point, unless that was
     * done for it in the last two minutes (and this isn't [again], after a lost connection). Returns whether it did.
     */
    private fun reload(player: ExoPlayer, again: Boolean = false): Boolean {
        val item = player.currentMediaItem ?: return false
        val now = System.currentTimeMillis()
        if (!again && now - (lastReload[item.mediaId] ?: 0) < RELOAD_GAP_MS) return false
        lastReload[item.mediaId] = now
        note("Looking ${item.mediaId} up again at ${player.currentPosition / 1000} s")
        val index = player.currentMediaItemIndex
        val position = player.currentPosition
        // A new source for the same song looks its address up again. It isn't another play of it,
        // and it keeps its turn when shuffled.
        val order = shuffledOrderOf(player)
        putBackAt = item.mediaId
        player.replaceMediaItem(index, item)
        player.setShuffleOrder(player.queueOrder(order))
        player.seekTo(index, position)
        player.prepare()
        return true
    }

    /** Whether [error] came from having no connection, rather than from the song or YouTube. */
    private fun isOffline(error: PlaybackException): Boolean = error.sourceException() is SourceException.Offline ||
        (!app.connection.online.value && generateSequence<Throwable>(error) { it.cause }.any { it is HttpDataSource.HttpDataSourceException })

    /**
     * Waits for the connection to come back, then carries on with the current song from the same
     * point, unless something else was chosen or it was paused meanwhile ([stopWaiting]), or
     * another app is playing by then. Gives up [CONNECTION_WAIT_MS] after the connection first
     * went. The app and the widget show that it's waiting, with Pause.
     */
    private fun carryOnWhenConnected(player: ExoPlayer) {
        val id = player.currentMediaItem?.mediaId ?: return
        // Paused, it's looked up again when play is pressed.
        if (!player.playWhenReady) return
        val now = SystemClock.elapsedRealtime()
        if (offlineSince == 0L) {
            offlineSince = now
            connectionTries = 0
        }
        val left = CONNECTION_WAIT_MS - (now - offlineSince)
        connectionJob?.cancel()
        if (left <= 0) return stopFor(player, "No connection for too long; stopped")
        app.waitingForConnection.value = true
        updateWidget(player)
        note("Waiting for a connection")
        // Longer each time, for a connection that's there but doesn't reach YouTube.
        val pause = (CONNECTION_RETRY_MS shl connectionTries++.coerceAtMost(5)).coerceAtMost(CONNECTION_RETRY_MOST_MS)
        // The player lets the phone sleep once it has stopped, which would put this off too.
        val awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pluck:connection")
        connectionJob = scope.launch {
            awake.acquire(left)
            try {
                withTimeoutOrNull(left) {
                    delay(pause)
                    app.connection.online.first { it }
                } ?: return@launch stopFor(player, "No connection for too long; stopped")
                // Whatever else was started while this was quiet keeps the speaker.
                if (getSystemService(AudioManager::class.java).isMusicActive) return@launch stopFor(player, "Connected, but something else is playing; stopped")
                connectionJob = null
                app.waitingForConnection.value = false
                if (player.playWhenReady && player.playerError != null && player.currentMediaItem?.mediaId == id) {
                    note("Connected; carrying on")
                    reload(player, again = true)
                }
            } finally {
                if (awake.isHeld) awake.release()
            }
        }
    }

    /** Stops waiting for a connection: it was paused, closed, or something else is playing. */
    private fun stopWaiting() {
        connectionJob?.cancel()
        connectionJob = null
        app.waitingForConnection.value = false
    }

    /** Leaves the song paused for the reason in [why], so that pressing play starts a fresh wait if it's needed. */
    private fun stopFor(player: ExoPlayer, why: String) {
        note(why)
        offlineSince = 0
        // Pausing ends the waiting; see onPlayWhenReadyChanged.
        if (player.playWhenReady) player.pause() else stopWaiting()
    }

    /** Redraws the widget for the current song, and loads its artwork for it. */
    private fun updateWidget(player: Player) {
        val meta = player.currentMediaItem?.mediaMetadata
        val title = meta?.title?.toString()
        val artist = meta?.artist?.toString()
        val art = meta?.artworkUri?.toString()
        val ready = PlayerWidget.artworkFor(art)
        PlayerWidget.show(this, title, artist, PlayerWidget.isGoing(player) || app.waitingForConnection.value, ready)
        // First, so artwork still loading for a song that's gone doesn't bring it back.
        artworkJob?.cancel()
        if (art == null || ready != null) return
        artworkJob = scope.launch {
            val request = ImageRequest.Builder(this@PlaybackService).data(art).size(256).allowHardware(false).build()
            val bitmap: Bitmap? = (imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap()
            if (bitmap != null) {
                PlayerWidget.keepArtwork(art, bitmap)
                PlayerWidget.show(this@PlaybackService, title, artist, PlayerWidget.isGoing(player) || app.waitingForConnection.value, bitmap)
            }
        }
    }

    /** Retries stuck and expired songs, skips unplayable ones, keeps the queue going with radio, and keeps the rest in step. */
    private inner class QueueKeeper(private val player: ExoPlayer) : Player.Listener {
        /** How many songs were queued at the last change, to tell when some were added. */
        private var count = 0

        /** When the queue last finished, by the phone's running clock. */
        private var endedAt = 0L

        /** Radio is being added, as opposed to songs the user chose. */
        private var addingRadio = false

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // After an error the player stops; moving to another song should play it, not sit there.
            if (mediaItem != null && player.playbackState == Player.STATE_IDLE && player.playerError != null) player.prepare()
            // Each song that starts (or starts again) counts as played, for Recently played.
            // One only put back in the queue, or reloaded, was counted when it was first played.
            val putBack = mediaItem != null && mediaItem.mediaId == putBackAt
            putBackAt = null
            if (mediaItem != null && !putBack && app.playerPrefs.keepHistory) {
                val track = mediaItem.toTrack()
                scope.launch { app.library.recordPlay(track) }
            }
            applyLevel()
            updateWidget(player)
            showHeart()
            savePlace(player)
            topUpWithRadio()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updateWidget(player)
            if (!isPlaying) savePlace(player)
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) = savePlace(player)

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            if (shuffleModeEnabled && !puttingBack) shuffleFromCurrent()
            app.queueMemory.write(savedQueueOf(player))
            topUpWithRadio()
        }

        /** Shuffles the queue afresh with the song playing first, so none of the others is missed. */
        private fun shuffleFromCurrent() {
            val count = player.mediaItemCount
            if (count > 0) player.setShuffleOrder(player.queueOrder(shuffledFrom(player.currentMediaItemIndex, count)))
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            app.queueMemory.write(savedQueueOf(player))
            topUpWithRadio()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // The sleep timer's "end of song" paused the music.
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) app.sleepTimer.songEnded()
            if (!playWhenReady) stopWaiting()
            // Pausing while the song is still loading doesn't change whether it's playing.
            updateWidget(player)
            // Pressing play starts a fresh run of tries.
            if (playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                failedInARow = 0
                offlineSince = 0
            }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) = app.effects.attach(audioSessionId)

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (reason != Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) return
            if (newQueue) {
                newQueue = false
                if (player.shuffleModeEnabled) shuffleFromCurrent()
            }
            // Songs added once the queue had finished play next, rather than the last one again.
            val added = player.mediaItemCount > count
            count = player.mediaItemCount
            if (added && player.playbackState == Player.STATE_ENDED && player.hasNextMediaItem()) {
                if (addingRadio && SystemClock.elapsedRealtime() - endedAt > RADIO_LATE_MS) player.pause()
                player.seekToNextMediaItem()
            }
            app.queueMemory.write(savedQueueOf(player))
            topUpWithRadio()
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "Playback error on ${player.currentMediaItem?.mediaId} (${error.errorCodeName})", error)
            note("Error on ${player.currentMediaItem?.mediaId}: ${error.errorCodeName}: ${describeError(error.cause ?: error)}")
            val unavailable = error.sourceException() is SourceException.Unavailable
            when {
                isOffline(error) -> carryOnWhenConnected(player)
                // Anything but YouTube refusing the song for good: look it up afresh and carry on.
                !unavailable && reload(player) -> Unit
                // Several songs in a row failing means something bigger is wrong (YouTube
                // blocking, no connection): stop and say so, rather than skip through the queue.
                failedInARow >= MAX_SKIPS -> note("Stopped after $failedInARow songs in a row failed")
                // Otherwise move on, so the music doesn't stop on one bad song.
                player.hasNextMediaItem() && (unavailable || error.sourceException() == null) -> {
                    failedInARow++
                    note("Skipping ${player.currentMediaItem?.mediaId}")
                    player.seekToNextMediaItem()
                    player.prepare()
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            // A song got going, so the run of failures is over.
            if (playbackState == Player.STATE_READY) {
                failedInARow = 0
                offlineSince = 0
            }
            // It's going again, by itself or because something was chosen.
            if (playbackState != Player.STATE_IDLE) stopWaiting()
            if (playbackState == Player.STATE_ENDED) endedAt = SystemClock.elapsedRealtime()
            // The queue finished, or an error stopped it: the widget offers play again.
            if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) updateWidget(player)
        }

        /**
         * Adds radio after the last song to play (in shuffled order, when shuffled) once it's
         * playing, once per song. With no connection, it's asked for again while the song lasts.
         */
        fun topUpWithRadio() {
            val count = player.mediaItemCount
            if (count == 0) {
                // The player was closed: radio still on its way mustn't start the queue again, and
                // the same song played later gets its radio.
                radioJob?.cancel()
                radioSeed = null
                stopWaiting()
                return
            }
            if (player.repeatMode != Player.REPEAT_MODE_OFF || !app.playerPrefs.radio) return
            if (player.hasNextMediaItem()) {
                // The song played last before may be played on its own again, and then needs radio again.
                radioSeed = null
                return
            }
            val seed = player.currentMediaItem?.mediaId ?: return
            if (seed == radioSeed) return
            radioSeed = seed
            radioJob?.cancel()
            radioJob = scope.launch {
                val radio = radioFor(seed)
                // Another queue, or more songs, came while it was on its way.
                if (radio == null || !isLast(seed)) {
                    radioSeed = null
                    return@launch
                }
                val queued = (0 until player.mediaItemCount).mapTo(HashSet()) { player.getMediaItemAt(it).mediaId }
                val hidden = app.notInterested.current()
                val wanted = radio.filterNot { hidden.hides(it) || (it.isVideo && !app.playerPrefs.showVideos) }
                addingRadio = true
                try {
                    player.addMediaItems(radioAdditions(queued, wanted).map(::mediaItemFor))
                } finally {
                    addingRadio = false
                }
            }
        }

        /** Whether the song [id] is the current one, with none after it. */
        private fun isLast(id: String) = player.currentMediaItem?.mediaId == id && !player.hasNextMediaItem()

        /**
         * Radio for [seed]. If YouTube can't be reached or is blocking, it's asked again after a
         * wait for as long as the song is playing with nothing after it; null if that never works.
         */
        private suspend fun radioFor(seed: String): List<Track>? {
            var wait = RADIO_RETRY_MS
            while (true) {
                try {
                    return app.source.radio(seed)
                } catch (e: SourceException) {
                    if (e !is SourceException.Offline && e !is SourceException.Blocked) return null
                }
                do {
                    delay(wait)
                    if (!isLast(seed) || player.playbackState == Player.STATE_ENDED) return null
                } while (!player.playWhenReady)
                wait = (wait * 2).coerceAtMost(RADIO_RETRY_MOST_MS)
            }
        }
    }

    /**
     * Accepts the app's MediaItems, and lets Android Auto (or any media browser) browse and play
     * the library. Media3 strips the address from items a controller sends, for safety, so it's
     * put back from the video id; the audio itself is looked up later.
     *
     * The library's tree: the root holds Liked songs, Recently played, Downloads and Playlists;
     * Playlists holds the automatic playlists and each of the user's own; each list holds its
     * songs. A song picked from a list plays the whole list from it.
     */
    private inner class Callback : MediaLibrarySession.Callback {
        /**
         * The system's own controls, Android Auto and this app may control playback, like the song
         * playing and browse the library. Any other app is turned away; one using Android's older
         * media controls (which headphones and cars come through too) may only control playback, so
         * what the user likes and has played isn't there for every app on the phone to read.
         */
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val known = controller.isTrusted || controller.packageName == packageName ||
                session.isMediaNotificationController(controller) || session.isAutoCompanionController(controller) || session.isAutomotiveController(controller)
            if (!known) {
                if (controller.controllerVersion != MediaSession.ControllerInfo.LEGACY_CONTROLLER_VERSION) return MediaSession.ConnectionResult.reject()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS).build()
            }
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(LIKE_COMMAND).build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(commands).build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != LIKE_COMMAND.customAction) return super.onCustomCommand(session, controller, customCommand, args)
            // The heart itself changes when the library says the like is saved.
            session.player.currentMediaItem?.toTrack()?.let { track ->
                app.appScope.launch { app.library.setLiked(track, track.id !in likedIds) }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
            mediaItems.map { item ->
                val id = songIdOf(item.mediaId)
                item.buildUpon().setMediaId(id).setUri(videoUrlOf(id)).build()
            }.toMutableList(),
        )

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            // Asked for by voice ("play … on Pluck").
            val spoken = mediaItems.singleOrNull()?.takeIf { it.mediaId.isEmpty() }?.requestMetadata
            if (spoken != null && spoken.mediaUri == null) {
                return later {
                    val tracks = tracksFor(spoken.searchQuery.orEmpty())
                    if (tracks.isEmpty()) throw NoSuchElementException("Nothing found")
                    newQueue = true
                    MediaSession.MediaItemsWithStartPosition(tracks.map(::mediaItemFor), 0, C.TIME_UNSET)
                }
            }
            // A song picked in a browsed list ("liked|<id>") plays the whole list from it.
            val single = mediaItems.singleOrNull()?.mediaId
            val parent = single?.substringBefore('|', "")?.takeIf { it.isNotEmpty() }
            if (single == null || parent == null) {
                // Starting at a chosen song, a shuffled queue plays from it.
                newQueue = startIndex != C.INDEX_UNSET
                return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
            }
            return later {
                val tracks = tracksIn(parent)
                newQueue = tracks.isNotEmpty()
                val at = tracks.indexOfFirst { it.id == songIdOf(single) }.coerceAtLeast(0)
                val items = tracks.map { mediaItemFor(it).buildUpon().setUri(videoUrlOf(it.id)).build() }
                MediaSession.MediaItemsWithStartPosition(items, at, C.TIME_UNSET)
            }
        }

        /** The queue as last left, for play pressed while nothing is queued, and for the phone's media controls. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val queue = app.queueMemory.read() ?: return Futures.immediateFailedFuture(UnsupportedOperationException("No queue kept"))
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(queue.tracks.map(::mediaItemFor), queue.index, queue.positionMs))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(LibraryResult.ofItem(folder(ROOT, getString(R.string.app_name)), params))

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = later {
            val parent = mediaId.substringBefore('|')
            val item = rootFolders().firstOrNull { it.mediaId == mediaId }
                ?: tracksIn(parent).firstOrNull { it.id == songIdOf(mediaId) }?.let { playable(parent, it) }
            if (item != null) LibraryResult.ofItem(item, null) else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = later {
            val children: List<MediaItem> = when (parentId) {
                ROOT -> rootFolders()
                PLAYLISTS -> app.library.automaticPlaylists().first().keys.map { folder("$AUTO${it.name}", getString(it.label)) } +
                    app.library.playlists().first().map { folder("$PLAYLIST${it.id}", it.name) }
                else -> tracksIn(parentId).map { playable(parentId, it) }
            }
            val from = (page * pageSize).coerceIn(0, children.size)
            val to = (from + pageSize.coerceAtLeast(1)).coerceAtMost(children.size)
            LibraryResult.ofItemList(ImmutableList.copyOf(children.subList(from, to)), params)
        }

        /**
         * What to play for words spoken to Android Auto: the best match for them, with radio after
         * it; or, asked just to play music, the liked songs (or what was played lately).
         */
        private suspend fun tracksFor(words: String): List<Track> = if (words.isBlank()) {
            app.library.likedSongs().first().ifEmpty { app.library.recentlyPlayed(100).first() }
        } else {
            app.source.search(words.trim(), SearchFilter.Songs).items.filterIsInstance<Track>().take(1)
        }

        /** The folders at the top of the library. */
        private fun rootFolders() = listOf(
            folder(LIKED, getString(R.string.liked_songs)),
            folder(RECENT, getString(R.string.recently_played)),
            folder(DOWNLOADS, getString(R.string.downloads)),
            folder(PLAYLISTS, getString(R.string.playlists)),
        )

        /** The songs in the library list [parent]. */
        private suspend fun tracksIn(parent: String): List<Track> = when {
            parent == LIKED -> app.library.likedSongs().first()
            parent == RECENT -> app.library.recentlyPlayed(100).first()
            parent == DOWNLOADS -> app.downloads.all.value.values.filter { it.state == DownloadState.Done }.map { it.track }
            parent.startsWith(PLAYLIST) -> parent.removePrefix(PLAYLIST).toLongOrNull()
                ?.let { id -> app.library.playlistSongs(id).first().map { it.toTrack() } }.orEmpty()
            parent.startsWith(AUTO) -> AutoPlaylist.entries.firstOrNull { it.name == parent.removePrefix(AUTO) }
                ?.let { app.library.automatic(it).first() }.orEmpty()
            else -> emptyList()
        }

        /** A browsable folder. */
        private fun folder(id: String, title: String) = MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build(),
            )
            .build()

        /** A song in the list [parent], playable from there. */
        private fun playable(parent: String, track: Track): MediaItem =
            mediaItemFor(track).buildUpon().setMediaId("$parent|${track.id}").build()

        /** Runs [work] on the service's scope and hands its answer back as a future. */
        private fun <T : Any> later(work: suspend () -> T): ListenableFuture<T> {
            val future = SettableFuture.create<T>()
            scope.launch {
                try {
                    future.set(work())
                } catch (e: Exception) {
                    future.setException(e)
                }
            }
            return future
        }
    }

    /** The library's folder ids, for Android Auto, and the heart's command. */
    private companion object {
        const val TAG = "PluckPlayer"
        const val ROOT = "root"
        const val LIKED = "liked"
        const val RECENT = "recent"
        const val DOWNLOADS = "downloads"
        const val PLAYLISTS = "playlists"
        const val PLAYLIST = "playlist:"
        const val AUTO = "auto:"

        /** The notification's heart: likes the song playing, or takes the like back. */
        val LIKE_COMMAND = SessionCommand("app.music.pluck.LIKE", Bundle.EMPTY)

        /** The song's video id from a browsed item's id ("liked|<id>") or a plain one. */
        fun songIdOf(mediaId: String): String = mediaId.substringAfter('|')
    }
}

/**
 * The song cache's key for a request: the song and file (YouTube's "id", "itag", "clen" (the
 * file's length) and "xtags" (which variant, such as volume-normalised audio) in the address)
 * rather than the whole address, which changes every time the song is looked up. Two different
 * files never share a key, so a cached piece of one is never played as part of another. Other
 * addresses are their own key.
 */
fun songCacheKey(spec: DataSpec): String {
    val uri = spec.uri
    fun part(name: String) = runCatching { uri.getQueryParameter(name) }.getOrNull()
    val id = part("id")
    val itag = part("itag")
    return if (id != null && itag != null) "yt:$id:$itag:${part("clen").orEmpty()}:${part("xtags").orEmpty()}" else spec.key ?: uri.toString()
}
