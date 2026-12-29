package app.music.pluck.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistAddCheck
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.music.pluck.PluckApplication
import app.music.pluck.R
import app.music.pluck.data.HiddenItem
import app.music.pluck.extract.ArtistSummary
import app.music.pluck.extract.CollectionSummary
import app.music.pluck.extract.MusicItem
import app.music.pluck.extract.Track
import app.music.pluck.ui.LocalMessenger
import kotlinx.coroutines.launch

/** A card whose menu is open. [suggested] is whether Pluck suggested it, so it can be hidden. */
data class ItemMenuTarget(val item: MusicItem, val suggested: Boolean)

/** Opens a card's menu, for a long press on it. Provided by the app's frame. */
val LocalItemMenu = staticCompositionLocalOf<(ItemMenuTarget) -> Unit> { {} }

/**
 * What a long press on a card offers: for a song, what its menu in a list does; and for a
 * suggestion, Not interested, which hides it, and for a song hiding everything by its artist.
 * Hiding shows a message with Undo. The same as Siphon's menu for a video.
 */
@Composable
fun ItemMenuSheet(target: ItemMenuTarget, app: PluckApplication, onDismiss: () -> Unit) {
    val item = target.item
    val actions = LocalTrackActions.current
    val messenger = LocalMessenger.current
    val undo = stringResource(R.string.undo)
    val name = when (item) {
        is Track -> item.title
        is CollectionSummary -> item.title
        is ArtistSummary -> item.name
    }
    val hiddenItem = stringResource(R.string.hidden_message, name)
    val hiddenArtist = stringResource(R.string.hidden_message, (item as? Track)?.artist.orEmpty())
    // On the app's own scope, since the sheet closes at once.
    fun hide(message: String, what: suspend () -> HiddenItem?) {
        app.appScope.launch {
            val hidden = what() ?: return@launch
            messenger.show(message, undo) { app.appScope.launch { app.notInterested.show(hidden) } }
        }
        onDismiss()
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            if (item is Track) {
                val liked = item.id in LocalLikedIds.current
                fun act(what: () -> Unit) {
                    onDismiss()
                    what()
                }
                MenuRow(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(R.string.play_next)) { act { actions.playNext(item) } }
                MenuRow(Icons.AutoMirrored.Rounded.PlaylistAdd, stringResource(R.string.add_to_queue)) { act { actions.addToQueue(item) } }
                MenuRow(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, stringResource(if (liked) R.string.unlike else R.string.like)) {
                    act { actions.setLiked(item, !liked) }
                }
                MenuRow(Icons.AutoMirrored.Rounded.PlaylistAddCheck, stringResource(R.string.add_to_playlist)) { act { actions.addToPlaylist(item) } }
                item.artistUrl?.let { url -> MenuRow(Icons.Rounded.Person, stringResource(R.string.go_to_artist)) { act { actions.openArtist(url) } } }
            }
            if (target.suggested) {
                MenuRow(Icons.Rounded.VisibilityOff, stringResource(R.string.not_interested)) { hide(hiddenItem) { app.notInterested.hide(item) } }
                if (item is Track && item.artistUrl != null) {
                    MenuRow(Icons.Rounded.Block, stringResource(R.string.not_interested_artist, item.artist)) { hide(hiddenArtist) { app.notInterested.hideArtistOf(item) } }
                }
            }
        }
    }
}

/** One thing the menu offers. */
@Composable
private fun MenuRow(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 16.dp))
    }
}
