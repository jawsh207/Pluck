package app.music.pluck.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.music.pluck.R
import app.music.pluck.data.moved
import app.music.pluck.player.PlayerState
import app.music.pluck.player.QueueEntry
import app.music.pluck.ui.components.Artwork

/**
 * The queue in play order, the current song highlighted: tap a song to play it, take it out with
 * its cross, or drag it by its handle to a new place (with shuffle off, when the order is the
 * queue's own). The dragged song follows the finger and the others make room; letting go moves it
 * in the player's queue.
 */
@Composable
fun QueueList(state: PlayerState) {
    val list = rememberLazyListState()
    // While dragging: the queue as it's being rearranged, which song is held, and how far it's
    // been pulled from where it now sits.
    var order by remember(state.queue) { mutableStateOf(state.queue) }
    var held by remember(state.queue) { mutableStateOf<QueueEntry?>(null) }
    var pull by remember(state.queue) { mutableFloatStateOf(0f) }
    // How tall a row is; they're all the same.
    var rowHeight by remember { mutableFloatStateOf(0f) }
    val canMove = !state.shuffle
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
        itemsIndexed(order, key = { _, entry -> "${entry.index}:${entry.item.mediaId}" }) { position, entry ->
            val current = entry.index == state.currentIndex
            val dragging = held == entry
            val meta = entry.item.mediaMetadata
            Row(
                Modifier
                    .then(if (dragging) Modifier.zIndex(1f).graphicsLayer { translationY = pull; shadowElevation = 8f } else Modifier.animateItem())
                    .fillMaxWidth()
                    .onSizeChanged { rowHeight = it.height.toFloat() }
                    .background(if (current || dragging) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                    .clickable {
                        state.player.seekTo(entry.index, 0)
                        state.play()
                    }
                    .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (canMove) {
                    Icon(
                        Icons.Rounded.DragHandle,
                        stringResource(R.string.drag_to_move),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(48.dp).pointerInput(entry, state.queue) {
                            detectDragGestures(
                                onDragStart = {
                                    held = entry
                                    pull = 0f
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    pull += amount.y
                                    // Past half a row, the held song swaps places with its neighbour.
                                    val from = order.indexOf(entry)
                                    if (rowHeight <= 0f) return@detectDragGestures
                                    if (pull > rowHeight / 2 && from < order.lastIndex) {
                                        order = moved(order, from, from + 1)
                                        pull -= rowHeight
                                    } else if (pull < -rowHeight / 2 && from > 0) {
                                        order = moved(order, from, from - 1)
                                        pull += rowHeight
                                    }
                                },
                                onDragEnd = {
                                    val to = order.indexOf(entry)
                                    val from = state.queue.indexOf(entry)
                                    held = null
                                    pull = 0f
                                    // In play order with shuffle off, a song's place is its index.
                                    if (from >= 0 && to >= 0 && from != to) state.player.moveMediaItem(from, to)
                                },
                                onDragCancel = {
                                    held = null
                                    pull = 0f
                                    order = state.queue
                                },
                            )
                        }.padding(12.dp),
                    )
                } else {
                    Spacer(Modifier.width(12.dp))
                }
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
            if (position == order.lastIndex) Spacer(Modifier.padding(bottom = 16.dp))
        }
    }
}
