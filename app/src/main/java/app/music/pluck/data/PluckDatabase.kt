package app.music.pluck.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.music.pluck.extract.CollectionKind

/**
 * The app's database, pluck.db, holding the user's library (see Entities.kt). It's the only
 * copy, since there's no account, so it's included in Android's backups. Each version's layout is
 * written to app/schemas by the build; raising [version] needs a migration, never a destructive
 * rebuild, so nobody loses their library to an update.
 */
@Database(entities = [LikedSong::class, PlayedSong::class, Playlist::class, PlaylistSong::class, SavedCollection::class, FollowedArtist::class, PastSearch::class, Play::class, HiddenItem::class], version = 2, exportSchema = true)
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

    /** What the user doesn't want suggested. */
    abstract fun hidden(): HiddenDao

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
            Room.databaseBuilder(context.applicationContext, PluckDatabase::class.java, "pluck.db").addMigrations(MIGRATION_1_2).build()

        /**
         * Version 2 adds when each play happened and what's hidden from suggestions. Songs played
         * before it get one play, at the last time known, so this month's list doesn't start empty.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `plays` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `videoId` TEXT NOT NULL, `playedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_plays_playedAt` ON `plays` (`playedAt`)")
                db.execSQL("INSERT INTO `plays` (`videoId`, `playedAt`) SELECT `videoId`, `lastPlayedAt` FROM `history`")
                db.execSQL("CREATE TABLE IF NOT EXISTS `hidden` (`key` TEXT NOT NULL, `kind` TEXT NOT NULL, `name` TEXT NOT NULL, `hiddenAt` INTEGER NOT NULL, PRIMARY KEY(`key`))")
            }
        }
    }
}
