package app.music.pluck.extract

/**
 * Everything the app asks of YouTube Music. The screens and the player only use this, never
 * NewPipe Extractor directly, so the extractor can be updated (or a different one used for
 * part of the job) without touching them. Every call runs off the main thread and throws a
 * [SourceException] when it fails.
 */
interface MusicSource {
    /** Search results for [query], first part. */
    suspend fun search(query: String, filter: SearchFilter): Results<MusicItem>

    /** The next part of a search started with [search]. */
    suspend fun moreSearch(query: String, filter: SearchFilter, page: NextPage): Results<MusicItem>

    /** YouTube Music's Home page for someone without an account: its shelves, in order. */
    suspend fun home(): List<Shelf>

    /** YouTube Music's Explore page: new releases, charts and what's trending, as shelves. */
    suspend fun explore(): List<Shelf>

    /** YouTube's completions for what's been typed so far. */
    suspend fun suggestions(query: String): List<String>

    /** An album or playlist, with the first part of its tracks. */
    suspend fun collection(url: String): Collection

    /** A later part of a collection's tracks. */
    suspend fun moreTracks(collectionUrl: String, page: NextPage): Results<Track>

    /** An artist's page, with their songs and albums. */
    suspend fun artist(url: String): Artist

    /**
     * Songs to play after [videoId]: YouTube's mix for it, or failing that the songs it suggests
     * next to it. The song itself isn't included.
     */
    suspend fun radio(videoId: String): List<Track>

    /**
     * The audio file to play for [videoId], chosen from the files YouTube offers ([chooseAudio]);
     * with [saveData], the smallest instead of the best. The address stops working after some
     * hours, so it's asked for just before playing.
     */
    suspend fun audio(videoId: String, saveData: Boolean = false): PlayableAudio

    /**
     * How loud [videoId] is, in decibels against YouTube's target (for evening out the volume),
     * or null if unknown. A separate request, so it's only asked for when levelling is on.
     */
    suspend fun loudness(videoId: String): Float? = null
}

/** Why a [MusicSource] call failed, in terms a screen can explain to the user. */
sealed class SourceException(message: String, cause: Throwable?) : Exception(message, cause) {
    /** No connection, or the connection dropped. Trying again later may work. */
    class Offline(cause: Throwable) : SourceException("No connection", cause)

    /** YouTube wants to check the user is a person (a captcha, or "confirm you're not a bot"). */
    class Blocked(cause: Throwable) : SourceException("YouTube is blocking requests for now", cause)

    /** The song or page exists but can't be played: private, age-restricted, region-locked, paid or removed. */
    class Unavailable(val reason: String, cause: Throwable?) : SourceException(reason, cause)

    /** The page couldn't be read, usually because YouTube changed it; an extractor update fixes this. */
    class Broken(cause: Throwable) : SourceException("Couldn't read YouTube's page", cause)
}
