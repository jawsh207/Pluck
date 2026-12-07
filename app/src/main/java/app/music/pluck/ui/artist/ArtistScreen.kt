package app.music.pluck.ui.artist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.music.pluck.R
import app.music.pluck.extract.CollectionKind
import app.music.pluck.ui.components.LocalShowVideos
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import app.music.pluck.data.Library
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import app.music.pluck.extract.Artist
import app.music.pluck.extract.CollectionSummary
import app.music.pluck.extract.MusicSource
import app.music.pluck.extract.SourceException
import app.music.pluck.player.LocalPlayerState
import app.music.pluck.ui.components.Artwork
import app.music.pluck.ui.components.ErrorState
import app.music.pluck.ui.components.Loading
import app.music.pluck.ui.components.LocalTrackActions
import app.music.pluck.ui.components.PageHeader
import app.music.pluck.ui.components.PageTopBar
import app.music.pluck.ui.components.PlayButtons
import app.music.pluck.ui.components.SectionHeader
import app.music.pluck.ui.components.TrackRow

/**
 * An artist's page: their picture, name and subscribers, Play and Shuffle for their songs, then
 * the songs and a row of their albums. Tapping a song plays the artist's songs from it; tapping
 * an album opens it; Show all opens the list of all their songs. Follow (in the top bar) adds the
 * artist to the library. The name shrinks into the bar as the page scrolls, as in Siphon.
 */
@Composable
fun ArtistScreen(
    url: String,
    source: MusicSource,
    library: Library,
    onBack: () -> Unit,
    onOpenCollection: (CollectionSummary) -> Unit,
    miniPlayer: @Composable () -> Unit,
) {
    var artist by remember(url) { mutableStateOf<Artist?>(null) }
    var error by remember(url) { mutableStateOf<SourceException?>(null) }
    var attempt by remember(url) { mutableIntStateOf(0) }
    LaunchedEffect(url, attempt) {
        error = null
        try {
            artist = source.artist(url)
        } catch (e: SourceException) {
            error = e
        }
    }
    val player = LocalPlayerState.current
    val actions = LocalTrackActions.current
    val list = rememberLazyListState()
    val collapse = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val shown = artist
    val scope = rememberCoroutineScope()
    val following by remember(url) { library.isFollowed(url) }.collectAsState(initial = false)

    Scaffold(
        modifier = Modifier.nestedScroll(collapse.nestedScrollConnection),
        topBar = {
            PageTopBar(shown?.name, onBack, collapse) {
                shown?.let { page ->
                    if (following) {
                        OutlinedButton(
                            onClick = { scope.launch { library.setFollowed(url, page.name, page.pictureUrl, false) } },
                            modifier = Modifier.padding(end = 8.dp),
                        ) { Text(stringResource(R.string.following)) }
                    } else {
                        Button(
                            onClick = { scope.launch { library.setFollowed(url, page.name, page.pictureUrl, true) } },
                            modifier = Modifier.padding(end = 8.dp),
                        ) { Text(stringResource(R.string.follow)) }
                    }
                }
            }
        },
        bottomBar = { Box(Modifier.navigationBarsPadding()) { miniPlayer() } },
    ) { padding ->
        val failure = error
        val showVideos = LocalShowVideos.current
        when {
            shown == null && failure != null -> ErrorState(failure, { attempt++ }, Modifier.padding(padding))
            shown == null -> Loading(Modifier.padding(padding))
            else -> LazyColumn(Modifier.fillMaxSize().padding(padding), state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
                item(key = "header") {
                    PageHeader(
                        artwork = { Artwork(shown.pictureUrl, 160.dp, shape = CircleShape, person = true) },
                        subtitle = shown.audience ?: shown.subscribers?.let { stringResource(R.string.subscribers_short, it) },
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    PlayButtons(
                        onPlay = { actions.play(shown.songs, 0) },
                        onShuffle = { player?.play(shown.songs, shuffled = true) },
                        enabled = shown.songs.isNotEmpty(),
                    )
                }
                // Music videos are left out when Settings hides them.
                val songs = if (showVideos) shown.songs else shown.songs.filterNot { it.isVideo }
                if (songs.isNotEmpty()) {
                    item(key = "songs") {
                        Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            SectionHeader(stringResource(R.string.songs), Modifier.weight(1f))
                            // All their songs, as YouTube Music's own list.
                            shown.allSongsUrl?.let { all ->
                                TextButton(onClick = { onOpenCollection(CollectionSummary(all, shown.name, shown.name, null, CollectionKind.Playlist, -1)) }, modifier = Modifier.padding(top = 12.dp)) {
                                    Text(stringResource(R.string.show_all))
                                }
                            }
                        }
                    }
                    itemsIndexed(songs, key = { index, track -> "song:$index:${track.id}" }) { index, track ->
                        TrackRow(track, onClick = { actions.play(songs, index) })
                    }
                }
                if (shown.albums.isNotEmpty()) {
                    item(key = "albums") {
                        SectionHeader(stringResource(R.string.albums))
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp)) {
                            items(shown.albums, key = { it.url }) { album ->
                                AlbumCard(album, onClick = { onOpenCollection(album) })
                            }
                        }
                    }
                }
                if (shown.songs.isEmpty() && shown.albums.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            stringResource(R.string.artist_empty),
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

/** An album in the artist's row: its cover with the title under it. */
@Composable
private fun AlbumCard(album: CollectionSummary, onClick: () -> Unit) {
    Column(Modifier.width(152.dp).clickable(onClick = onClick).padding(8.dp)) {
        Artwork(album.artworkUrl, 136.dp, shape = RoundedCornerShape(16.dp))
        Spacer(Modifier.height(8.dp))
        Text(album.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
