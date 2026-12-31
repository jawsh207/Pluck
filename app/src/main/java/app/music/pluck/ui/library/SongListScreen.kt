package app.music.pluck.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.music.pluck.R
import app.music.pluck.data.DownloadState
import app.music.pluck.data.Downloads
import app.music.pluck.data.Library
import app.music.pluck.extract.Track
import app.music.pluck.player.LocalPlayerState
import app.music.pluck.ui.LocalMessenger
import app.music.pluck.ui.components.EmptyState
import app.music.pluck.ui.components.LocalTrackActions
import app.music.pluck.ui.components.PageTopBar
import app.music.pluck.ui.components.PlayButtons
import app.music.pluck.ui.components.SectionHeader
import app.music.pluck.ui.components.TrackRow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Liked songs: everything the user hearted, most recent first, with Play and Shuffle. */
@Composable
fun LikedScreen(library: Library, onBack: () -> Unit, miniPlayer: @Composable () -> Unit) {
    SongListScreen(
        title = stringResource(R.string.liked_songs),
        songs = remember { library.likedSongs() },
        emptyIcon = Icons.Rounded.Favorite,
        emptyTitle = stringResource(R.string.liked_empty_title),
        emptyBody = stringResource(R.string.liked_empty_body),
        onBack = onBack,
        miniPlayer = miniPlayer,
    )
}

/** What the [count] songs still to download are doing: "3 downloading", "3 waiting for Wi-Fi", "3 paused"… */
@Composable
fun downloadsLeft(downloads: Downloads, count: Int): String {
    val stopped by downloads.stopped.collectAsState()
    val states by remember { downloads.states }.collectAsState(initial = emptyMap())
    val text = when {
        DownloadState.Downloading in states.values -> R.string.downloading_count
        stopped -> R.string.downloads_paused_count
        downloads.waitingForWifi() -> R.string.downloads_wifi_count
        else -> R.string.downloads_waiting_count
    }
    return stringResource(text, count)
}

/**
 * Downloads: the songs kept on the phone for offline listening, with Play and Shuffle. Each
 * song's menu can remove its download. Under them are the songs still waiting or downloading, which
 * can be cancelled together (with Undo), and ones that couldn't be downloaded, to try again (all at
 * once, or one from its menu) or take out.
 */
@Composable
fun DownloadsScreen(downloads: Downloads, onBack: () -> Unit, miniPlayer: @Composable () -> Unit) {
    val failed by remember {
        downloads.all.map { all -> all.values.filter { it.state == DownloadState.Failed }.map { it.track } }.distinctUntilChanged()
    }.collectAsState(initial = emptyList())
    val waiting by remember {
        downloads.all.map { all ->
            all.values.filter { it.state == DownloadState.Queued || it.state == DownloadState.Downloading }.map { it.track }
        }.distinctUntilChanged()
    }.collectAsState(initial = emptyList())
    val stopped by downloads.stopped.collectAsState()
    val trackActions = LocalTrackActions.current
    val messenger = LocalMessenger.current
    val cancelled = stringResource(R.string.downloads_cancelled)
    val undo = stringResource(R.string.undo)
    SongListScreen(
        title = stringResource(R.string.downloads),
        songs = remember { downloads.all.map { all -> all.values.filter { it.state == DownloadState.Done }.map { it.track } }.distinctUntilChanged() },
        emptyIcon = Icons.Rounded.DownloadForOffline,
        emptyTitle = stringResource(R.string.downloads_empty_title),
        emptyBody = stringResource(R.string.downloads_empty_body),
        onBack = onBack,
        miniPlayer = miniPlayer,
        below = if (failed.isEmpty() && waiting.isEmpty()) {
            null
        } else {
            {
                if (waiting.isNotEmpty()) {
                    item(key = "waiting") {
                        Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            SectionHeader(downloadsLeft(downloads, waiting.size), Modifier.weight(1f))
                            if (stopped) {
                                TextButton(onClick = downloads::resume, modifier = Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.resume)) }
                            }
                            TextButton(
                                onClick = {
                                    val taken = downloads.cancelWaiting()
                                    messenger.show(cancelled, undo) { downloads.enqueue(taken) }
                                },
                                modifier = Modifier.padding(top = 12.dp),
                            ) { Text(stringResource(R.string.cancel_all)) }
                        }
                    }
                    itemsIndexed(waiting, key = { _, track -> "waiting:${track.id}" }) { index, track ->
                        TrackRow(track, onClick = { trackActions.play(waiting, index) })
                    }
                }
                if (failed.isNotEmpty()) item(key = "failed") {
                    Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionHeader(stringResource(R.string.downloads_failed), Modifier.weight(1f))
                        TextButton(onClick = { trackActions.download(failed) }, modifier = Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.try_again)) }
                    }
                }
                itemsIndexed(failed, key = { _, track -> "failed:${track.id}" }) { index, track ->
                    TrackRow(
                        track,
                        onClick = { trackActions.play(failed, index) },
                        extraMenu = { close ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.remove_download)) },
                                leadingIcon = { Icon(Icons.Rounded.Close, null) },
                                onClick = {
                                    close()
                                    trackActions.removeDownload(track.id)
                                },
                            )
                        },
                    )
                }
            }
        },
    )
}

/**
 * Recently played: every song played, most recent first, with Play and Shuffle. Each song's menu
 * can take it out of the history, and the top bar clears it all (asking first).
 */
@Composable
fun HistoryScreen(library: Library, onBack: () -> Unit, miniPlayer: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    var clearing by remember { mutableStateOf(false) }
    SongListScreen(
        title = stringResource(R.string.recently_played),
        songs = remember { library.recentlyPlayed() },
        emptyIcon = Icons.Rounded.History,
        emptyTitle = stringResource(R.string.history_empty_title),
        emptyBody = stringResource(R.string.history_empty_body),
        onBack = onBack,
        miniPlayer = miniPlayer,
        actions = {
            IconButton(onClick = { clearing = true }) { Icon(Icons.Rounded.DeleteSweep, stringResource(R.string.history_clear)) }
        },
        extraMenu = { track, close ->
            DropdownMenuItem(
                text = { Text(stringResource(R.string.history_remove)) },
                leadingIcon = { Icon(Icons.Rounded.Close, null) },
                onClick = {
                    close()
                    scope.launch { library.forgetPlay(track.id) }
                },
            )
        },
    )
    if (clearing) {
        AlertDialog(
            onDismissRequest = { clearing = false },
            title = { Text(stringResource(R.string.history_clear)) },
            text = { Text(stringResource(R.string.history_clear_body)) },
            confirmButton = {
                TextButton(onClick = {
                    clearing = false
                    scope.launch { library.clearHistory() }
                }) { Text(stringResource(R.string.history_clear_confirm)) }
            },
            dismissButton = { TextButton(onClick = { clearing = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/**
 * A list of the library's songs under a top bar: Play and Shuffle, then the songs; tapping one
 * plays the list from it. [extraMenu] adds items to each song's menu, and [below] more under them.
 */
@Composable
fun SongListScreen(
    title: String,
    songs: Flow<List<Track>>,
    emptyIcon: ImageVector,
    emptyTitle: String,
    emptyBody: String,
    onBack: () -> Unit,
    miniPlayer: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    extraMenu: (@Composable ColumnScope.(track: Track, close: () -> Unit) -> Unit)? = null,
    below: (LazyListScope.() -> Unit)? = null,
) {
    val list by songs.collectAsState(initial = null)
    val player = LocalPlayerState.current
    val trackActions = LocalTrackActions.current
    // The title shrinks into the bar as the list scrolls, as in Siphon.
    val collapse = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(collapse.nestedScrollConnection),
        topBar = { PageTopBar(title, onBack, collapse, actions) },
        bottomBar = { Box(Modifier.navigationBarsPadding()) { miniPlayer() } },
    ) { padding ->
        val tracks = list ?: return@Scaffold
        if (tracks.isEmpty() && below == null) {
            EmptyState(emptyIcon, emptyTitle, emptyBody, Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (tracks.isNotEmpty()) {
                item(key = "play") {
                    PlayButtons(onPlay = { trackActions.play(tracks, 0) }, onShuffle = { player?.play(tracks, shuffled = true) })
                }
            }
            itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
                TrackRow(
                    track,
                    onClick = { trackActions.play(tracks, index) },
                    extraMenu = extraMenu?.let { extra ->
                        val rowMenu: @Composable ColumnScope.(() -> Unit) -> Unit = { close -> extra(this, track, close) }
                        rowMenu
                    },
                    modifier = Modifier.animateItem(),
                )
            }
            below?.invoke(this)
        }
    }
}
