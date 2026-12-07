package app.music.pluck

import android.app.Application
import app.music.pluck.data.Library
import app.music.pluck.data.PluckDatabase
import app.music.pluck.data.ShelfCache
import app.music.pluck.extract.CachingMusicSource
import app.music.pluck.extract.MusicSource
import app.music.pluck.extract.NewPipeMusicSource
import app.music.pluck.player.PlayerPrefs
import java.util.Locale
import okhttp3.OkHttpClient

/**
 * Holds the app's long-lived pieces, made the first time they're needed: the HTTP client, the
 * [source] that reads YouTube Music, and the user's [library]. Screens and the playback service reach them through
 * [Application], so there's one of each however many are running.
 */
class PluckApplication : Application() {
    /** The app's one HTTP client, shared by the extractor, the player and artwork loading. */
    val httpClient: OkHttpClient by lazy { NewPipeMusicSource.httpClient(cacheDir) }

    /**
     * YouTube Music, read through NewPipe Extractor and the app's own YouTube Music client in the
     * phone's language and country, with recent answers kept for a while ([CachingMusicSource])
     * so going back to something doesn't download it again.
     */
    val source: MusicSource by lazy { CachingMusicSource(NewPipeMusicSource.start(httpClient, Locale.getDefault())) }

    /** Home and Explore as last shown, kept on the phone so the next launch shows them at once. */
    val shelfCache: ShelfCache by lazy { ShelfCache(cacheDir) }

    /** The player's choices from Settings. */
    val playerPrefs: PlayerPrefs by lazy { PlayerPrefs(this) }

    /** The user's library (liked songs, playlists, history and more), kept in pluck.db. */
    val library: Library by lazy { Library(PluckDatabase.open(this)) }
}
