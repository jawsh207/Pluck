package app.music.pluck

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon

/**
 * What a long press on Pluck's icon offers: Search, Keep listening (plays the queue from where it
 * was) and Liked songs. Each opens the app with its [action], which MainActivity passes on for
 * PluckApp to act on. Set by the app when it starts rather than in a file, as in Siphon, since a
 * file would have to name one app id, and test builds have their own.
 */
enum class Shortcut(val action: String, val label: Int, val icon: Int) {
    Search("app.music.pluck.action.SEARCH", R.string.search, R.drawable.shortcut_search),
    Resume("app.music.pluck.action.RESUME", R.string.shortcut_resume, R.drawable.shortcut_resume),
    Liked("app.music.pluck.action.LIKED", R.string.liked_songs, R.drawable.shortcut_liked),
    ;

    /** Finding and offering the shortcuts. */
    companion object {
        /** The shortcut an [action] is for, or null for any other. */
        fun of(action: String?): Shortcut? = entries.firstOrNull { it.action == action }

        /** Tells Android what to offer. Safe to call on every start. */
        fun offer(context: Context) {
            val shortcuts = entries.mapIndexed { index, shortcut ->
                ShortcutInfo.Builder(context, shortcut.name)
                    .setShortLabel(context.getString(shortcut.label))
                    .setIcon(Icon.createWithResource(context, shortcut.icon))
                    .setRank(index)
                    .setIntent(Intent(context, MainActivity::class.java).setAction(shortcut.action))
                    .build()
            }
            // Android refuses while the phone hasn't been unlocked since starting; next time then.
            runCatching { context.getSystemService(ShortcutManager::class.java)?.dynamicShortcuts = shortcuts }
        }
    }
}
