package app.music.pluck.extract

/**
 * Picks the audio file to play from those YouTube offers for a song: its own sound rather than a
 * dub or described version (the original track when YouTube marks one, otherwise any track not
 * marked), then the highest bitrate, then Opus over AAC at the same bitrate, since Opus sounds
 * better at YouTube's sizes. With [saveData] (Settings), the lowest bitrate instead, still
 * preferring Opus, which sounds far better than AAC when small. Null when there's nothing to
 * choose from.
 */
fun chooseAudio(options: List<AudioOption>, saveData: Boolean = false): AudioOption? {
    val original = options.filter { it.audioKind == AudioKind.Original }
    val unmarked = options.filter { it.audioKind == null }
    val pool = original.ifEmpty { unmarked }.ifEmpty { options }
    val opus = { o: AudioOption -> if (o.codec.orEmpty().lowercase().startsWith("opus")) 1 else 0 }
    return if (saveData) {
        pool.minWithOrNull(compareBy<AudioOption>({ -opus(it) }, { it.bitrate }))
    } else {
        pool.maxWithOrNull(compareBy<AudioOption>({ it.bitrate }, { opus(it) }))
    }
}
