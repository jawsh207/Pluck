package app.music.pluck.ui.components

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.music.pluck.R
import app.music.pluck.extract.ArtistSummary
import app.music.pluck.extract.CollectionKind
import app.music.pluck.extract.CollectionSummary
import app.music.pluck.extract.MusicItem
import app.music.pluck.extract.Track

/** How wide a card's artwork is. */
private val CARD = 136.dp

/**
 * A titled row of cards that scrolls sideways, as on YouTube Music's Home and Explore pages,
 * without music videos when Settings hides them. A row of suggestions ([suggested]) also leaves out
 * what the user isn't interested in. A long press on a card opens its menu ([ItemMenuSheet]).
 */
@Composable
fun ShelfRow(title: String, items: List<MusicItem>, suggested: Boolean = false, onOpen: (MusicItem) -> Unit) {
    // Music videos are left out when Settings hides them; a row left empty isn't shown.
    val showVideos = LocalShowVideos.current
    val hidden = LocalHidden.current
    // The row needs each entry once, whatever YouTube Music lists.
    val shown = items.filterNot { (!showVideos && it is Track && it.isVideo) || (suggested && hidden.hides(it)) }.distinctBy { it.url }
    if (shown.isEmpty()) return
    SectionHeader(title)
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp)) {
        items(shown, key = { it.url }) { item ->
            // Only songs have anything else to offer when they aren't suggestions.
            val menu = LocalItemMenu.current
            val onLongClick = if (suggested || item is Track) ({ menu(ItemMenuTarget(item, suggested)) }) else null
            MusicCard(item, onLongClick, onClick = { onOpen(item) })
        }
    }
}

/**
 * A song, album, playlist or artist as a card: its artwork (round for artists) with the title and
 * a line saying what or whose it is under it.
 */
@Composable
fun MusicCard(item: MusicItem, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    when (item) {
        is Track -> Card(item.artworkUrl, item.title, item.artist.ifBlank { null }, onLongClick = onLongClick, onClick = onClick)
        is CollectionSummary -> Card(
            item.artworkUrl,
            item.title,
            item.artist ?: stringResource(if (item.kind == CollectionKind.Album) R.string.album else R.string.playlist),
            onLongClick = onLongClick,
            onClick = onClick,
        )
        is ArtistSummary -> Card(item.pictureUrl, item.name, null, circle = true, onLongClick = onLongClick, onClick = onClick)
    }
}

/** A card: artwork (round, for artists, when [circle]) with a title and a line under it. */
@Composable
fun Card(artwork: String?, title: String, subtitle: String?, circle: Boolean = false, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Column(
        Modifier.width(CARD + 16.dp).combinedClickable(onLongClick = onLongClick, onClick = onClick).padding(8.dp),
        horizontalAlignment = if (circle) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Artwork(artwork, CARD, shape = if (circle) CircleShape else RoundedCornerShape(16.dp), person = circle)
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
