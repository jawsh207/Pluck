package app.music.pluck.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistAddCheck
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.music.pluck.R
import app.music.pluck.data.DownloadState
import app.music.pluck.data.HiddenSet
import app.music.pluck.data.formatDuration
import app.music.pluck.extract.ArtistSummary
import app.music.pluck.extract.CollectionKind
import app.music.pluck.extract.CollectionSummary
import app.music.pluck.extract.MusicItem
import app.music.pluck.extract.Track
import coil3.compose.AsyncImage

/**
 * What can be done with a song from any list, supplied once by the app's frame: play the list
 * from it, queue it, start radio from it, or open its artist.
 */
interface TrackActions {
    /** Replaces the queue with [tracks] and plays from [start]. */
    fun play(tracks: List<Track>, start: Int)

    /** Puts [track] right after the current song. */
    fun playNext(track: Track)

    /** Adds [track] at the end of the queue. */
    fun addToQueue(track: Track)

    /** Plays [track] with radio for it after. */
    fun startRadio(track: Track)

    /** Opens the artist's page at [url]. */
    fun openArtist(url: String)

    /** Likes or unlikes [track]. */
    fun setLiked(track: Track, like: Boolean)

    /** Opens the sheet for adding [track] to the user's playlists. */
    fun addToPlaylist(track: Track)

    /** Downloads [tracks] for offline listening. */
    fun download(tracks: List<Track>)

    /** Deletes the download of the song [videoId]. */
    fun removeDownload(videoId: String)
}

/** Where each song in the downloads stands, by video id, for the download marks and menu items. */
val LocalDownloads = compositionLocalOf<Map<String, DownloadState>> { emptyMap() }

/** Whether music videos are shown (Settings); lists leave them out when not. */
val LocalShowVideos = staticCompositionLocalOf { true }

/** What the user isn't interested in; rows of suggestions leave it out. */
val LocalHidden = staticCompositionLocalOf { HiddenSet() }

/** The ids of the songs the user has liked, for hearts and the Like menu item. */
val LocalLikedIds = compositionLocalOf<Set<String>> { emptySet() }

/** The app's [TrackActions], provided by the app's frame to every screen. */
val LocalTrackActions = staticCompositionLocalOf<TrackActions> { error("No TrackActions provided") }

/**
 * Album art, a song's artwork or an artist's picture, cropped to fill [size]. A music note (or a
 * person, for artists) shows until it loads, or if there's none.
 */
@Composable
fun Artwork(url: String?, size: Dp, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(8.dp), person: Boolean = false) {
    Box(
        modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (person) Icons.Rounded.Person else Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(size / 2.5f),
        )
        if (url != null) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        }
    }
}

/** One search result or list entry, drawn to suit what it is. */
@Composable
fun MusicItemRow(item: MusicItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    when (item) {
        is Track -> TrackRow(item, onClick, modifier)
        is CollectionSummary -> CollectionRow(item, onClick, modifier)
        is ArtistSummary -> ArtistRow(item, onClick, modifier)
    }
}

/**
 * A song: artwork (or its [number] in an album), title, artist and length, with a heart when
 * it's liked, and a menu to play it next, add it to the queue, like it, add it to a playlist,
 * start radio or open the artist. [extraMenu] adds items for where the row is shown (moving it
 * within a playlist, say); it's given a function that closes the menu.
 */
@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    number: Int? = null,
    extraMenu: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
) {
    val actions = LocalTrackActions.current
    val liked = track.id in LocalLikedIds.current
    val download = LocalDownloads.current[track.id]
    // One that failed is offered again.
    val kept = download != null && download != DownloadState.Failed
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) {
            Text(
                number.toString(),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(40.dp).padding(start = 8.dp),
            )
        } else {
            Artwork(track.artworkUrl, 56.dp)
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(track.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (download == DownloadState.Done) {
                    Icon(
                        Icons.Rounded.DownloadDone,
                        contentDescription = stringResource(R.string.downloaded),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                if (liked) {
                    Icon(
                        Icons.Rounded.Favorite,
                        contentDescription = stringResource(R.string.liked),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp).padding(end = 2.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    listOf(track.artist, formatDuration(track.durationSeconds)).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Rounded.MoreVert, stringResource(R.string.more_options), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.play_next)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
                    onClick = {
                        menu = false
                        actions.playNext(track)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.add_to_queue)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                    onClick = {
                        menu = false
                        actions.addToQueue(track)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(if (liked) R.string.unlike else R.string.like)) },
                    leadingIcon = { Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null) },
                    onClick = {
                        menu = false
                        actions.setLiked(track, !liked)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.add_to_playlist)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAddCheck, null) },
                    onClick = {
                        menu = false
                        actions.addToPlaylist(track)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(if (kept) R.string.remove_download else R.string.download)) },
                    leadingIcon = { Icon(if (kept) Icons.Rounded.DeleteOutline else Icons.Rounded.Download, null) },
                    onClick = {
                        menu = false
                        if (kept) actions.removeDownload(track.id) else actions.download(listOf(track))
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.start_radio)) },
                    leadingIcon = { Icon(Icons.Rounded.Radio, null) },
                    onClick = {
                        menu = false
                        actions.startRadio(track)
                    },
                )
                track.artistUrl?.let { url ->
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.go_to_artist)) },
                        leadingIcon = { Icon(Icons.Rounded.Person, null) },
                        onClick = {
                            menu = false
                            actions.openArtist(url)
                        },
                    )
                }
                extraMenu?.invoke(this) { menu = false }
            }
        }
    }
}

/** An album or playlist: artwork, title, and "Album · Artist" or "Playlist · Who made it". */
@Composable
fun CollectionRow(collection: CollectionSummary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val kind = stringResource(if (collection.kind == CollectionKind.Album) R.string.album else R.string.playlist)
    ItemRow(
        artwork = { Artwork(collection.artworkUrl, 56.dp) },
        title = collection.title,
        subtitle = listOfNotNull(kind, collection.artist, songCountText(collection.trackCount)).joinToString(" · "),
        onClick = onClick,
        modifier = modifier,
    )
}

/** An artist: their picture in a circle, name and subscribers. */
@Composable
fun ArtistRow(artist: ArtistSummary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ItemRow(
        artwork = { Artwork(artist.pictureUrl, 56.dp, shape = CircleShape, person = true) },
        title = artist.name,
        subtitle = listOfNotNull(stringResource(R.string.artist), subscribersText(artist.subscriberCount)).joinToString(" · "),
        onClick = onClick,
        modifier = modifier,
    )
}

/** The layout shared by album, playlist and artist rows. */
@Composable
private fun ItemRow(artwork: @Composable () -> Unit, title: String, subtitle: String, onClick: () -> Unit, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        artwork()
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
