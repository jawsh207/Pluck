package app.music.pluck

import android.app.Application
import app.music.pluck.extract.MusicSource
import app.music.pluck.extract.NewPipeMusicSource
import java.util.Locale
import okhttp3.OkHttpClient

/**
 * Holds the app's long-lived pieces, made the first time they're needed: the HTTP client and the
 * [source] that reads YouTube Music. Screens and the playback service reach them through
 * [Application], so there's one of each however many are running.
 */
class PluckApplication : Application() {
    /** The app's one HTTP client, shared by the extractor, the player and artwork loading. */
    val httpClient: OkHttpClient by lazy { NewPipeMusicSource.httpClient(cacheDir) }

    /** YouTube Music, read through NewPipe Extractor in the phone's language and country. */
    val source: MusicSource by lazy { NewPipeMusicSource.start(httpClient, Locale.getDefault()) }
}
