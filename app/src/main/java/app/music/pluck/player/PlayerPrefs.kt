package app.music.pluck.player

import android.content.Context

/** The player's remembered choices (Settings), in the app's preferences, as in Siphon. */
class PlayerPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("player", Context.MODE_PRIVATE)

    /** Whether songs play from YouTube's smallest audio file, to use less mobile data. */
    var saveData: Boolean
        get() = prefs.getBoolean("saveData", false)
        set(value) = prefs.edit().putBoolean("saveData", value).apply()

    /** Whether radio for the last song is added when the queue runs out, so music keeps going. */
    var radio: Boolean
        get() = prefs.getBoolean("radio", true)
        set(value) = prefs.edit().putBoolean("radio", value).apply()

    /** Whether played songs are kept in the history (Recently played, and Home's Listen again). */
    var keepHistory: Boolean
        get() = prefs.getBoolean("keepHistory", true)
        set(value) = prefs.edit().putBoolean("keepHistory", value).apply()
}
