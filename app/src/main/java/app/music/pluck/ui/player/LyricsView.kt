package app.music.pluck.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.music.pluck.PluckApplication
import app.music.pluck.R
import app.music.pluck.extract.Lyrics
import app.music.pluck.extract.LyricsUnavailable
import app.music.pluck.extract.SourceException
import app.music.pluck.extract.Track
import app.music.pluck.extract.lineAt
import app.music.pluck.player.PlayerState

/** What the lyrics view knows so far. */
private sealed interface LyricsLoad {
    /** Asking LRCLIB. */
    data object Loading : LyricsLoad

    /** LRCLIB has none for this song. */
    data object None : LyricsLoad

    /** No connection. */
    data object Offline : LyricsLoad

    /** LRCLIB can't answer just now. */
    data object Unavailable : LyricsLoad

    /** The lyrics. */
    data class Found(val lyrics: Lyrics) : LyricsLoad
}

/**
 * The song's lyrics in place of its artwork, from LRCLIB. Synced lyrics follow the song: the line
 * being sung is highlighted and kept in view, and tapping a line jumps the song there. Lyrics
 * without timings scroll as plain text. Says so when there are none, or when they couldn't be fetched,
 * with Try again.
 */
@Composable
fun LyricsView(app: PluckApplication, track: Track, state: PlayerState, modifier: Modifier = Modifier) {
    var attempt by remember { mutableIntStateOf(0) }
    val load by produceState<LyricsLoad>(LyricsLoad.Loading, track.id, attempt) {
        // Not the last song's while this one's are on their way.
        value = LyricsLoad.Loading
        value = try {
            app.lyrics.lyrics(track.title, track.artist, track.durationSeconds.takeIf { it > 0 } ?: (state.durationMs / 1000))
                ?.let { LyricsLoad.Found(it) } ?: LyricsLoad.None
        } catch (_: SourceException) {
            LyricsLoad.Offline
        } catch (_: LyricsUnavailable) {
            LyricsLoad.Unavailable
        }
    }
    when (val shown = load) {
        LyricsLoad.Loading -> Box(modifier, contentAlignment = Alignment.Center) { LoadingIndicator() }
        LyricsLoad.None -> Message(stringResource(R.string.lyrics_none), modifier)
        LyricsLoad.Offline -> Message(stringResource(R.string.error_offline_title), modifier, onRetry = { attempt++ })
        LyricsLoad.Unavailable -> Message(stringResource(R.string.lyrics_unavailable), modifier, onRetry = { attempt++ })
        is LyricsLoad.Found -> if (shown.lyrics.synced) {
            SyncedLyrics(shown.lyrics, state, modifier)
        } else {
            Text(
                shown.lyrics.plain.orEmpty(),
                style = MaterialTheme.typography.titleMedium,
                modifier = modifier.verticalScroll(rememberScrollState()).padding(24.dp),
            )
        }
    }
}

/** Timed lyrics, following the song. */
@Composable
private fun SyncedLyrics(lyrics: Lyrics, state: PlayerState, modifier: Modifier) {
    val list = rememberLazyListState()
    // Worked out as the song plays, but only redrawn when the line changes.
    val current by remember(lyrics, state) { derivedStateOf { lineAt(lyrics.lines, state.positionMs) } }
    // The line being sung stays near the top third.
    LaunchedEffect(current) { if (current >= 0) list.animateScrollToItem((current - 2).coerceAtLeast(0)) }
    LazyColumn(modifier, state = list, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp)) {
        itemsIndexed(lyrics.lines) { index, line ->
            val now = index == current
            Text(
                line.text.ifEmpty { "♪" },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = if (now) FontWeight.Bold else FontWeight.Normal,
                color = if (now) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth().clickable { state.player.seekTo(line.timeMs) }.padding(vertical = 8.dp),
            )
        }
    }
}

/** A quiet message where the lyrics would be, with Try again if there's an [onRetry]. */
@Composable
private fun Message(text: String, modifier: Modifier, onRetry: (() -> Unit)? = null) {
    Column(modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (onRetry != null) TextButton(onClick = onRetry) { Text(stringResource(R.string.try_again)) }
    }
}
