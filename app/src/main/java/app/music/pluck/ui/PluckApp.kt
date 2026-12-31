package app.music.pluck.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import app.music.pluck.LocalIncomingShortcut
import app.music.pluck.PluckApplication
import app.music.pluck.R
import app.music.pluck.Shortcut
import app.music.pluck.data.DownloadState
import app.music.pluck.data.ForYou
import app.music.pluck.data.ForYouTitles
import app.music.pluck.data.Library
import app.music.pluck.extract.ArtistSummary
import app.music.pluck.extract.CollectionSummary
import app.music.pluck.extract.MusicItem
import app.music.pluck.extract.SourceException
import app.music.pluck.extract.Track
import app.music.pluck.player.LocalPlayer
import app.music.pluck.player.LocalPlayerState
import app.music.pluck.player.PlayerState
import app.music.pluck.player.rememberPlayer
import app.music.pluck.player.rememberPlayerState
import app.music.pluck.player.savedQueueOf
import app.music.pluck.ui.artist.ArtistScreen
import app.music.pluck.ui.collection.CollectionScreen
import app.music.pluck.ui.collection.CollectionStates
import app.music.pluck.ui.components.BottomBar
import app.music.pluck.ui.components.ItemMenuSheet
import app.music.pluck.ui.components.ItemMenuTarget
import app.music.pluck.ui.components.LocalDownloads
import app.music.pluck.ui.components.LocalHidden
import app.music.pluck.ui.components.LocalItemMenu
import app.music.pluck.ui.components.LocalLikedIds
import app.music.pluck.ui.components.LocalMiniPlayerSpot
import app.music.pluck.ui.components.LocalScrollToTop
import app.music.pluck.ui.components.LocalShowVideos
import app.music.pluck.ui.components.LocalTrackActions
import app.music.pluck.ui.components.MiniPlayer
import app.music.pluck.ui.components.MiniPlayerPull
import app.music.pluck.ui.components.MiniPlayerSpot
import app.music.pluck.ui.components.SearchPill
import app.music.pluck.ui.components.TrackActions
import app.music.pluck.ui.explore.ExploreTab
import app.music.pluck.ui.explore.explorePage
import app.music.pluck.ui.home.HomeTab
import app.music.pluck.ui.home.ShelvesState
import app.music.pluck.ui.library.AddToPlaylistSheet
import app.music.pluck.ui.library.AutoPlaylistScreen
import app.music.pluck.ui.library.DownloadsScreen
import app.music.pluck.ui.library.HistoryScreen
import app.music.pluck.ui.library.LibraryTab
import app.music.pluck.ui.library.LikedScreen
import app.music.pluck.ui.library.MyPlaylistScreen
import app.music.pluck.ui.player.NowPlayingScreen
import app.music.pluck.ui.search.SearchScreen
import app.music.pluck.ui.search.SearchState
import app.music.pluck.ui.settings.EqualizerScreen
import app.music.pluck.ui.settings.SettingsScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Downloading this many songs or more at once is asked about first. */
private const val ASK_ABOVE = 25

/** The tabs along the bottom, each with its outlined and filled (selected) icon. */
enum class Tab(@StringRes val label: Int, val icon: ImageVector, val selectedIcon: ImageVector) {
    Home(R.string.tab_home, Icons.Outlined.Home, Icons.Filled.Home),
    Explore(R.string.tab_explore, Icons.Outlined.Explore, Icons.Filled.Explore),
    Library(R.string.tab_library, Icons.Outlined.LibraryMusic, Icons.Filled.LibraryMusic),
}

/**
 * The app's frame, the same as Siphon's: a back stack of screens, Home at the bottom, which slide
 * and fade on springs as they open and close, and shrink to follow the back gesture (predictive
 * back). Now playing rises over the screen it was opened from, which stays drawn underneath, so
 * dragging it down (or the back gesture) shows that screen. The mini player sits at the bottom of
 * each screen while something is queued. Each screen's scroll position and typed text are kept
 * while another screen covers it, and dropped when it's closed. Messages show at the bottom of
 * whichever screen is open.
 */
@Composable
fun PluckApp() {
    val context = LocalContext.current
    val app = context.applicationContext as PluckApplication
    val library = app.library
    val stack = rememberBackStack()
    val saved = rememberSaveableStateHolder()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val messenger = remember { Messenger(snackbar, scope) }
    val open: (Screen) -> Unit = { screen -> if (stack.last() != screen) stack.add(screen) }
    val back: () -> Unit = {
        if (stack.size > 1) {
            saved.removeState(entryKey(stack.lastIndex, stack.last()))
            stack.removeAt(stack.lastIndex)
        }
    }
    // The back gesture shrinks the screen as it's dragged (Android's predictive back), then closes
    // it; letting go early puts it back. Screens' own Back handling (closing a sheet, leaving
    // search's suggestions) comes first.
    var backProgress by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(enabled = stack.size > 1) { events ->
        try {
            events.collect { backProgress = it.progress }
            back()
        } finally {
            backProgress = 0f
        }
    }
    // One connection to the playback service for the whole app.
    val player = rememberPlayer()
    val playerState = rememberPlayerState(player)
    val likedIds by remember { library.likedIds() }.collectAsState(initial = emptySet())
    var addingToPlaylist by remember { mutableStateOf<Track?>(null) }
    // The card whose menu is open, from a long press on it.
    var itemMenu by remember { mutableStateOf<ItemMenuTarget?>(null) }
    val hidden by app.notInterested.hidden.collectAsState()
    // Pulled down with no connection, say: the rows shown stay, and this says why nothing changed.
    val refreshFailed: (SourceException) -> Unit = { messenger.show(context.getString(R.string.refresh_failed, it.message.orEmpty())) }
    // Home's rows (made from the user's music) and Explore's (YouTube Music's own), kept while the
    // app runs so switching tabs or screens doesn't reload them, and on the phone so the next
    // launch shows them at once.
    val homeShelves = remember {
        val forYou = ForYou(
            app.source,
            ForYouTitles(
                songs = context.getString(R.string.for_you_songs),
                artists = context.getString(R.string.for_you_artists),
                playlists = context.getString(R.string.for_you_playlists),
                moreFrom = { context.getString(R.string.for_you_more_from, it) },
                like = { context.getString(R.string.for_you_like, it) },
                genre = { context.getString(R.string.for_you_genre, it) },
            ),
        )
        ShelvesState("for-you", app.shelfCache, { forYou.make(library.taste().first(), library.ownPlaylists(5), app.notInterested.current()) }, scope, freshFor = 3 * 60 * 60_000L, onRefreshFailed = refreshFailed)
    }
    val exploreShelves = remember { ShelvesState("explore-page", app.shelfCache, { explorePage(app.source) }, scope, freshFor = 30 * 60_000L, onRefreshFailed = refreshFailed) }
    // Search results and the albums and playlists opened lately, kept here so coming back to one
    // finds everything that had loaded, at the same place.
    val searchState = remember { SearchState(app.source, scope) }
    val collectionStates = remember { CollectionStates(app.source, scope) }
    val notConnected = stringResource(R.string.player_not_ready)
    val queuedNext = stringResource(R.string.queued_next)
    val queuedLast = stringResource(R.string.queued_last)
    val likedMessage = stringResource(R.string.added_to_liked)
    // Downloading a lot at once is asked about first; these are the songs, while it is.
    var askingToDownload by remember { mutableStateOf<List<Track>?>(null) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val startDownload: (List<Track>) -> Unit = { tracks ->
        // Once, for the notification that shows how many songs are left; they download either way.
        if (!app.playerPrefs.askedNotifications && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            app.playerPrefs.askedNotifications = true
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        app.downloads.enqueue(tracks)
        messenger.show(context.resources.getQuantityString(R.plurals.downloading_songs, tracks.size, tracks.size))
    }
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
            override fun setLiked(track: Track, like: Boolean) {
                scope.launch { library.setLiked(track, like) }
                if (like) messenger.show(likedMessage)
            }
            override fun addToPlaylist(track: Track) {
                addingToPlaylist = track
            }
            override fun download(tracks: List<Track>) {
                val here = app.downloads.all.value
                val new = tracks.distinctBy { it.id }.filter { here[it.id] == null || here[it.id]?.state == DownloadState.Failed }
                if (new.size >= ASK_ABOVE) askingToDownload = new else startDownload(tracks)
            }
            override fun removeDownload(videoId: String) = app.downloads.remove(videoId)
        }
    }
    val downloaded by remember { app.downloads.states }.collectAsState(initial = emptyMap())
    val miniPlayerSpot = remember { MiniPlayerSpot() }
    val openItem: (MusicItem) -> Unit = { item ->
        when (item) {
            // A song on its own plays with radio after it, as on YouTube Music.
            is Track -> actions.startRadio(item)
            is CollectionSummary -> open(Screen.Collection(item.url))
            is ArtistSummary -> open(Screen.Artist(item.url))
        }
    }
    // Now playing between full size and the mini player, whichever way it's going.
    val pull = remember { ScreenPull(scope) }
    // Opens Now playing. If it's still on its way down into the mini player, it comes back up.
    val openNowPlaying: () -> Unit = {
        if (stack.last() == Screen.NowPlaying) {
            pull.expand()
        } else {
            pull.reset()
            open(Screen.NowPlaying)
        }
    }
    // Only while it's on top: Back may already have closed it as it was shrinking.
    val closeNowPlaying: () -> Unit = { if (stack.last() == Screen.NowPlaying) back() }
    val miniPull = remember {
        object : MiniPlayerPull {
            override fun start() {
                if (stack.last() != Screen.NowPlaying) pull.startOpening { open(Screen.NowPlaying) }
            }
            override fun drag(amount: Float) = pull.drag(amount)
            override fun release(far: Float, velocity: Float) = pull.releaseOpening(far, velocity, closeNowPlaying)
            override fun interrupted() = pull.expand()
        }
    }
    val playerClosed = stringResource(R.string.player_closed)
    val undo = stringResource(R.string.undo)
    // Closes the player, with Undo bringing the queue back where it was.
    val closePlayer: () -> Unit = {
        playerState?.let { state ->
            val queue = savedQueueOf(state.player)
            val playing = state.playWhenReady
            state.close()
            if (queue != null) messenger.show(playerClosed, undo) { app.reopenQueue?.invoke(queue, playing) }
        }
    }
    val miniPlayer: @Composable () -> Unit = { MiniPlayer(onOpen = openNowPlaying, onClose = closePlayer, pull = miniPull) }

    // An icon shortcut the app was opened with. Keep listening waits for the player to connect.
    val incoming = LocalIncomingShortcut.current
    val shortcut by incoming.collectAsState()
    val nothingToResume = stringResource(R.string.resume_nothing)
    LaunchedEffect(shortcut, playerState) {
        when (shortcut) {
            Shortcut.Search -> open(Screen.Search)
            Shortcut.Liked -> open(Screen.Liked)
            Shortcut.Resume -> {
                val state = playerState ?: return@LaunchedEffect
                if (state.player.mediaItemCount == 0) {
                    messenger.show(nothingToResume)
                } else {
                    val stopped = !state.player.playWhenReady || state.player.playerError != null || state.player.playbackState == Player.STATE_ENDED
                    if (stopped) state.togglePlay()
                    openNowPlaying()
                }
            }
            null -> return@LaunchedEffect
        }
        incoming.value = null
    }

    // What each kind of screen shows.
    val screenContent: @Composable (Screen) -> Unit = { screen ->
        when (screen) {
            Screen.Home -> Home(
                app = app,
                library = library,
                homeShelves = homeShelves,
                exploreShelves = exploreShelves,
                onSearch = { open(Screen.Search) },
                onSettings = { open(Screen.Settings) },
                onOpen = open,
                onOpenItem = openItem,
                miniPlayer = miniPlayer,
            )
            Screen.Search -> SearchScreen(state = searchState, source = app.source, library = library, onBack = back, onOpen = openItem, miniPlayer = miniPlayer)
            Screen.Settings -> SettingsScreen(app, onBack = back, onEqualizer = { open(Screen.Equalizer) })
            Screen.Equalizer -> EqualizerScreen(app, onBack = back)
            Screen.Downloads -> DownloadsScreen(app.downloads, onBack = back, miniPlayer = miniPlayer)
            is Screen.Collection -> CollectionScreen(url = screen.url, states = collectionStates, library = library, onBack = back, miniPlayer = miniPlayer)
            is Screen.Artist -> ArtistScreen(
                url = screen.url,
                source = app.source,
                library = library,
                onBack = back,
                onOpenCollection = { open(Screen.Collection(it.url)) },
                miniPlayer = miniPlayer,
            )
            Screen.NowPlaying -> NowPlayingScreen(pull, onBack = closeNowPlaying, onOpenArtist = { open(Screen.Artist(it)) })
            Screen.Liked -> LikedScreen(library, onBack = back, miniPlayer = miniPlayer)
            Screen.History -> HistoryScreen(library, onBack = back, miniPlayer = miniPlayer)
            is Screen.Automatic -> AutoPlaylistScreen(screen.which, library, onBack = back, miniPlayer = miniPlayer)
            is Screen.MyPlaylist -> MyPlaylistScreen(screen.id, library, onBack = back, miniPlayer = miniPlayer)
        }
    }

    CompositionLocalProvider(
        LocalMessenger provides messenger,
        LocalPlayer provides player,
        LocalPlayerState provides playerState,
        LocalTrackActions provides actions,
        LocalLikedIds provides likedIds,
        LocalDownloads provides downloaded,
        LocalShowVideos provides app.showVideos.value,
        LocalMiniPlayerSpot provides miniPlayerSpot,
        LocalHidden provides hidden,
        LocalItemMenu provides { itemMenu = it },
    ) {
        Box(Modifier.fillMaxSize()) {
            // Now playing is drawn over the screen it was opened from, which stays underneath.
            val overlay = stack.last() == Screen.NowPlaying && stack.size > 1
            val baseIndex = if (overlay) stack.lastIndex - 1 else stack.lastIndex
            // It shrinks onto the mini player's artwork, or slides off without one.
            pull.height = (miniPlayerSpot.bounds?.top ?: LocalWindowInfo.current.containerSize.height.toFloat()).coerceAtLeast(1f)
            AnimatedContent(
                targetState = baseIndex to stack[baseIndex],
                contentKey = { (index, screen) -> entryKey(index, screen) },
                transitionSpec = { screenTransition(initialState, targetState) },
                label = "screen",
            ) { (index, screen) ->
                Box(Modifier.fillMaxSize().followBack(if (index == stack.lastIndex) backProgress else 0f)) {
                    CompositionLocalProvider(LocalOnTop provides (index == stack.lastIndex)) {
                        saved.SaveableStateProvider(entryKey(index, screen)) { screenContent(screen) }
                    }
                }
            }
            // Now playing over it: rises from below when opened, drops away when closed, and
            // follows the back gesture (it follows a drag by itself).
            var lastSize by remember { mutableIntStateOf(stack.size) }
            val grew = stack.size > lastSize
            SideEffect { lastSize = stack.size }
            AnimatedContent(
                targetState = if (overlay) stack.lastIndex to stack.last() else null,
                contentKey = { entry -> entry?.let { (index, screen) -> entryKey(index, screen) } },
                transitionSpec = {
                    val slide = spring<IntOffset>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                    val fade = spring<Float>(stiffness = Spring.StiffnessMedium)
                    when {
                        // Dragged away, already in the mini player, or pulled up out of it.
                        pull.closing || pull.opening -> EnterTransition.None togetherWith ExitTransition.None
                        initialState == null && grew -> (slideInVertically(slide) { it / 3 } + fadeIn(fade)) togetherWith ExitTransition.None
                        initialState == null -> fadeIn(fade) togetherWith ExitTransition.None
                        targetState == null && !grew -> EnterTransition.None togetherWith (slideOutVertically(slide) { it / 3 } + fadeOut(fade))
                        else -> fadeIn(fade) togetherWith fadeOut(fade)
                    }.using(SizeTransform(clip = false))
                },
                label = "nowPlaying",
            ) { entry ->
                val (index, screen) = entry ?: return@AnimatedContent
                Box(Modifier.fillMaxSize().followBack(if (index == stack.lastIndex) backProgress else 0f)) {
                    saved.SaveableStateProvider(entryKey(index, screen)) { screenContent(screen) }
                }
            }
            // Above the mini player on the screens without tabs, so a message doesn't cover it.
            val raise = if (stack.last() != Screen.Home && miniPlayerSpot.bounds != null && !overlay) 80.dp else 0.dp
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = raise).padding(16.dp))
        }
        itemMenu?.let { ItemMenuSheet(it, app, onDismiss = { itemMenu = null }) }
        askingToDownload?.let { tracks ->
            AlertDialog(
                onDismissRequest = { askingToDownload = null },
                title = { Text(pluralStringResource(R.plurals.download_many_title, tracks.size, tracks.size)) },
                text = { Text(stringResource(if (app.playerPrefs.wifiOnlyDownloads) R.string.download_many_wifi else R.string.download_many_any)) },
                confirmButton = {
                    TextButton(onClick = {
                        askingToDownload = null
                        startDownload(tracks)
                    }) { Text(stringResource(R.string.download)) }
                },
                dismissButton = { TextButton(onClick = { askingToDownload = null }) { Text(stringResource(R.string.cancel)) } },
            )
        }
        addingToPlaylist?.let { track ->
            AddToPlaylistSheet(library, track, onDismiss = { addingToPlaylist = null })
        }
    }
}

/**
 * The main screen, as in Siphon: the search bar pinned above the current tab (ending with the
 * Settings gear), the mini player and the tabs along the bottom: Home, Explore and Library, which
 * can also be swiped between. Tapping the open tab again takes it back to the top.
 */
@Composable
private fun Home(
    app: PluckApplication,
    library: Library,
    homeShelves: ShelvesState,
    exploreShelves: ShelvesState,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onOpen: (Screen) -> Unit,
    onOpenItem: (MusicItem) -> Unit,
    miniPlayer: @Composable () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    val tabs = Tab.entries
    // Back from another tab returns to Home before leaving the app.
    BackHandler(enabled = tab != Tab.Home && LocalOnTop.current) { tab = Tab.Home }
    // The tabs sit side by side and can be swiped between. [tab] follows a swipe once it settles;
    // a tap on the bar (or Back) slides the pager to the tab chosen.
    val pager = rememberPagerState(initialPage = tabs.indexOf(tab)) { tabs.size }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page -> tab = tabs[page] }
    }
    LaunchedEffect(tab) {
        val page = tabs.indexOf(tab)
        if (page != pager.currentPage) pager.animateScrollToPage(page)
    }
    // How many times each tab has been tapped again while open (see LocalScrollToTop).
    val reselected = remember { mutableStateMapOf<Tab, Int>() }
    // While a swipe is under way, the bar already shows where it's heading.
    val shownTab = if (pager.isScrollInProgress) tabs.getOrElse(pager.targetPage) { tab } else tab
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            // Pinned above the tabs, as in Siphon, Gallery and Contacts. The strip is opaque in
            // the background colour (status bar included) so nothing shows around the pill.
            Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
                SearchPill(
                    onClick = onSearch,
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    trailing = { IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, stringResource(R.string.settings)) } },
                )
            }
        },
        bottomBar = {
            Column {
                miniPlayer()
                BottomBar {
                    tabs.forEach { entry ->
                        ShortNavigationBarItem(
                            selected = shownTab == entry,
                            // Tapping the open tab again takes its list back to the top.
                            onClick = { if (entry == tab && !pager.isScrollInProgress) reselected[entry] = (reselected[entry] ?: 0) + 1 else tab = entry },
                            icon = { Icon(if (shownTab == entry) entry.selectedIcon else entry.icon, contentDescription = null) },
                            label = { Text(stringResource(entry.label)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        HorizontalPager(state = pager, key = { tabs[it] }, modifier = Modifier.fillMaxSize()) { page ->
            CompositionLocalProvider(LocalScrollToTop provides (reselected[tabs[page]] ?: 0)) {
                when (tabs[page]) {
                    Tab.Home -> HomeTab(
                        library = library,
                        shelves = homeShelves,
                        onOpen = onOpenItem,
                        onOpenCollection = { onOpen(Screen.Collection(it)) },
                        onOpenArtist = { onOpen(Screen.Artist(it)) },
                        modifier = Modifier.padding(padding),
                    )
                    Tab.Explore -> ExploreTab(shelves = exploreShelves, onOpen = onOpenItem, modifier = Modifier.padding(padding))
                    Tab.Library -> LibraryTab(
                        library = library,
                        importer = app.playlistImport,
                        downloads = app.downloads,
                        onOpenLiked = { onOpen(Screen.Liked) },
                        onOpenHistory = { onOpen(Screen.History) },
                        onOpenDownloads = { onOpen(Screen.Downloads) },
                        onOpenAutomatic = { onOpen(Screen.Automatic(it)) },
                        onOpenPlaylist = { onOpen(Screen.MyPlaylist(it)) },
                        onOpenCollection = { onOpen(Screen.Collection(it)) },
                        onOpenArtist = { onOpen(Screen.Artist(it)) },
                        modifier = Modifier.padding(padding),
                    )
                }
            }
        }
    }
}

/**
 * How one screen gives way to the next, on springs from the theme's expressive motion, as in
 * Siphon: opening a screen slides it in from the end and nudges the old one the other way;
 * closing reverses it.
 */
private fun AnimatedContentTransitionScope<Pair<Int, Screen>>.screenTransition(
    from: Pair<Int, Screen>,
    to: Pair<Int, Screen>,
): ContentTransform {
    val slide = spring<IntOffset>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
    val fade = spring<Float>(stiffness = Spring.StiffnessMedium)
    return when {
        to.first == from.first -> fadeIn(fade) togetherWith fadeOut(fade)
        to.first > from.first ->
            (slideInHorizontally(slide) { it / 4 } + fadeIn(fade)) togetherWith (slideOutHorizontally(slide) { -it / 10 } + fadeOut(fade))
        else ->
            (slideInHorizontally(slide) { -it / 10 } + fadeIn(fade)) togetherWith (slideOutHorizontally(slide) { it / 4 } + fadeOut(fade))
    }.using(SizeTransform(clip = false)).apply { targetContentZIndex = to.first.toFloat() }
}

/** The key a screen's saved state is kept under: its place in the stack and what it is. */
private fun entryKey(index: Int, screen: Screen): String = "$index|${screen.encode()}"

/**
 * Follows the back gesture while it's dragged ([progress] 0 to 1): a little smaller and to the
 * side, with rounded corners.
 */
private fun Modifier.followBack(progress: Float): Modifier = graphicsLayer {
    scaleX = 1f - 0.08f * progress
    scaleY = 1f - 0.08f * progress
    translationX = 24.dp.toPx() * progress
    shape = RoundedCornerShape(32.dp * progress)
    clip = progress > 0f
}
