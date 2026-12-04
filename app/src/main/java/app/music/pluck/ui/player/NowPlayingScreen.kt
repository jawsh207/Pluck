package app.music.pluck.ui.player

import androidx.compose.foundation.background
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import app.music.pluck.player.toTrack
import app.music.pluck.ui.components.LocalLikedIds
import app.music.pluck.ui.components.LocalTrackActions
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import app.music.pluck.R
import app.music.pluck.data.formatMillis
import app.music.pluck.player.LocalPlayerState
import app.music.pluck.player.PlayerState
import app.music.pluck.player.artistUrl
import app.music.pluck.player.sourceException
import app.music.pluck.ui.components.Artwork
import app.music.pluck.ui.components.Loading

/**
 * The song playing, filling the screen: big artwork, title and artist (tap the artist to open
 * their page), a heart to like it, the seek bar with times, and shuffle, previous, play/pause,
 * next and repeat. The top bar opens the queue and a menu (add to playlist, go to artist).
 * Dragging the screen down closes it, showing the screen below as it goes. If the song can't
 * play, the reason shows under the title and play tries again. With an empty queue it closes
 * itself.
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
    val meta = item.mediaMetadata
    val track = remember(item) { item.toTrack() }
    val actions = LocalTrackActions.current
    val liked = track.id in LocalLikedIds.current
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    // Dragging the screen down slides it away to show the screen below, as Siphon's video page
    // does; let go far enough down and it closes, otherwise it springs back.
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val closeDistance = with(LocalDensity.current) { 160.dp.toPx() }
    var height by remember { mutableFloatStateOf(0f) }
    val drag = rememberDraggableState { delta -> scope.launch { offset.snapTo((offset.value + delta).coerceAtLeast(0f)) } }

    // A Surface, so text and icons take the colours meant for this background (they'd otherwise
    // default to black, which is unreadable in dark mode).
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { height = it.height.toFloat() }
            .graphicsLayer {
                translationY = offset.value
                val shrink = (offset.value / size.height).coerceIn(0f, 1f)
                shape = RoundedCornerShape((shrink * 400).coerceAtMost(32f).dp)
                clip = offset.value > 0f
            }
            .draggable(
                state = drag,
                orientation = Orientation.Vertical,
                onDragStopped = { velocity ->
                    if (offset.value > closeDistance || velocity > 2000f) {
                        offset.animateTo(height, spring(stiffness = Spring.StiffnessMediumLow))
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
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            Artwork(meta.artworkUri?.toString(), minOf(maxWidth, maxHeight), shape = RoundedCornerShape(28.dp))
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
                    error.sourceException()?.message ?: stringResource(R.string.playback_failed),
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
        FilledIconButton(
            onClick = state::togglePlay,
            modifier = Modifier.size(80.dp),
            shape = RoundedCornerShape(28.dp),
            colors = IconButtonDefaults.filledIconButtonColors(),
        ) {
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

/** The queue in play order, the current song highlighted: tap a song to play it, or remove it. */
@Composable
private fun QueueList(state: PlayerState) {
    val list = rememberLazyListState()
    // Opens with the current song near the top.
    LaunchedEffect(Unit) {
        val at = state.queue.indexOfFirst { it.index == state.currentIndex }
        if (at > 0) list.scrollToItem(at - 1)
    }
    Text(
        stringResource(R.string.queue),
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
    )
    LazyColumn(state = list, modifier = Modifier.fillMaxWidth()) {
        items(state.queue, key = { "${it.index}:${it.item.mediaId}" }) { entry ->
            val current = entry.index == state.currentIndex
            val meta = entry.item.mediaMetadata
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(if (current) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                    .clickable {
                        state.player.seekTo(entry.index, 0)
                        state.player.play()
                    }
                    .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(meta.artworkUri?.toString(), 48.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(meta.title?.toString().orEmpty(), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        meta.artist?.toString().orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!current) {
                    IconButton(onClick = { state.player.removeMediaItem(entry.index) }) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.remove_from_queue), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Box(Modifier.size(48.dp))
                }
            }
        }
    }
}
