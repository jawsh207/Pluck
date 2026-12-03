package app.music.pluck.extract

/**
 * Whether a song or album credited to [credit] (with the artist page at [creditUrl], if known) is
 * by the artist named [name] whose page is [artistUrl]. Used when an artist's channel doesn't list
 * their music, so it's found by searching their name instead and the results have to be sorted
 * from other artists'. The same channel counts; otherwise the artist's name has to appear among
 * the credited names, which YouTube Music joins with commas, "&" and "and".
 */
fun isByArtist(name: String, artistUrl: String, credit: String?, creditUrl: String?): Boolean {
    val id = channelIdOf(artistUrl)
    if (id != null && creditUrl != null && channelIdOf(creditUrl) == id) return true
    val wanted = name.trim().lowercase()
    if (wanted.isEmpty() || credit == null) return false
    return credit.lowercase().split(CREDIT_SEPARATORS).any { it.trim() == wanted }
}

private val CREDIT_SEPARATORS = Regex(",|&| and | x | feat\\. | ft\\. |•")
