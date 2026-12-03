package app.music.pluck

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.music.pluck.ui.PluckApp
import app.music.pluck.ui.theme.PluckTheme

/** The app's only screen holder; everything inside it is drawn by [PluckApp]. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            PluckTheme {
                PluckApp()
            }
        }
    }
}
