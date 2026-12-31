package app.music.pluck.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.music.pluck.R
import app.music.pluck.data.AutoPlaylist
import app.music.pluck.data.DownloadState
import app.music.pluck.data.Downloads
import app.music.pluck.data.Library
import app.music.pluck.extract.CollectionKind
import app.music.pluck.ui.components.Artwork
import app.music.pluck.ui.components.SectionHeader
import app.music.pluck.ui.components.rememberTopListState
import kotlinx.coroutines.launch

/**
 * The Library tab: Liked songs, Recently played and Downloads at the top, then the playlists Pluck
 * keeps by itself (once there's enough in them), then the user's own
 * playlists (with New playlist, and Import for bringing in a YouTube playlist by its link), saved
 * albums and playlists, and followed artists. Everything here is kept
 * on the phone. Tap the tab again to go back to the top.
 */
@Composable
fun LibraryTab(
    library: Library,
    importer: PlaylistImport,
    downloads: Downloads,
    onOpenLiked: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenAutomatic: (AutoPlaylist) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenCollection: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val liked by remember { library.likedSongs() }.collectAsState(initial = emptyList())
    val automatic by remember { library.automaticPlaylists() }.collectAsState(initial = emptyMap())
    val playlists by remember { library.playlists() }.collectAsState(initial = emptyList())
    val collections by remember { library.savedCollections() }.collectAsState(initial = emptyList())
    val artists by remember { library.followedArtists() }.collectAsState(initial = emptyList())
    var naming by remember { mutableStateOf(false) }
    var importing by rememberSaveable { mutableStateOf(false) }
    val downloaded by remember { downloads.states }.collectAsState(initial = emptyMap())
    val doneCount = downloaded.values.count { it == DownloadState.Done }
    val failedCount = downloaded.values.count { it == DownloadState.Failed }
    val pending = downloaded.size - doneCount - failedCount

    LazyColumn(modifier.fillMaxSize(), state = rememberTopListState(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item(key = "liked") {
            ShortcutRow(
                Icons.Rounded.Favorite,
                stringResource(R.string.liked_songs),
                pluralStringResource(R.plurals.song_count, liked.size, liked.size.toString()),
                onOpenLiked,
            )
        }
        item(key = "history") {
            ShortcutRow(Icons.Rounded.History, stringResource(R.string.recently_played), null, onOpenHistory)
        }
        item(key = "downloads") {
            ShortcutRow(
                Icons.Rounded.DownloadForOffline,
                stringResource(R.string.downloads),
                listOfNotNull(
                    pluralStringResource(R.plurals.song_count, doneCount, doneCount.toString()),
                    if (pending > 0) stringResource(R.string.downloading_count, pending) else null,
                    if (failedCount > 0) stringResource(R.string.downloads_failed_count, failedCount) else null,
                ).joinToString(" · "),
                onOpenDownloads,
            )
        }

        if (automatic.isNotEmpty()) {
            item(key = "automatic") { SectionHeader(stringResource(R.string.auto_playlists)) }
            items(automatic.entries.toList(), key = { "auto:${it.key.name}" }) { (which, songs) ->
                ShortcutRow(which.icon, stringResource(which.label), pluralStringResource(R.plurals.song_count, songs.size, songs.size.toString())) { onOpenAutomatic(which) }
            }
        }

        item(key = "playlists") {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                SectionHeader(stringResource(R.string.playlists), Modifier.weight(1f))
                TextButton(onClick = { importing = true }, modifier = Modifier.padding(top = 12.dp)) {
                    Icon(Icons.Rounded.Link, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.import_action))
                }
                TextButton(onClick = { naming = true }, modifier = Modifier.padding(top = 12.dp)) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.playlist_new))
                }
            }
        }
        if (playlists.isEmpty()) {
            item(key = "no-playlists") { Hint(stringResource(R.string.playlists_empty)) }
        }
        items(playlists, key = { "p:${it.id}" }) { playlist ->
            LibraryRow(
                artwork = { Artwork(playlist.artworkUrl, 56.dp) },
                title = playlist.name,
                subtitle = pluralStringResource(R.plurals.song_count, playlist.songCount, playlist.songCount.toString()),
                onClick = { onOpenPlaylist(playlist.id) },
            )
        }

        if (collections.isNotEmpty()) {
            item(key = "albums") { SectionHeader(stringResource(R.string.saved_albums)) }
            items(collections, key = { "c:${it.url}" }) { saved ->
                LibraryRow(
                    artwork = { Artwork(saved.artworkUrl, 56.dp) },
                    title = saved.title,
                    subtitle = listOfNotNull(
                        stringResource(if (saved.kind == CollectionKind.Album) R.string.album else R.string.playlist),
                        saved.artist,
                    ).joinToString(" · "),
                    onClick = { onOpenCollection(saved.url) },
                )
            }
        }

        if (artists.isNotEmpty()) {
            item(key = "artists") { SectionHeader(stringResource(R.string.followed_artists)) }
            items(artists, key = { "a:${it.url}" }) { artist ->
                LibraryRow(
                    artwork = { Artwork(artist.pictureUrl, 56.dp, shape = CircleShape, person = true) },
                    title = artist.name,
                    subtitle = stringResource(R.string.artist),
                    onClick = { onOpenArtist(artist.url) },
                )
            }
        }
        if (collections.isEmpty() && artists.isEmpty()) {
            item(key = "save-hint") { Hint(stringResource(R.string.library_save_hint)) }
        }
    }

    if (importing) {
        ImportPlaylistDialog(importer, onImported = onOpenPlaylist, onDismiss = { importing = false })
    }
    if (naming) {
        NameDialog(
            title = stringResource(R.string.playlist_new),
            initial = "",
            onConfirm = { name -> scope.launch { onOpenPlaylist(library.createPlaylist(name)) } },
            onDismiss = { naming = false },
        )
    }
}

/** Liked songs, Recently played or an automatic playlist: an icon in a coloured square, a title and a count. */
@Composable
private fun ShortcutRow(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    LibraryRow(
        artwork = {
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        },
        title = title,
        subtitle = subtitle,
        onClick = onClick,
    )
}

/** One entry in the library: its artwork, title and a line under it. */
@Composable
private fun LibraryRow(artwork: @Composable () -> Unit, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        artwork()
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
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
}

/** A quiet line explaining an empty section. */
@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 32.dp, vertical = 4.dp),
    )
}
