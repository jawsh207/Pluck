package app.music.pluck.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.music.pluck.PluckApplication
import app.music.pluck.R
import app.music.pluck.extract.ArtistSummary
import app.music.pluck.extract.CollectionSummary
import app.music.pluck.extract.MusicItem
import app.music.pluck.extract.Track
import app.music.pluck.player.LocalPlayer
import app.music.pluck.player.LocalPlayerState
import app.music.pluck.player.PlayerState
import app.music.pluck.player.rememberPlayer
import app.music.pluck.player.rememberPlayerState
import app.music.pluck.ui.artist.ArtistScreen
import app.music.pluck.ui.collection.CollectionScreen
import app.music.pluck.ui.components.BottomBar
import app.music.pluck.ui.components.EmptyState
import app.music.pluck.ui.components.LocalTrackActions
import app.music.pluck.ui.components.MiniPlayer
import app.music.pluck.ui.components.SearchPill
import app.music.pluck.ui.components.TrackActions
import app.music.pluck.ui.player.NowPlayingScreen
import app.music.pluck.ui.search.SearchScreen

/** The tabs along the bottom, each with its outlined and filled (selected) icon. */
enum class Tab(@StringRes val label: Int, val icon: ImageVector, val selectedIcon: ImageVector) {
    Home(R.string.tab_home, Icons.Outlined.Home, Icons.Filled.Home),
    Library(R.string.tab_library, Icons.Outlined.LibraryMusic, Icons.Filled.LibraryMusic),
}

/**
 * The app's frame: a back stack of screens, Home at the bottom, with the mini player at the
 * bottom of each while something is queued. Each screen's scroll position and typed text are
 * kept while another screen covers it, and dropped when it's closed. Messages show at the bottom
 * of whichever screen is open.
 */
@Composable
fun PluckApp() {
    val app = LocalContext.current.applicationContext as PluckApplication
    val stack = rememberBackStack()
    val saved = rememberSaveableStateHolder()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val messenger = remember { Messenger(snackbar, scope) }
    val open: (Screen) -> Unit = { screen -> if (stack.last() != screen) stack.add(screen) }
    val back: () -> Unit = {
        if (stack.size > 1) {
            saved.removeState(stack.lastIndex)
            stack.removeAt(stack.lastIndex)
        }
    }
    BackHandler(enabled = stack.size > 1, onBack = back)
    // One connection to the playback service for the whole app.
    val player = rememberPlayer()
    val playerState = rememberPlayerState(player)
    val notConnected = stringResource(R.string.player_not_ready)
    val queuedNext = stringResource(R.string.queued_next)
    val queuedLast = stringResource(R.string.queued_last)
    val actions = remember(playerState) {
        object : TrackActions {
            fun withPlayer(block: (PlayerState) -> Unit) = playerState?.let(block) ?: messenger.show(notConnected)
            override fun play(tracks: List<Track>, start: Int) = withPlayer { it.play(tracks, start) }
            override fun playNext(track: Track) = withPlayer {
                it.playNext(track)
                messenger.show(queuedNext)
            }
            override fun addToQueue(track: Track) = withPlayer {
                it.addToQueue(track)
                messenger.show(queuedLast)
            }
            // Radio is added by the playback service as the last song in the queue starts.
            override fun startRadio(track: Track) = withPlayer { it.play(listOf(track)) }
            override fun openArtist(url: String) = open(Screen.Artist(url))
        }
    }
    val openItem: (MusicItem) -> Unit = { item ->
        when (item) {
            // A song on its own plays with radio after it, as on YouTube Music.
            is Track -> actions.startRadio(item)
            is CollectionSummary -> open(Screen.Collection(item.url))
            is ArtistSummary -> open(Screen.Artist(item.url))
        }
    }
    val miniPlayer: @Composable () -> Unit = { MiniPlayer(onOpen = { open(Screen.NowPlaying) }) }

    CompositionLocalProvider(
        LocalMessenger provides messenger,
        LocalPlayer provides player,
        LocalPlayerState provides playerState,
        LocalTrackActions provides actions,
    ) {
        Box(Modifier.fillMaxSize()) {
            saved.SaveableStateProvider(stack.lastIndex) {
                when (val screen = stack.last()) {
                    Screen.Home -> Home(onSearch = { open(Screen.Search) }, miniPlayer = miniPlayer)
                    Screen.Search -> SearchScreen(
                        source = app.source,
                        onBack = back,
                        onOpen = openItem,
                        miniPlayer = miniPlayer,
                    )
                    is Screen.Collection -> CollectionScreen(
                        url = screen.url,
                        source = app.source,
                        onBack = back,
                        miniPlayer = miniPlayer,
                    )
                    is Screen.Artist -> ArtistScreen(
                        url = screen.url,
                        source = app.source,
                        onBack = back,
                        onOpenCollection = { open(Screen.Collection(it.url)) },
                        miniPlayer = miniPlayer,
                    )
                    Screen.NowPlaying -> NowPlayingScreen(onBack = back, onOpenArtist = { open(Screen.Artist(it)) })
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp))
        }
    }
}

/**
 * The main screen: the search bar pinned above the current tab, the mini player and the tabs
 * along the bottom. Home invites a search for now; Library is a placeholder until liked songs,
 * playlists and history arrive.
 */
@Composable
private fun Home(onSearch: () -> Unit, miniPlayer: @Composable () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    // Back from another tab returns to Home before leaving the app.
    BackHandler(enabled = tab != Tab.Home) { tab = Tab.Home }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            // Pinned above the tabs, as in Siphon, Gallery and Contacts. The strip is opaque in
            // the background colour (status bar included) so nothing shows around the pill.
            Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
                SearchPill(onClick = onSearch, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        },
        bottomBar = {
            Column {
                miniPlayer()
                BottomBar {
                    Tab.entries.forEach { entry ->
                        ShortNavigationBarItem(
                            selected = tab == entry,
                            onClick = { tab = entry },
                            icon = { Icon(if (tab == entry) entry.selectedIcon else entry.icon, contentDescription = null) },
                            label = { Text(stringResource(entry.label)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        AnimatedContent(targetState = tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "tab") { shown ->
            when (shown) {
                Tab.Home -> EmptyState(
                    Icons.Rounded.MusicNote,
                    stringResource(R.string.home_empty_title),
                    stringResource(R.string.home_empty_body),
                    Modifier.padding(padding),
                )
                Tab.Library -> EmptyState(
                    Icons.Rounded.LibraryMusic,
                    stringResource(R.string.library_empty_title),
                    stringResource(R.string.library_empty_body),
                    Modifier.padding(padding),
                )
            }
        }
    }
}
