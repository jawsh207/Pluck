package app.music.pluck.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.toMutableStateList
import app.music.pluck.data.AutoPlaylist
import java.net.URLDecoder
import java.net.URLEncoder

/** The app's screens. Home holds the three bottom tabs; the others cover them. */
sealed interface Screen {
    /** The tabs with the search bar above them. */
    data object Home : Screen

    /** Searching YouTube Music. */
    data object Search : Screen

    /** The app's settings. */
    data object Settings : Screen

    /** An album or playlist, by its YouTube address. */
    data class Collection(val url: String) : Screen

    /** An artist's page, by its YouTube address. */
    data class Artist(val url: String) : Screen

    /** The song playing, with all the controls and the queue. */
    data object NowPlaying : Screen

    /** The user's liked songs. */
    data object Liked : Screen

    /** Recently played songs. */
    data object History : Screen

    /** Songs downloaded for offline listening. */
    data object Downloads : Screen

    /** The equalizer. */
    data object Equalizer : Screen

    /** One of the user's own playlists, by its id in the library. */
    data class MyPlaylist(val id: Long) : Screen

    /** One of the playlists Pluck keeps by itself. */
    data class Automatic(val which: AutoPlaylist) : Screen
}

/**
 * Whether the screen reading it is the one on top. The screen under Now playing is kept drawn
 * (so dragging Now playing down shows it), but isn't on top and mustn't take Back.
 */
val LocalOnTop = staticCompositionLocalOf { true }

/** [Screen] as text, for saving the back stack. */
fun Screen.encode(): String = when (this) {
    Screen.Home -> "home"
    Screen.Search -> "search"
    Screen.Settings -> "settings"
    Screen.NowPlaying -> "playing"
    Screen.Liked -> "liked"
    Screen.History -> "history"
    Screen.Downloads -> "downloads"
    Screen.Equalizer -> "equalizer"
    is Screen.MyPlaylist -> "myplaylist|$id"
    is Screen.Automatic -> "automatic|${which.name}"
    // Encoded, so an address can't contain the "|" that separates the parts.
    is Screen.Collection -> "collection|" + URLEncoder.encode(url, "UTF-8")
    is Screen.Artist -> "artist|" + URLEncoder.encode(url, "UTF-8")
}

/** The [Screen] [text] was saved as (see [Screen.encode]), or null if it can't be read. */
fun decodeScreen(text: String): Screen? {
    val parts = text.split('|')
    return when (parts[0]) {
        "home" -> Screen.Home
        "search" -> Screen.Search
        "settings" -> Screen.Settings
        "playing" -> Screen.NowPlaying
        "liked" -> Screen.Liked
        "history" -> Screen.History
        "downloads" -> Screen.Downloads
        "equalizer" -> Screen.Equalizer
        "myplaylist" -> parts.getOrNull(1)?.toLongOrNull()?.let { Screen.MyPlaylist(it) }
        "automatic" -> AutoPlaylist.entries.firstOrNull { it.name == parts.getOrNull(1) }?.let { Screen.Automatic(it) }
        "collection" -> parts.getOrNull(1)?.let { Screen.Collection(URLDecoder.decode(it, "UTF-8")) }
        "artist" -> parts.getOrNull(1)?.let { Screen.Artist(URLDecoder.decode(it, "UTF-8")) }
        else -> null
    }
}

/** The back stack, kept across process death. Always starts with Home. */
@Composable
fun rememberBackStack(): SnapshotStateList<Screen> = rememberSaveable(
    saver = listSaver(
        save = { stack -> stack.map { it.encode() } },
        restore = { saved -> saved.mapNotNull(::decodeScreen).ifEmpty { listOf(Screen.Home) }.toMutableStateList() },
    ),
) { listOf<Screen>(Screen.Home).toMutableStateList() }
