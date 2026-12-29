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
import app.music.pluck.extract.MusicSource
import app.music.pluck.extract.Shelf
import app.music.pluck.extract.SourceException
import app.music.pluck.ui.components.rememberTopListState
import app.music.pluck.ui.home.ShelvesState
import app.music.pluck.ui.home.shelvesItems
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * What Explore shows: YouTube Music's Explore page, then its Home page for someone without an
 * account (trending playlists, new and trending songs, mixes), which is the same for everyone. If
 * only one can be fetched, that one is shown; if neither, this throws why.
 */
suspend fun explorePage(source: MusicSource): List<Shelf> = coroutineScope {
    var failure: SourceException? = null
    suspend fun ask(load: suspend () -> List<Shelf>): List<Shelf>? = try {
        load()
    } catch (e: SourceException) {
        failure = e
        null
    }
    val home = async { ask(source::home) }
    val explore = ask(source::explore)
    val shelves = listOfNotNull(explore, home.await())
    if (shelves.isEmpty()) failure?.let { throw it }
    shelves.flatten().distinctBy { it.title }
}

/**
 * The Explore tab: what's new and popular on YouTube Music ([explorePage]), as rows of new albums
 * and singles, charts, trending songs, videos and playlists, and mixes. Tapping a song plays it with radio after it; albums, playlists and
 * artists open their page. Pull down to load it again; tap the tab again to go back to the top.
 */
@Composable
fun ExploreTab(shelves: ShelvesState, onOpen: (MusicItem) -> Unit, modifier: Modifier = Modifier) {
    LaunchedEffect(shelves) { shelves.load() }
    val list = rememberTopListState()
    PullToRefreshBox(
        isRefreshing = shelves.refreshing,
        onRefresh = shelves::reload,
        modifier = modifier.fillMaxSize(),
    ) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
            shelvesItems(shelves, onOpen, alone = true)
        }
    }
}
