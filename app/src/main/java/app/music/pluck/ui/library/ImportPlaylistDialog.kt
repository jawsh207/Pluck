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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.music.pluck.R
import app.music.pluck.extract.collectionUrlFromLink

/**
 * Importing a YouTube or YouTube Music playlist (or album) by pasting its link: [importer] reads all
 * its songs and makes one of the user's own playlists of them, with the same name, and this shows
 * how far along it is. Says so if the link isn't a playlist or it can't be read; Cancel stops it.
 * [onImported] gets the new playlist.
 */
@Composable
fun ImportPlaylistDialog(importer: PlaylistImport, onImported: (Long) -> Unit, onDismiss: () -> Unit) {
    var link by rememberSaveable { mutableStateOf("") }
    val busy = importer.busy
    val notALink = stringResource(R.string.import_not_a_playlist)
    val problem = importer.problem
    val made = importer.made
    LaunchedEffect(made) {
        if (made != null) {
            importer.clear()
            onDismiss()
            onImported(made)
        }
    }
    val close = {
        importer.cancel()
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text(stringResource(R.string.import_playlist)) },
        text = {
            Column {
                OutlinedTextField(
                    value = link,
                    onValueChange = {
                        link = it
                        importer.clear()
                    },
                    enabled = !busy,
                    singleLine = true,
                    label = { Text(stringResource(R.string.import_link)) },
                    isError = problem != null,
                    supportingText = if (problem != null) ({ Text(problem) }) else null,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                    Text(
                        stringResource(R.string.import_found, importer.found),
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
                    if (url == null) importer.refuse(notALink) else importer.start(url)
                },
            ) { Text(stringResource(R.string.import_action)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.cancel)) } },
    )
}
