package app.music.pluck.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.music.pluck.R
import app.music.pluck.data.Library
import app.music.pluck.data.artistKey
import app.music.pluck.extract.MusicItem
import app.music.pluck.extract.Track
import app.music.pluck.ui.components.Card
import app.music.pluck.ui.components.EmptyState
import app.music.pluck.ui.components.ErrorState
import app.music.pluck.ui.components.LocalTrackActions
import app.music.pluck.ui.components.SectionHeader
import app.music.pluck.ui.components.ShelfRow
import app.music.pluck.ui.components.rememberTopListState

/**
 * The Home tab, made from the user's own music. At the top, what they've been listening to (Listen
 * again, On repeat, their albums and the artists they follow); under it, rows chosen from that
 * ([shelves], see ForYou): songs, artists, playlists and genres like theirs. Until they've played,
 * liked, saved, followed or added something, it says there's nothing yet, as Siphon's does. Pull
 * down to make the rows again; tap the tab again to go back to the top.
 */
@Composable
fun HomeTab(
    library: Library,
    shelves: ShelvesState,
    onOpen: (MusicItem) -> Unit,
    onOpenCollection: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Null until the library has been read, so the empty screen doesn't flash up.
    val taste by remember { library.taste() }.collectAsState(initial = null)
    val known = taste ?: return
    if (known.isEmpty) {
        EmptyState(Icons.Rounded.AutoAwesome, stringResource(R.string.home_empty_title), stringResource(R.string.home_empty_body), modifier)
        return
    }
    val recent by remember { library.recentlyPlayed(limit = 20) }.collectAsState(initial = emptyList())
    val mostPlayed by remember { library.mostPlayed(limit = 20) }.collectAsState(initial = emptyList())
    val albums by remember { library.savedCollections() }.collectAsState(initial = emptyList())
    val artists by remember { library.followedArtists() }.collectAsState(initial = emptyList())
    val actions = LocalTrackActions.current
    val basis = known.artists.take(3).map { artistKey(it.url) }
    LaunchedEffect(shelves, basis) { shelves.load(basis) }
    val list = rememberTopListState()

    PullToRefreshBox(
        isRefreshing = shelves.refreshing,
        onRefresh = shelves::reload,
        modifier = modifier.fillMaxSize(),
    ) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
            // The list keeps its place by its first visible item, so without this one, rows that
            // arrive above others would end up scrolled out of sight.
            item(key = "top") { Spacer(Modifier.height(1.dp)) }
            if (recent.isNotEmpty()) {
                item(key = "recent") {
                    // A song played again starts radio after it, as from search.
                    ShelfRow(stringResource(R.string.listen_again), recent) { item -> (item as? Track)?.let(actions::startRadio) }
                }
            }
            // On repeat shows once there are enough songs that it isn't just Listen again reordered.
            if (mostPlayed.size >= 4) {
                item(key = "repeat") {
                    ShelfRow(stringResource(R.string.on_repeat), mostPlayed) { item -> actions.play(mostPlayed, mostPlayed.indexOfFirst { it.url == item.url }) }
                }
            }
            if (albums.isNotEmpty()) {
                item(key = "albums") {
                    SectionHeader(stringResource(R.string.your_albums))
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp)) {
                        items(albums, key = { it.url }) { album ->
                            Card(album.artworkUrl, album.title, album.artist, onClick = { onOpenCollection(album.url) })
                        }
                    }
                }
            }
            if (artists.isNotEmpty()) {
                item(key = "artists") {
                    SectionHeader(stringResource(R.string.followed_artists))
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp)) {
                        items(artists, key = { it.url }) { artist ->
                            Card(artist.pictureUrl, artist.name, null, circle = true, onClick = { onOpenArtist(artist.url) })
                        }
                    }
                }
            }
            shelvesItems(shelves, onOpen, alone = false)
        }
    }
}

/**
 * [state]'s shelves as list items, with a spinner while they load and, if loading fails, the
 * reason with Try again: filling the screen when there's nothing else on it ([alone]), as a line
 * under the user's own rows otherwise.
 */
fun LazyListScope.shelvesItems(state: ShelvesState, onOpen: (MusicItem) -> Unit, alone: Boolean) {
    val shown = state.shelves
    val error = state.error
    when {
        shown != null -> itemsIndexed(shown, key = { index, shelf -> "shelf:$index:${shelf.title}" }) { _, shelf -> ShelfRow(shelf.title, shelf.items, suggested = true, onOpen) }
        error != null && alone -> item(key = "error") { ErrorState(error, { state.reload() }, Modifier.fillParentMaxSize()) }
        error != null -> item(key = "error") {
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                TextButton(onClick = { state.reload() }) { Text(stringResource(R.string.load_more_failed)) }
            }
        }
        else -> item(key = "loading") {
            Box(if (alone) Modifier.fillParentMaxSize() else Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                LoadingIndicator()
            }
        }
    }
}
