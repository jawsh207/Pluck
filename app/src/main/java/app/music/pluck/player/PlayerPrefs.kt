package app.music.pluck.player

import android.content.Context

/** The player's remembered choices (Settings), in the app's preferences, as in Siphon. */
class PlayerPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("player", Context.MODE_PRIVATE)

    /** What's only true of this phone, so it isn't backed up (data_extraction_rules.xml). */
    private val phone = context.getSharedPreferences("phone", Context.MODE_PRIVATE)

    /** Whether songs play from YouTube's smallest audio file, to use less mobile data. */
    var saveData: Boolean
        get() = prefs.getBoolean("saveData", false)
        set(value) = prefs.edit().putBoolean("saveData", value).apply()

    /** Whether songs are only downloaded over Wi-Fi (or another connection that isn't metered). */
    var wifiOnlyDownloads: Boolean
        get() = prefs.getBoolean("wifiOnlyDownloads", false)
        set(value) = prefs.edit().putBoolean("wifiOnlyDownloads", value).apply()

    /** Whether Android has been asked for leave to show the downloads' notification. */
    var askedNotifications: Boolean
        get() = phone.getBoolean("askedNotifications", false)
        set(value) = phone.edit().putBoolean("askedNotifications", value).apply()

    /** Whether radio for the last song is added when the queue runs out, so music keeps going. */
    var radio: Boolean
        get() = prefs.getBoolean("radio", true)
        set(value) = prefs.edit().putBoolean("radio", value).apply()

    /** Whether played songs are kept in the history (Recently played, and Home's Listen again). */
    var keepHistory: Boolean
        get() = prefs.getBoolean("keepHistory", true)
        set(value) = prefs.edit().putBoolean("keepHistory", value).apply()

    /** Whether loud songs are turned down and quiet ones up, so the volume stays even between songs. */
    var levelVolume: Boolean
        get() = prefs.getBoolean("levelVolume", true)
        set(value) = prefs.edit().putBoolean("levelVolume", value).apply()

    /** Whether music videos (and people's uploads) show alongside songs, and play in radio. */
    var showVideos: Boolean
        get() = prefs.getBoolean("showVideos", true)
        set(value) = prefs.edit().putBoolean("showVideos", value).apply()

    /** Whether the equalizer is on. */
    var equalizerOn: Boolean
        get() = prefs.getBoolean("equalizerOn", false)
        set(value) = prefs.edit().putBoolean("equalizerOn", value).apply()

    /** The equalizer's chosen preset, by its index on this phone, or -1 for the user's own band levels. */
    var equalizerPreset: Int
        get() = prefs.getInt("equalizerPreset", 0)
        set(value) = prefs.edit().putInt("equalizerPreset", value).apply()

    /** The user's own band levels (millibels, lowest band first), used when [equalizerPreset] is -1. */
    var equalizerBands: List<Int>
        get() = prefs.getString("equalizerBands", null)?.split(',')?.mapNotNull { it.toIntOrNull() }.orEmpty()
        set(value) = prefs.edit().putString("equalizerBands", value.joinToString(",")).apply()
}
