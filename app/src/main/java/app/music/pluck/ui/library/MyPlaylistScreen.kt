package app.music.pluck.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.rememberLazyListState
import app.music.pluck.R
import app.music.pluck.data.Library
import app.music.pluck.data.moved
import app.music.pluck.data.toTrack
import app.music.pluck.player.LocalPlayerState
import app.music.pluck.ui.components.Artwork
import app.music.pluck.ui.components.EmptyState
import app.music.pluck.ui.components.LocalTrackActions
import app.music.pluck.ui.components.PageHeader
import app.music.pluck.ui.components.PageTopBar
import app.music.pluck.ui.components.PlayButtons
import app.music.pluck.ui.components.TrackRow
import kotlinx.coroutines.launch

/**
 * One of the user's own playlists: its cover (the first song's artwork), name and size, Play and
 * Shuffle, then its songs in order. Each song's menu also moves it to the top, up, down or to the
 * bottom, or takes it out. The top bar downloads its songs, and its menu renames or deletes the
 * playlist (deleting asks first, and closes the page). The name shrinks into the bar as the page
 * scrolls. As in Siphon.
 */
@Composable
fun MyPlaylistScreen(id: Long, library: Library, onBack: () -> Unit, miniPlayer: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val playlist by remember(id) { library.playlist(id) }.collectAsState(initial = null)
    val rows by remember(id) { library.playlistSongs(id) }.collectAsState(initial = emptyList())
    val tracks = remember(rows) { rows.map { it.toTrack() } }
    val player = LocalPlayerState.current
    val actions = LocalTrackActions.current
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var deleted by remember { mutableStateOf(false) }
    LaunchedEffect(deleted) { if (deleted) onBack() }
    val name = playlist?.name.orEmpty()
    val list = rememberLazyListState()
    val collapse = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(collapse.nestedScrollConnection),
        topBar = {
            PageTopBar(name, onBack, collapse) {
                if (tracks.isNotEmpty()) {
                    IconButton(onClick = { actions.download(tracks) }) { Icon(Icons.Rounded.Download, stringResource(R.string.download_all)) }
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_options)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.playlist_rename)) }, onClick = {
                            menu = false
                            renaming = true
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.playlist_delete)) }, onClick = {
                            menu = false
                            deleting = true
                        })
                    }
                }
            }
        },
        bottomBar = { Box(Modifier.navigationBarsPadding()) { miniPlayer() } },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
            item(key = "header") {
                PageHeader(
                    artwork = { Artwork(tracks.firstOrNull()?.artworkUrl, 220.dp, shape = RoundedCornerShape(24.dp)) },
                    subtitle = pluralStringResource(R.plurals.song_count, tracks.size, tracks.size.toString()),
                    modifier = Modifier.padding(top = 8.dp),
                )
                PlayButtons(
                    onPlay = { actions.play(tracks, 0) },
                    onShuffle = { player?.play(tracks, shuffled = true) },
                    enabled = tracks.isNotEmpty(),
                )
            }
            if (tracks.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        Icons.AutoMirrored.Rounded.PlaylistPlay,
                        stringResource(R.string.playlist_empty_title),
                        stringResource(R.string.playlist_empty_body),
                        Modifier.padding(top = 16.dp),
                    )
                }
            }
            itemsIndexed(rows, key = { _, row -> row.id }) { index, row ->
                fun move(to: Int) = scope.launch { library.reorder(id, moved(rows, index, to).map { it.id }) }
                TrackRow(
                    tracks[index],
                    onClick = { actions.play(tracks, index) },
                    // Moving a song slides it to its new place, and the rest make room.
                    modifier = Modifier.animateItem(),
                    extraMenu = { close ->
                        if (index > 0) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.move_top)) }, leadingIcon = { Icon(Icons.Rounded.VerticalAlignTop, null) }, onClick = {
                                close()
                                move(0)
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.move_up)) }, leadingIcon = { Icon(Icons.Rounded.ArrowUpward, null) }, onClick = {
                                close()
                                move(index - 1)
                            })
                        }
                        if (index < rows.lastIndex) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.move_down)) }, leadingIcon = { Icon(Icons.Rounded.ArrowDownward, null) }, onClick = {
                                close()
                                move(index + 1)
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.move_bottom)) }, leadingIcon = { Icon(Icons.Rounded.VerticalAlignBottom, null) }, onClick = {
                                close()
                                move(rows.lastIndex)
                            })
                        }
                        DropdownMenuItem(text = { Text(stringResource(R.string.playlist_remove)) }, leadingIcon = { Icon(Icons.Rounded.Close, null) }, onClick = {
                            close()
                            scope.launch { library.removeRow(id, row.id) }
                        })
                    },
                )
            }
        }
    }

    if (renaming) {
        NameDialog(stringResource(R.string.playlist_rename), name, onConfirm = { scope.launch { library.renamePlaylist(id, it) } }, onDismiss = { renaming = false })
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.playlist_delete)) },
            text = { Text(stringResource(R.string.playlist_delete_body, name)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    scope.launch {
                        library.deletePlaylist(id)
                        deleted = true
                    }
                }) { Text(stringResource(R.string.playlist_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
