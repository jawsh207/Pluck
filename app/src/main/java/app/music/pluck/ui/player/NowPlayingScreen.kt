package app.music.pluck.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.media3.common.Player
import app.music.pluck.PluckApplication
import app.music.pluck.R
import app.music.pluck.data.formatMillis
import app.music.pluck.player.LocalPlayerState
import app.music.pluck.player.PlayerState
import app.music.pluck.player.artistUrl
import app.music.pluck.player.lookupProblem
import app.music.pluck.player.toTrack
import app.music.pluck.ui.components.Artwork
import app.music.pluck.ui.components.Loading
import app.music.pluck.ui.components.LocalDownloads
import app.music.pluck.ui.components.LocalLikedIds
import app.music.pluck.ui.components.LocalMiniPlayerSpot
import app.music.pluck.ui.components.LocalTrackActions
import kotlinx.coroutines.launch

/**
 * The song playing, filling the screen: big artwork (or its lyrics, from the top bar's lyrics
 * button), title and artist (tap the artist to open their page), a heart to like it, the seek bar
 * with times, and shuffle, previous, play/pause, next and repeat. The top bar opens the queue
 * (where songs can be dragged into a new order) and a menu: add to playlist, download, sleep
 * timer, go to artist. Dragging the screen down shrinks it into the mini player's artwork, as
 * Siphon's video page shrinks into its mini player, and closes it. If the song can't play, the
 * reason shows under the title and play tries again. With an empty queue it closes itself.
 */
@Composable
fun NowPlayingScreen(onBack: () -> Unit, onOpenArtist: (String) -> Unit) {
    val state = LocalPlayerState.current
    if (state == null) {
        Loading()
        return
    }
    val item = state.current
    LaunchedEffect(item == null) { if (item == null) onBack() }
    if (item == null) return
    val app = LocalContext.current.applicationContext as PluckApplication
    val meta = item.mediaMetadata
    val track = remember(item) { item.toTrack() }
    val actions = LocalTrackActions.current
    val liked = track.id in LocalLikedIds.current
    val downloaded = LocalDownloads.current[track.id] != null
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    // Dragging the screen down shrinks it into the mini player's artwork (or slides it away when
    // there's no mini player to go to); let go far enough down and it closes, otherwise it springs
    // back.
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val spot = LocalMiniPlayerSpot.current?.bounds
    val screenHeight = LocalContext.current.resources.displayMetrics.heightPixels.toFloat()
    val travel = (spot?.top ?: screenHeight).coerceAtLeast(1f)
    val drag = rememberDraggableState { delta -> scope.launch { offset.snapTo((offset.value + delta).coerceIn(0f, travel)) } }

    // A Surface, so text and icons take the colours meant for this background.
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val f = (offset.value / travel).coerceIn(0f, 1f)
                if (spot == null) {
                    translationY = offset.value
                } else {
                    // The whole screen moves and shrinks onto the mini player's artwork.
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = lerp(1f, spot.width / size.width, f)
                    scaleY = lerp(1f, spot.height / size.height, f)
                    translationX = lerp(0f, spot.left, f)
                    translationY = lerp(0f, spot.top, f)
                    alpha = 1f - 0.6f * f
                }
                shape = RoundedCornerShape((f * 400).coerceAtMost(32f).dp)
                clip = f > 0f
            }
            .draggable(
                state = drag,
                orientation = Orientation.Vertical,
                onDragStopped = { velocity ->
                    if (offset.value > travel * 0.25f || velocity > 2000f) {
                        offset.animateTo(travel, spring(stiffness = Spring.StiffnessMediumLow))
                        onBack()
                    } else {
                        offset.animateTo(0f, spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium))
                    }
                },
            ),
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.close_player)) }
                Text(
                    stringResource(R.string.now_playing),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                IconToggleButton(checked = showLyrics, onCheckedChange = { showLyrics = it }) {
                    Icon(
                        Icons.Rounded.Lyrics,
                        stringResource(R.string.lyrics),
                        tint = if (showLyrics) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { showQueue = true }) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(R.string.queue)) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_options)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.add_to_playlist)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                            onClick = {
                                menu = false
                                actions.addToPlaylist(track)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(if (downloaded) R.string.remove_download else R.string.download)) },
                            leadingIcon = { Icon(if (downloaded) Icons.Rounded.DeleteOutline else Icons.Rounded.Download, null) },
                            onClick = {
                                menu = false
                                if (downloaded) actions.removeDownload(track.id) else actions.download(listOf(track))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(sleepLabel(app)) },
                            leadingIcon = { Icon(Icons.Rounded.Bedtime, null) },
                            onClick = {
                                menu = false
                                showSleep = true
                            },
                        )
                        track.artistUrl?.let { url ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.go_to_artist)) },
                                leadingIcon = { Icon(Icons.Rounded.Person, null) },
                                onClick = {
                                    menu = false
                                    onOpenArtist(url)
                                },
                            )
                        }
                    }
                }
            }
            AnimatedContent(
                targetState = showLyrics,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                label = "artworkOrLyrics",
            ) { lyrics ->
                if (lyrics) {
                    LyricsView(app, track, state, Modifier.fillMaxSize())
                } else {
                    BoxWithConstraints(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Artwork(meta.artworkUri?.toString(), minOf(maxWidth, maxHeight), shape = RoundedCornerShape(28.dp))
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(meta.title?.toString().orEmpty(), style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val artistUrl = item.artistUrl
                        Text(
                            meta.artist?.toString().orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = if (artistUrl != null) Modifier.clickable { onOpenArtist(artistUrl) } else Modifier,
                        )
                    }
                    IconToggleButton(checked = liked, onCheckedChange = { actions.setLiked(track, it) }) {
                        Icon(
                            if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            stringResource(if (liked) R.string.unlike else R.string.like),
                            tint = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                state.error?.let { error ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        error.lookupProblem() ?: stringResource(R.string.playback_failed_code, error.errorCode),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(16.dp))
                SeekBar(state)
                Spacer(Modifier.height(8.dp))
                Controls(state)
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showQueue) {
        ModalBottomSheet(onDismissRequest = { showQueue = false }) { QueueList(state) }
    }
    if (showSleep) {
        SleepTimerDialog(app.sleepTimer, onDismiss = { showSleep = false })
    }
}

/** "Sleep timer", or how long it has left when one is running. */
@Composable
private fun sleepLabel(app: PluckApplication): String {
    val timer = app.sleepTimer
    val end = timer.endsAt
    return when {
        timer.atEndOfSong -> stringResource(R.string.sleep_end_of_song_on)
        end != null -> stringResource(R.string.sleep_minutes_left, ((end - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1))
        else -> stringResource(R.string.sleep_timer)
    }
}

/** The seek bar, with the time so far and the song's length; dragging previews, letting go seeks. */
@Composable
private fun SeekBar(state: PlayerState) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs
    val fraction = dragging ?: if (duration > 0) (state.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Slider(
        value = fraction,
        onValueChange = { dragging = it },
        onValueChangeFinished = {
            dragging?.let { if (duration > 0) state.player.seekTo((it * duration).toLong()) }
            dragging = null
        },
        enabled = duration > 0,
    )
    Row(Modifier.fillMaxWidth()) {
        Text(
            formatMillis(if (dragging != null) (fraction * duration).toLong() else state.positionMs),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            if (duration > 0) formatMillis(duration) else "",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Shuffle, previous, play/pause, next and repeat, with the active modes highlighted. */
@Composable
private fun Controls(state: PlayerState) {
    val active = MaterialTheme.colorScheme.primary
    val idle = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { state.player.shuffleModeEnabled = !state.shuffle }) {
            Icon(Icons.Rounded.Shuffle, stringResource(R.string.shuffle), tint = if (state.shuffle) active else idle)
        }
        IconButton(onClick = { state.player.seekToPrevious() }, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Rounded.SkipPrevious, stringResource(R.string.previous), Modifier.size(36.dp))
        }
        FilledIconButton(onClick = state::togglePlay, modifier = Modifier.size(80.dp), shape = RoundedCornerShape(28.dp)) {
            if (state.playWhenReady && state.error == null) {
                Icon(Icons.Rounded.Pause, stringResource(R.string.pause), Modifier.size(40.dp))
            } else {
                Icon(Icons.Rounded.PlayArrow, stringResource(R.string.play), Modifier.size(40.dp))
            }
        }
        IconButton(onClick = { state.player.seekToNext() }, enabled = state.player.hasNextMediaItem(), modifier = Modifier.size(56.dp)) {
            Icon(Icons.Rounded.SkipNext, stringResource(R.string.next), Modifier.size(36.dp))
        }
        IconButton(onClick = state::cycleRepeat) {
            Icon(
                if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                stringResource(R.string.repeat),
                tint = if (state.repeatMode == Player.REPEAT_MODE_OFF) idle else active,
            )
        }
    }
}
