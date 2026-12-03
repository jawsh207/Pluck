package app.music.pluck.extract

/**
 * Picks the audio file to play from those YouTube offers for a song: its own sound rather than a
 * dub or described version (the original track when YouTube marks one, otherwise any track not
 * marked), then the highest bitrate, then Opus over AAC at the same bitrate, since Opus sounds
 * better at YouTube's sizes. Null when there's nothing to choose from.
 */
fun chooseAudio(options: List<AudioOption>): AudioOption? {
    val original = options.filter { it.audioKind == AudioKind.Original }
    val unmarked = options.filter { it.audioKind == null }
    val pool = original.ifEmpty { unmarked }.ifEmpty { options }
    return pool.maxWithOrNull(compareBy<AudioOption>({ it.bitrate }, { if (it.codec.orEmpty().lowercase().startsWith("opus")) 1 else 0 }))
}
