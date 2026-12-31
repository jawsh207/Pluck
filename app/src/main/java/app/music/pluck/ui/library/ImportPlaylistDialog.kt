package app.music.pluck.ui.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.music.pluck.R
import app.music.pluck.data.Library
import app.music.pluck.extract.MusicSource
import app.music.pluck.extract.SourceException
import app.music.pluck.extract.Track
import app.music.pluck.extract.collectionUrlFromLink
import kotlinx.coroutines.launch

/** The most parts of a playlist read. */
private const val IMPORT_PARTS = 200

/** The most songs an imported playlist brings in. */
private const val IMPORT_LIMIT = 5000

/**
 * Importing a YouTube or YouTube Music playlist (or album) by pasting its link: reads all its
 * songs, a part at a time, and makes one of the user's own playlists of them, with the same name.
 * Says so if the link isn't a playlist or it can't be read. [onImported] gets the new playlist.
 */
@Composable
fun ImportPlaylistDialog(source: MusicSource, library: Library, onImported: (Long) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf(0) }
    var problem by remember { mutableStateOf<String?>(null) }
    val notALink = stringResource(R.string.import_not_a_playlist)
    val problemText = problem
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.import_playlist)) },
        text = {
            Column {
                OutlinedTextField(
                    value = link,
                    onValueChange = {
                        link = it
                        problem = null
                    },
                    enabled = !busy,
                    singleLine = true,
                    label = { Text(stringResource(R.string.import_link)) },
                    isError = problem != null,
                    supportingText = if (problemText != null) ({ Text(problemText) }) else null,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                    Text(
                        stringResource(R.string.import_found, found),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && link.isNotBlank(),
                onClick = {
                    val url = collectionUrlFromLink(link)
                    if (url == null) {
                        problem = notALink
                        return@TextButton
                    }
                    busy = true
                    scope.launch {
                        try {
                            val collection = source.collection(url)
                            val tracks = ArrayList<Track>(collection.tracks.items)
                            found = tracks.size
                            var next = collection.tracks.next
                            var parts = 0
                            // Counted too, in case YouTube keeps answering with nothing in it.
                            while (next != null && tracks.size < IMPORT_LIMIT && ++parts < IMPORT_PARTS) {
                                val part = source.moreTracks(url, next)
                                tracks += part.items
                                found = tracks.size
                                next = part.next
                            }
                            val id = library.createPlaylist(collection.title)
                            library.addAllToPlaylist(id, tracks.distinctBy { it.id })
                            onImported(id)
                            onDismiss()
                        } catch (e: SourceException) {
                            problem = e.message
                            busy = false
                        }
                    }
                },
            ) { Text(stringResource(R.string.import_action)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
    )
}
