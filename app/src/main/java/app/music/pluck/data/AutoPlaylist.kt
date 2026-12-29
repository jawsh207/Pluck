package app.music.pluck.data

/** How far back "lately" goes for the automatic playlists: 30 days, in milliseconds. */
const val LATELY_MS = 30L * 24 * 60 * 60_000

/** How many songs an automatic playlist has at most. */
const val AUTO_SONGS = 50

/** An automatic playlist with fewer songs than this isn't listed; there's nothing in it yet. */
const val AUTO_FEWEST = 5

/** Playlists Pluck keeps by itself from what's played and liked ([Library.automatic]). */
enum class AutoPlaylist {
    /** The songs played most in the last 30 days. */
    Month,

    /** The songs played most since Pluck was installed (or the history cleared). */
    AllTime,

    /** Liked songs that haven't been played in the last 30 days. */
    Neglected,
}
