package app.music.pluck.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import app.music.pluck.extract.CollectionKind

/**
 * The app's database, pluck.db, holding the user's library (see Entities.kt). It's the only
 * copy, since there's no account, so it's included in Android's backups. Each version's layout is
 * written to app/schemas by the build; raising [version] needs a migration, never a destructive
 * rebuild, so nobody loses their library to an update.
 */
@Database(entities = [LikedSong::class, PlayedSong::class, Playlist::class, PlaylistSong::class, SavedCollection::class, FollowedArtist::class, PastSearch::class], version = 1, exportSchema = true)
@TypeConverters(PluckDatabase.Converters::class)
abstract class PluckDatabase : RoomDatabase() {
    /** Liked songs. */
    abstract fun liked(): LikedDao

    /** What's been played. */
    abstract fun history(): HistoryDao

    /** The user's playlists. */
    abstract fun playlists(): PlaylistDao

    /** Saved albums and playlists, and followed artists. */
    abstract fun saved(): SavedDao

    /** Past searches. */
    abstract fun searches(): SearchDao

    /** How values Room doesn't know are stored: an album-or-playlist kind as its name. */
    class Converters {
        /** A kind as text. */
        @TypeConverter
        fun fromKind(kind: CollectionKind): String = kind.name

        /** Text back to a kind; anything unknown counts as a playlist. */
        @TypeConverter
        fun toKind(text: String): CollectionKind = CollectionKind.entries.firstOrNull { it.name == text } ?: CollectionKind.Playlist
    }

    /** Opening the database file. */
    companion object {
        /** Opens (or creates) pluck.db. Call once; [app.music.pluck.PluckApplication] keeps it. */
        fun open(context: Context): PluckDatabase =
            Room.databaseBuilder(context.applicationContext, PluckDatabase::class.java, "pluck.db").build()
    }
}
