package app.music.pluck.extract

/**
 * A [MusicSource] that remembers recent answers for a while, so going back to something seen a
 * moment ago (an album, an artist, a search) shows it at once instead of downloading it again.
 * The same as Siphon's CachingVideoSource: kept in memory while the app runs, up to
 * [MAX_ENTRIES] answers, the least recently used going first.
 *
 * Only first parts are kept: later parts are asked for with a [NextPage] and are only wanted
 * once. How long an answer stays fresh depends on how fast it changes: albums, playlists and
 * artists 30 minutes; searches, suggestions and radio 10. Home and Explore are kept by their tabs
 * instead (on the phone too, between launches), and a song's audio is never kept here: its
 * address is looked up just before it plays, since it stops working after some hours.
 */
class CachingMusicSource(private val source: MusicSource, private val clock: () -> Long = System::currentTimeMillis) : MusicSource by source {
    private class Entry(val value: Any, val until: Long)

    private val entries = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?) = size > MAX_ENTRIES
    }

    /** The answer kept under [key] if still fresh; otherwise [load]'s, kept for [freshFor] ms. */
    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> kept(key: String, freshFor: Long, load: suspend () -> T): T {
        synchronized(entries) { entries[key] }?.let { if (it.until > clock()) return it.value as T }
        val value = load()
        synchronized(entries) { entries[key] = Entry(value, clock() + freshFor) }
        return value
    }

    override suspend fun search(query: String, filter: SearchFilter) = kept("search:$filter:$query", 10 * MINUTE) { source.search(query, filter) }

    override suspend fun suggestions(query: String) = kept("suggest:$query", 10 * MINUTE) { source.suggestions(query) }

    override suspend fun collection(url: String) = kept("collection:$url", 30 * MINUTE) { source.collection(url) }

    override suspend fun artist(url: String) = kept("artist:$url", 30 * MINUTE) { source.artist(url) }

    override suspend fun radio(videoId: String) = kept("radio:$videoId", 10 * MINUTE) { source.radio(videoId) }

    private companion object {
        const val MINUTE = 60_000L
        const val MAX_ENTRIES = 150
    }
}
