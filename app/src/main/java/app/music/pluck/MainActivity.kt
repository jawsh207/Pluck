package app.music.pluck

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import app.music.pluck.ui.PluckApp
import app.music.pluck.ui.theme.PluckTheme
import kotlinx.coroutines.flow.MutableStateFlow

/** The icon shortcut the app was opened with, if any; [PluckApp] acts on it and clears it. */
val LocalIncomingShortcut = staticCompositionLocalOf<MutableStateFlow<Shortcut?>> { MutableStateFlow(null) }

/** The app's only screen holder; everything inside it is drawn by [PluckApp]. */
class MainActivity : ComponentActivity() {
    private val incoming = MutableStateFlow<Shortcut?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Only on a real start: turning the phone makes the activity again with the same intent.
        if (savedInstanceState == null) incoming.value = Shortcut.of(intent?.action)
        setContent {
            PluckTheme {
                CompositionLocalProvider(LocalIncomingShortcut provides incoming) { PluckApp() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Android only lets a transfer run for as long as it takes if it's asked for on screen.
        (application as PluckApplication).downloads.resumeOnScreen()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Shortcut.of(intent.action)?.let { incoming.value = it }
    }
}
