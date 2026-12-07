package app.music.pluck.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.music.pluck.R
import app.music.pluck.player.SleepTimer

/** The sleep timer's choices, in minutes. */
private val SLEEP_MINUTES = listOf(5, 15, 30, 45, 60, 90)

/**
 * Choosing the sleep timer: pause in 5 to 90 minutes, or at the end of the current song; or turn
 * off one that's running.
 */
@Composable
fun SleepTimerDialog(timer: SleepTimer, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sleep_timer)) },
        text = {
            Column {
                SLEEP_MINUTES.forEach { minutes ->
                    Choice(pluralStringResource(R.plurals.sleep_in_minutes, minutes, minutes)) {
                        timer.start(minutes)
                        onDismiss()
                    }
                }
                Choice(stringResource(R.string.sleep_end_of_song)) {
                    timer.startEndOfSong()
                    onDismiss()
                }
            }
        },
        confirmButton = {
            if (timer.endsAt != null || timer.atEndOfSong) {
                TextButton(onClick = {
                    timer.cancel()
                    onDismiss()
                }) { Text(stringResource(R.string.sleep_off)) }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

/** One choice in the list. */
@Composable
private fun Choice(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
    )
}
