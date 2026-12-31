package app.music.pluck.ui.collection

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.music.pluck.R
import app.music.pluck.data.Library
import app.music.pluck.extract.Collection
import app.music.pluck.extract.CollectionKind
import app.music.pluck.extract.MusicSource
import app.music.pluck.extract.NextPage
import app.music.pluck.extract.SourceException
import app.music.pluck.extract.Track
import app.music.pluck.extract.isAlbumUrl
import app.music.pluck.player.LocalPlayerState
import app.music.pluck.ui.LocalMessenger
import app.music.pluck.ui.components.Artwork
import app.music.pluck.ui.components.ErrorState
import app.music.pluck.ui.components.Loading
import app.music.pluck.ui.components.LocalTrackActions
import app.music.pluck.ui.components.PageHeader
import app.music.pluck.ui.components.PageTopBar
import app.music.pluck.ui.components.PlayButtons
import app.music.pluck.ui.components.TrackRow
import app.music.pluck.ui.components.songCountText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * An album or playlist's page: the cover, title, artist and number of songs, Play and Shuffle,
 * then the songs (numbered on albums). Tapping a song plays the list from it. Long playlists
 * load more as they're scrolled. Play uses the songs loaded so far, so it starts at once; Shuffle and
 * the top bar's download button load the rest first. Its bookmark saves it to (or takes it out of)
 * the library. The title shrinks into the bar as the page scrolls, as in Siphon.
 */
@Composable
fun CollectionScreen(url: String, states: CollectionStates, library: Library, onBack: () -> Unit, miniPlayer: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val state = remember(url) { states.of(url) }
    val player = LocalPlayerState.current
    val actions = LocalTrackActions.current
    val list = rememberLazyListState()
    val collapse = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val collection = state.collection
    val album = isAlbumUrl(url)
    val messenger = LocalMessenger.current
    val loadingRest = stringResource(R.string.loading_rest)
    val someMissing = stringResource(R.string.some_not_loaded)
    // Runs something with the whole list, loading what's left of a long one first.
    fun withAll(run: (List<Track>) -> Unit) {
        if (state.hasMore) messenger.show(loadingRest)
        state.whenAllLoaded { all ->
            run(all)
            if (state.hasMore) messenger.show(someMissing)
        }
    }
    val isSaved by remember(url) { library.isSaved(url) }.collectAsState(initial = false)

    Scaffold(
        modifier = Modifier.nestedScroll(collapse.nestedScrollConnection),
        topBar = {
            PageTopBar(collection?.title, onBack, collapse) {
                if (state.tracks.isNotEmpty()) {
                    IconButton(onClick = { withAll { actions.download(it) } }, enabled = !state.gathering) {
                        Icon(Icons.Rounded.Download, stringResource(R.string.download_all))
                    }
                }
                collection?.let { shown ->
                    IconButton(onClick = {
                        scope.launch { library.setSaved(shown, if (album) CollectionKind.Album else CollectionKind.Playlist, !isSaved) }
                    }) {
                        Icon(
                            if (isSaved) Icons.Rounded.LibraryAddCheck else Icons.Rounded.LibraryAdd,
                            stringResource(if (isSaved) R.string.remove_from_library else R.string.save_to_library),
                        )
                    }
                }
            }
        },
        bottomBar = { Box(Modifier.navigationBarsPadding()) { miniPlayer() } },
    ) { padding ->
        val error = state.error
        when {
            collection == null && error != null -> ErrorState(error, state::load, Modifier.padding(padding))
            collection == null -> Loading(Modifier.padding(padding))
            else -> {
                LaunchedEffect(list, state) {
                    snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                        .distinctUntilChanged()
                        .collect { last -> if (last >= state.tracks.size - 5 && state.error == null) state.loadMore() }
                }
                LazyColumn(Modifier.fillMaxSize().padding(padding), state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
                    item(key = "header") {
                        PageHeader(
                            artwork = { Artwork(collection.artworkUrl, 220.dp, shape = RoundedCornerShape(24.dp)) },
                            subtitle = listOfNotNull(
                                stringResource(if (album) R.string.album else R.string.playlist),
                                collection.artist,
                                songCountText(collection.trackCount),
                            ).joinToString(" · "),
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        PlayButtons(
                            onPlay = { actions.play(state.tracks, 0) },
                            onShuffle = { withAll { player?.play(it, shuffled = true) } },
                            enabled = state.tracks.isNotEmpty() && !state.gathering,
                        )
                    }
                    itemsIndexed(state.tracks, key = { index, track -> "$index:${track.id}" }) { index, track ->
                        TrackRow(track, onClick = { actions.play(state.tracks, index) }, number = if (album) index + 1 else null)
                    }
                    if (state.loadingMore) {
                        item(key = "more") {
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                        }
                    } else if (error != null) {
                        item(key = "error") {
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                TextButton(onClick = state::loadMore) { Text(stringResource(R.string.load_more_failed)) }
                            }
                        }
                    }
                    if (state.tracks.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                stringResource(R.string.collection_empty),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(24.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** How long an album or playlist opened before is shown again as it was, as CachingMusicSource keeps them. */
private const val FRESH_MS = 30 * 60_000L

/** How many further parts of a long playlist (about 100 songs each) are loaded to shuffle or download it. */
private const val MOST_PARTS = 50

/** How many albums and playlists are kept as they were. */
private const val MOST_KEPT = 8

/**
 * The albums and playlists opened lately, so going back to one finds every song that had loaded.
 * Kept for as long as the app is open ([app.music.pluck.ui.KeptLists]); loads run on its [scope].
 */
class CollectionStates(private val source: MusicSource, private val scope: CoroutineScope) {
    private class Kept(val state: CollectionState, val at: Long)

    private val kept = LinkedHashMap<String, Kept>()

    /** The album or playlist at [url] as it was left, or loading if it's new, old or couldn't be opened. */
    fun of(url: String): CollectionState {
        val now = System.currentTimeMillis()
        kept.remove(url)?.takeIf { now - it.at < FRESH_MS && !it.state.failed }?.let {
            kept[url] = it
            return it.state
        }
        val state = CollectionState(url, source, scope).also { it.load() }
        kept[url] = Kept(state, now)
        if (kept.size > MOST_KEPT) kept.remove(kept.keys.first())
        return state
    }
}

/** Loads an album or playlist and the rest of its songs as they're needed. */
@Stable
class CollectionState(private val url: String, private val source: MusicSource, private val scope: CoroutineScope) {
    /** The page's header and first songs, once loaded. */
    var collection: Collection? by mutableStateOf(null)
        private set

    /** Every song loaded so far. */
    var tracks: List<Track> by mutableStateOf(emptyList())
        private set

    /** Why the last load failed, or null. */
    var error: SourceException? by mutableStateOf(null)
        private set

    /** More songs are loading at the end of the list. */
    var loadingMore by mutableStateOf(false)
        private set

    private var next: NextPage? = null

    /** Whether the page itself couldn't be loaded, as opposed to more of its songs. */
    val failed: Boolean get() = collection == null && error != null

    /** Whether there are songs still to load. */
    val hasMore: Boolean get() = next != null

    /** The rest of the songs are being loaded, for [whenAllLoaded]. */
    var gathering by mutableStateOf(false)
        private set

    /** Loads (or reloads, after a failure) the page. */
    fun load() {
        error = null
        scope.launch {
            try {
                val loaded = source.collection(url)
                collection = loaded
                tracks = loaded.tracks.items
                next = loaded.tracks.next
            } catch (e: SourceException) {
                error = e
            }
        }
    }

    /** Loads the next part of the songs, if there is one and nothing is loading. */
    fun loadMore() {
        if (next == null || loadingMore || gathering) return
        loadingMore = true
        scope.launch { loadPart() }
    }

    /** Loads the next part, with [loadingMore] already set. */
    private suspend fun loadPart() {
        error = null
        try {
            next?.let { page ->
                val part = source.moreTracks(url, page)
                tracks = tracks + part.items
                next = part.next
            }
        } catch (e: SourceException) {
            error = e
        } finally {
            loadingMore = false
        }
    }

    /**
     * Loads the rest of the songs (up to [MOST_PARTS] more parts), then hands [then] all of them;
     * or as many as could be loaded, if it fails part way ([hasMore] says so).
     */
    fun whenAllLoaded(then: (List<Track>) -> Unit) {
        if (gathering) return
        if (next == null) return then(tracks)
        gathering = true
        scope.launch {
            try {
                // One already on its way counts too.
                snapshotFlow { loadingMore }.first { !it }
                var parts = 0
                do {
                    loadingMore = true
                    loadPart()
                } while (next != null && error == null && ++parts < MOST_PARTS)
            } finally {
                gathering = false
            }
            then(tracks)
        }
    }
}
