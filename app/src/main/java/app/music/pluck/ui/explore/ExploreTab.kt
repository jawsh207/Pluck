package app.music.pluck.ui.explore

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.music.pluck.extract.MusicItem
import app.music.pluck.ui.components.rememberTopListState
import app.music.pluck.ui.home.ShelvesState
import app.music.pluck.ui.home.shelvesItems

/**
 * The Explore tab: YouTube Music's Explore page, as rows of new albums and singles, charts and
 * trending songs and videos. Tapping a song plays it with radio after it; albums, playlists and
 * artists open their page. Pull down to load it again; tap the tab again to go back to the top.
 */
@Composable
fun ExploreTab(shelves: ShelvesState, onOpen: (MusicItem) -> Unit, modifier: Modifier = Modifier) {
    LaunchedEffect(shelves) { shelves.load() }
    val list = rememberTopListState()
    PullToRefreshBox(
        isRefreshing = shelves.loading && shelves.shelves != null,
        onRefresh = { shelves.load(again = true) },
        modifier = modifier.fillMaxSize(),
    ) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
            shelvesItems(shelves, onOpen, alone = true)
        }
    }
}
