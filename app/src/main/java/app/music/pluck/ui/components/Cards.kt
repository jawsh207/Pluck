package app.music.pluck.ui.components

import androidx.compose.foundation.clickable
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
 * without music videos when Settings hides them.
 */
@Composable
fun ShelfRow(title: String, items: List<MusicItem>, onOpen: (MusicItem) -> Unit) {
    // Music videos are left out when Settings hides them; a row left empty isn't shown.
    val showVideos = LocalShowVideos.current
    val shown = if (showVideos) items else items.filterNot { it is Track && it.isVideo }
    if (shown.isEmpty()) return
    SectionHeader(title)
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp)) {
        items(shown, key = { it.url }) { item -> MusicCard(item, onClick = { onOpen(item) }) }
    }
}

/**
 * A song, album, playlist or artist as a card: its artwork (round for artists) with the title and
 * a line saying what or whose it is under it.
 */
@Composable
fun MusicCard(item: MusicItem, onClick: () -> Unit) {
    when (item) {
        is Track -> Card(item.artworkUrl, item.title, item.artist.ifBlank { null }, onClick = onClick)
        is CollectionSummary -> Card(
            item.artworkUrl,
            item.title,
            item.artist ?: stringResource(if (item.kind == CollectionKind.Album) R.string.album else R.string.playlist),
            onClick = onClick,
        )
        is ArtistSummary -> Card(item.pictureUrl, item.name, null, circle = true, onClick = onClick)
    }
}

/** A card: artwork (round, for artists, when [circle]) with a title and a line under it. */
@Composable
fun Card(artwork: String?, title: String, subtitle: String?, circle: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.width(CARD + 16.dp).clickable(onClick = onClick).padding(8.dp),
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
