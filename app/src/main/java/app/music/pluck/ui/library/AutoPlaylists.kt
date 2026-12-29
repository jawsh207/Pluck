package app.music.pluck.ui.library

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import app.music.pluck.R
import app.music.pluck.data.AutoPlaylist
import app.music.pluck.data.Library

/** What an automatic playlist is called. */
@get:StringRes
val AutoPlaylist.label: Int
    get() = when (this) {
        AutoPlaylist.Month -> R.string.auto_month
        AutoPlaylist.AllTime -> R.string.auto_all_time
        AutoPlaylist.Neglected -> R.string.auto_neglected
    }

/** An automatic playlist's icon, for the Library tab. */
val AutoPlaylist.icon: ImageVector
    get() = when (this) {
        AutoPlaylist.Month -> Icons.Rounded.CalendarMonth
        AutoPlaylist.AllTime -> Icons.Rounded.Star
        AutoPlaylist.Neglected -> Icons.Rounded.AutoAwesome
    }

/** An automatic playlist: its songs as they are now, with Play and Shuffle. It can't be edited. */
@Composable
fun AutoPlaylistScreen(which: AutoPlaylist, library: Library, onBack: () -> Unit, miniPlayer: @Composable () -> Unit) {
    SongListScreen(
        title = stringResource(which.label),
        songs = remember(which) { library.automatic(which) },
        emptyIcon = which.icon,
        emptyTitle = stringResource(R.string.auto_empty_title),
        emptyBody = stringResource(R.string.auto_empty_body),
        onBack = onBack,
        miniPlayer = miniPlayer,
    )
}
