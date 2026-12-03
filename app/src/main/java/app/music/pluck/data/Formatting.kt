package app.music.pluck.data

/**
 * A song's length as shown in lists and under the seek bar: "0:42", "4:13", "1:02:03". Empty
 * when the length isn't known (negative).
 */
fun formatDuration(seconds: Long): String {
    if (seconds < 0) return ""
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** [formatDuration] for a time in milliseconds, as the player gives them; partial seconds are dropped. */
fun formatMillis(millis: Long): String = if (millis < 0) "" else formatDuration(millis / 1000)
