package app.music.pluck.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.music.pluck.R
import app.music.pluck.data.Library
import app.music.pluck.extract.Track
import app.music.pluck.ui.components.Artwork
import app.music.pluck.ui.components.EmptyState
import app.music.pluck.ui.components.LocalTrackActions
import app.music.pluck.ui.components.SectionHeader

/**
 * The Home tab, built from the user's own listening: Listen again (recently played songs), On
 * repeat (most played), their saved albums and the artists they follow, each as a row of cards.
 * Tapping a song plays it with radio after it. Before anything has been played it invites a
 * search instead.
 */
@Composable
fun HomeTab(
    library: Library,
    onOpenCollection: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val recent by remember { library.recentlyPlayed(limit = 20) }.collectAsState(initial = null)
    val mostPlayed by remember { library.mostPlayed(limit = 20) }.collectAsState(initial = emptyList())
    val albums by remember { library.savedCollections() }.collectAsState(initial = emptyList())
    val artists by remember { library.followedArtists() }.collectAsState(initial = emptyList())
    val actions = LocalTrackActions.current
    val played = recent ?: return

    if (played.isEmpty() && albums.isEmpty() && artists.isEmpty()) {
        EmptyState(
            Icons.Rounded.MusicNote,
            stringResource(R.string.home_empty_title),
            stringResource(R.string.home_empty_body),
            modifier,
        )
        return
    }

    // On repeat shows once there are enough songs that it isn't just Listen again reordered.
    val onRepeat = mostPlayed
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        if (played.isNotEmpty()) {
            item(key = "recent") {
                CardRow(stringResource(R.string.listen_again), played) { track -> actions.startRadio(track) }
            }
        }
        if (onRepeat.size >= 4) {
            item(key = "repeat") {
                CardRow(stringResource(R.string.on_repeat), onRepeat) { track -> actions.play(onRepeat, onRepeat.indexOf(track)) }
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
    }
}

/** A titled row of song cards. */
@Composable
private fun CardRow(title: String, tracks: List<Track>, onPlay: (Track) -> Unit) {
    SectionHeader(title)
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp)) {
        items(tracks, key = { it.id }) { track ->
            Card(track.artworkUrl, track.title, track.artist, onClick = { onPlay(track) })
        }
    }
}

/** A card: artwork (round for artists) with a title and a line under it. */
@Composable
private fun Card(artwork: String?, title: String, subtitle: String?, circle: Boolean = false, onClick: () -> Unit) {
    val size: Dp = 136.dp
    Column(
        Modifier.width(size + 16.dp).clickable(onClick = onClick).padding(8.dp),
        horizontalAlignment = if (circle) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Artwork(artwork, size, shape = if (circle) CircleShape else RoundedCornerShape(16.dp), person = circle)
        Spacer(Modifier.height(8.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = if (subtitle == null) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (circle) TextAlign.Center else TextAlign.Start,
        )
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
