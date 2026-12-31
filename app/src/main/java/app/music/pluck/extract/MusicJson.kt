package app.music.pluck.extract

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * Reading YouTube Music's own answers (YouTubeMusicApi.kt) into the app's types. YouTube Music's
 * JSON is deeply nested and its wrappers move around between versions, so these readers look
 * for the pieces they need by name wherever they are (findAll, findFirst) rather than following
 * one fixed path, and anything missing just leaves a field empty.
 */

/** [this] as a JSON object, or null. */
internal fun JsonElement?.obj(): JsonObject? = this as? JsonObject

/** [this] as a JSON array, or null. */
internal fun JsonElement?.arr(): JsonArray? = this as? JsonArray

/** [this] as a string, or null. */
internal fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

/** The element at [keys] (object keys and array indexes) under [this], or null if any step is missing. */
internal fun JsonElement?.at(vararg keys: Any): JsonElement? {
    var here: JsonElement? = this
    for (key in keys) {
        here = when (key) {
            is String -> here.obj()?.get(key)
            is Int -> here.arr()?.getOrNull(key)
            else -> null
        } ?: return null
    }
    return here
}

/**
 * The text of a YouTube text field: its "runs" joined, or its "simpleText". Null when empty.
 */
internal fun JsonElement?.text(): String? {
    val o = obj() ?: return null
    o["simpleText"].str()?.let { return it.ifBlank { null } }
    return o["runs"].arr()?.joinToString("") { it.at("text").str().orEmpty() }?.ifBlank { null }
}

/**
 * Every object stored under [key] anywhere inside [this], in document order. Found objects
 * aren't searched further, and nothing under "counterpart" is searched (YouTube Music puts the
 * video version of each queue song there).
 */
internal fun JsonElement.findAll(key: String): List<JsonObject> {
    val out = ArrayList<JsonObject>()
    fun walk(e: JsonElement) {
        when (e) {
            is JsonObject -> for ((k, v) in e) {
                if (k == "counterpart") continue
                if (k == key && v is JsonObject) out += v else walk(v)
            }
            is JsonArray -> e.forEach(::walk)
            else -> Unit
        }
    }
    walk(this)
    return out
}

/** The first object stored under [key] anywhere inside [this] (see [findAll]), or null. */
internal fun JsonElement.findFirst(key: String): JsonObject? = findAll(key).firstOrNull()

/**
 * The best artwork address from a YouTube "thumbnails" list somewhere inside [this]: YouTube
 * Music's own images are asked for at [size] pixels square (their addresses carry the size);
 * other images use the widest one listed.
 */
internal fun JsonElement?.artwork(size: Int = ARTWORK_WIDTH): String? {
    val list = (this?.findFirstArray("thumbnails")) ?: return null
    val widest = list.mapNotNull { it.obj() }.maxByOrNull { it["width"]?.toString()?.toIntOrNull() ?: 0 }
    val url = widest?.get("url").str() ?: return null
    return resizeArtwork(url, size)
}

/** The first array stored under [key] anywhere inside [this]. */
private fun JsonElement.findFirstArray(key: String): JsonArray? {
    when (this) {
        is JsonObject -> {
            (this[key] as? JsonArray)?.let { return it }
            for (v in values) v.findFirstArray(key)?.let { return it }
        }
        is JsonArray -> for (v in this) v.findFirstArray(key)?.let { return it }
        else -> Unit
    }
    return null
}

private val SIZED = Regex("=w\\d+-h\\d+")

/**
 * [url] asked for at [size] pixels square, when it's one of YouTube Music's images
 * (googleusercontent addresses ending in "=w60-h60-…"); other addresses are kept as they are.
 */
fun resizeArtwork(url: String, size: Int): String =
    if (url.contains("googleusercontent.com") && SIZED.containsMatchIn(url)) url.replace(SIZED, "=w$size-h$size") else url

/** A length written "3:45" or "1:02:03" in seconds, or -1 if it isn't one. */
fun parseClock(text: String?): Long {
    val parts = text?.trim()?.split(':') ?: return -1
    if (parts.size !in 2..3) return -1
    var total = 0L
    for (p in parts) total = total * 60 + (p.toLongOrNull() ?: return -1)
    return total
}

/** The browse id a navigation endpoint leads to, such as an artist's "UC…" or an album's "MPREb_…". */
private fun JsonElement?.browseId(): String? = at("browseEndpoint", "browseId").str()

/**
 * Whether a watch endpoint plays a music video or someone's upload rather than the song's own
 * audio track ("ATV"), by YouTube Music's label for it. Unlabelled counts as a song.
 */
private fun JsonElement?.isVideoEndpoint(): Boolean =
    at("watchEndpoint", "watchEndpointMusicSupportedConfigs", "watchEndpointMusicConfig", "musicVideoType").str()
        ?.let { it == "MUSIC_VIDEO_TYPE_OMV" || it == "MUSIC_VIDEO_TYPE_UGC" } ?: false

/** The page type a navigation endpoint leads to, such as "MUSIC_PAGE_TYPE_ALBUM". */
private fun JsonElement?.pageType(): String? =
    at("browseEndpoint", "browseEndpointContextSupportedConfigs", "browseEndpointContextMusicConfig", "pageType").str()

/** YouTube Music's address for a page with [browseId]. */
fun browseUrlOf(browseId: String): String = "https://music.youtube.com/browse/$browseId"

/** The id of a page from its address: an artist's channel id or an album's browse id. */
fun browseIdOf(url: String): String? {
    val path = runCatching { java.net.URI(url.trim()).path }.getOrNull() ?: return null
    val prefix = listOf("/channel/", "/browse/").firstOrNull { path.startsWith(it) } ?: return null
    return path.removePrefix(prefix).substringBefore('/').ifBlank { null }
}

/** The artists credited in [runs] (a text's runs): their names joined, and the first one's page. */
private fun artistsIn(runs: JsonArray?): Pair<String?, String?> {
    val artists = runs.orEmpty().mapNotNull { it.obj() }.filter {
        val id = it["navigationEndpoint"].browseId()
        id != null && (id.startsWith("UC") || it["navigationEndpoint"].pageType() == "MUSIC_PAGE_TYPE_ARTIST")
    }
    if (artists.isEmpty()) return null to null
    val names = artists.mapNotNull { it["text"].str() }.joinToString(", ")
    val url = artists.first()["navigationEndpoint"].browseId()?.let(::channelUrlOf)
    return names.ifBlank { null } to url
}

/**
 * A song row (musicResponsiveListItemRenderer) as a [Track], or null if it isn't a playable song.
 * Rows in an album don't repeat the artist or the cover, so [artist], [artistUrl] and [artwork]
 * fill those in when the row has none.
 */
internal fun JsonObject.songRow(artist: String? = null, artistUrl: String? = null, artwork: String? = null): Track? {
    val columns = this["flexColumns"].arr().orEmpty().map { it.at("musicResponsiveListItemFlexColumnRenderer", "text") }
    val titleRun = columns.firstOrNull().at("runs", 0)
    val id = at("playlistItemData", "videoId").str()
        ?: titleRun.at("navigationEndpoint", "watchEndpoint", "videoId").str()
        ?: findFirst("watchEndpoint")?.get("videoId").str()
        ?: return null
    val title = columns.firstOrNull().text() ?: return null
    val (credited, creditedUrl) = artistsIn(columns.getOrNull(1).at("runs").arr())
    val clock = this["fixedColumns"].arr()?.firstNotNullOfOrNull {
        parseClock(it.at("musicResponsiveListItemFixedColumnRenderer", "text").text()).takeIf { s -> s >= 0 }
    } ?: -1
    return Track(
        url = "https://music.youtube.com/watch?v=$id",
        id = id,
        title = title,
        artist = credited ?: artist ?: columns.getOrNull(1).text()?.substringBefore(" • ").orEmpty(),
        artistUrl = creditedUrl ?: artistUrl,
        artworkUrl = this["thumbnail"].artwork() ?: artwork,
        durationSeconds = clock,
        isVideo = titleRun.at("navigationEndpoint").isVideoEndpoint() ||
            findFirst("playNavigationEndpoint").isVideoEndpoint(),
    )
}

/**
 * A card (musicTwoRowItemRenderer) as an album, or null if it's something else. [artist] is who
 * the card's page belongs to, since cards on an artist's page don't repeat it.
 */
internal fun JsonObject.albumCard(artist: String?): CollectionSummary? {
    val endpoint = this["navigationEndpoint"]
    val id = endpoint.browseId() ?: return null
    if (endpoint.pageType() != "MUSIC_PAGE_TYPE_ALBUM" && !id.startsWith("MPREb_")) return null
    return CollectionSummary(
        url = browseUrlOf(id),
        title = this["title"].text() ?: return null,
        artist = artist,
        artworkUrl = this["thumbnailRenderer"].artwork(),
        kind = CollectionKind.Album,
        trackCount = -1,
    )
}

/** A song in a radio or "up next" list (playlistPanelVideoRenderer) as a [Track], or null. */
internal fun JsonObject.queueSong(): Track? {
    val id = this["videoId"].str() ?: return null
    val title = this["title"].text() ?: return null
    val byline = this["longBylineText"] ?: this["shortBylineText"]
    val (credited, creditedUrl) = artistsIn(byline.at("runs").arr())
    return Track(
        url = "https://music.youtube.com/watch?v=$id",
        id = id,
        title = title,
        artist = credited ?: byline.text()?.substringBefore(" • ").orEmpty(),
        artistUrl = creditedUrl,
        artworkUrl = this["thumbnail"].artwork(),
        durationSeconds = parseClock(this["lengthText"].text()),
        isVideo = this["navigationEndpoint"].isVideoEndpoint(),
    )
}

/** An artist's page (browse answer for their channel id) as an [Artist]. */
internal fun JsonElement.artistPage(url: String): Artist {
    val header = findFirst("musicImmersiveHeaderRenderer") ?: findFirst("musicVisualHeaderRenderer")
        ?: throw SourceException.Broken(IllegalStateException("Artist page has no header"))
    val name = header["title"].text() ?: throw SourceException.Broken(IllegalStateException("Artist page has no name"))
    val picture = (header["foregroundThumbnail"] ?: header["thumbnail"]).artwork(PICTURE_WIDTH)
    val banner = header["thumbnail"].artwork(BANNER_WIDTH)
    val songShelf = findFirst("musicShelfRenderer")
    val songs = songShelf?.get("contents").arr().orEmpty()
        .mapNotNull { it.at("musicResponsiveListItemRenderer").obj()?.songRow(artist = name, artistUrl = url) }
        .distinctBy { it.id }
    // The shelf's "Show all" (its title or the button under it) leads to a playlist of all their songs.
    val allSongs = (songShelf?.at("bottomEndpoint") ?: songShelf?.at("title", "runs", 0, "navigationEndpoint"))
        ?.at("browseEndpoint", "browseId").str()?.takeIf { it.startsWith("VL") }
    val cards = findAll("musicCarouselShelfRenderer")
        .flatMap { shelf -> shelf["contents"].arr().orEmpty().mapNotNull { it.at("musicTwoRowItemRenderer").obj() } }
    val albums = cards.mapNotNull { it.albumCard(name) }.distinctBy { it.url }
    // The page's other rows: artists its listeners also like, and playlists it's in.
    val others = cards.mapNotNull { it.cardItem() }.distinctBy { it.url }
    return Artist(
        url = url,
        name = name,
        pictureUrl = picture,
        bannerUrl = banner,
        subscribers = header.at("subscriptionButton", "subscribeButtonRenderer", "subscriberCountText").text(),
        audience = header["monthlyListenerCount"].text(),
        songs = songs,
        albums = albums,
        allSongsUrl = allSongs?.let { playlistUrlOf(it.removePrefix("VL")) },
        similar = others.filterIsInstance<ArtistSummary>(),
        playlists = others.filterIsInstance<CollectionSummary>().filter { it.kind == CollectionKind.Playlist },
    )
}

/**
 * An album's page (browse answer for its "MPREb_…" id), or with [album] false a playlist's ("VL…"),
 * as a [Collection] with the songs the page lists. A long playlist comes in parts: the next one
 * is asked for with the token in [Results.next] ([playlistPart]).
 */
internal fun JsonElement.albumPage(url: String, album: Boolean = true): Collection {
    val header = findFirst("musicResponsiveHeaderRenderer") ?: findFirst("musicDetailHeaderRenderer")
        ?: findFirst("musicEditablePlaylistDetailHeaderRenderer")
        ?: throw SourceException.Broken(IllegalStateException("Album or playlist page has no header"))
    val title = header["title"].text() ?: header.findFirst("title")?.text()
        ?: throw SourceException.Broken(IllegalStateException("Album or playlist page has no title"))
    // The newer header names the artist on its own line; the older one among "Album • Artist • 2013".
    val strapline = header.at("straplineTextOne", "runs").arr()
    val (credited, creditedUrl) = artistsIn(strapline ?: header.at("subtitle", "runs").arr())
    val artist = credited ?: header["straplineTextOne"].text()
    val artwork = (header["thumbnail"] ?: header).artwork()
    // An album's songs share its artist and cover; a playlist's songs each have their own.
    val shelf = findFirst("musicPlaylistShelfRenderer") ?: findFirst("musicShelfRenderer")
    val tracks = shelf?.get("contents").arr().orEmpty().mapNotNull {
        val row = it.at("musicResponsiveListItemRenderer").obj() ?: return@mapNotNull null
        if (album) row.songRow(artist, creditedUrl, artwork) else row.songRow()
    }
    // A playlist's song count, when the header says ("123 songs • 7 hours").
    val count = songCountIn(header.at("secondSubtitle").text())
    return Collection(
        url = url,
        title = title,
        artist = artist,
        artworkUrl = artwork,
        trackCount = count ?: tracks.size.toLong(),
        tracks = Results(tracks, shelf?.nextShelvesToken()?.let { NextPage(MusicToken(it)) }),
    )
}

/**
 * How many songs a playlist's or album's details line says it has ("123 songs • 7 hours"), or null.
 * Public playlists say how often they've been viewed first ("1.2M views • 123 songs • 7 hours"), so
 * it's found by where it comes, before the length, which works in every language.
 */
internal fun songCountIn(details: String?): Long? {
    val parts = details?.split('•') ?: return null
    val songs = if (parts.size >= 3) parts[parts.size - 2] else parts[0]
    return Regex("\\d[\\d,.\\s\\u00A0\\u202F]*").find(songs)?.value?.filter(Char::isDigit)?.toLongOrNull()
}

/** Where a part of a YouTube Music list carries on: its continuation token. */
internal data class MusicToken(val token: String)

/** A later part of a playlist (an answer to its continuation): its songs, and where it carries on. */
internal fun JsonElement.playlistPart(): Results<Track> = Results(
    findAll("musicResponsiveListItemRenderer").mapNotNull { it.songRow() },
    nextShelvesToken()?.let { NextPage(MusicToken(it)) },
)

/** How much louder than YouTube's reference level a song is, from its player answer. */
internal fun JsonElement.loudnessDb(): Float? =
    (at("playerConfig", "audioConfig", "loudnessDb") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toFloatOrNull()

/**
 * A card (musicTwoRowItemRenderer) from YouTube Music's Home or Explore page as whatever it
 * leads to: a song or video, an album, a playlist or an artist. Null for anything else (moods,
 * podcasts…).
 */
internal fun JsonObject.cardItem(): MusicItem? {
    val endpoint = this["navigationEndpoint"]
    val title = this["title"].text() ?: return null
    val artwork = this["thumbnailRenderer"].artwork()
    val (credited, creditedUrl) = artistsIn(this["subtitle"].at("runs").arr())
    endpoint.at("watchEndpoint", "videoId").str()?.let { id ->
        return Track(
            url = "https://music.youtube.com/watch?v=$id",
            id = id,
            title = title,
            artist = credited ?: this["subtitle"].text()?.substringAfterLast(" • ").orEmpty(),
            artistUrl = creditedUrl,
            artworkUrl = artwork,
            durationSeconds = -1,
            isVideo = endpoint.isVideoEndpoint(),
        )
    }
    val id = endpoint.browseId() ?: return null
    return when {
        endpoint.pageType() == "MUSIC_PAGE_TYPE_ALBUM" || id.startsWith("MPREb_") ->
            CollectionSummary(browseUrlOf(id), title, credited, artwork, CollectionKind.Album, -1)
        endpoint.pageType() == "MUSIC_PAGE_TYPE_PLAYLIST" || id.startsWith("VL") ->
            CollectionSummary(playlistUrlOf(id.removePrefix("VL")), title, credited, artwork, CollectionKind.Playlist, -1)
        endpoint.pageType() == "MUSIC_PAGE_TYPE_ARTIST" || id.startsWith("UC") ->
            ArtistSummary(channelUrlOf(id), title, this["thumbnailRenderer"].artwork(PICTURE_WIDTH), -1)
        else -> null
    }
}

/**
 * The album or playlist a pasted link points at, as the address the app opens it by: any YouTube
 * or YouTube Music link with a "list=" (a playlist, or a song played from one), or a YouTube Music
 * album's page. Null if it's neither.
 */
fun collectionUrlFromLink(link: String): String? {
    val text = link.trim()
    val uri = runCatching { java.net.URI(text) }.getOrNull() ?: return null
    val host = uri.host.orEmpty().lowercase()
    if (!host.endsWith("youtube.com") && host != "youtu.be") return null
    uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("list=") }?.removePrefix("list=")?.takeIf { it.isNotBlank() }
        ?.let { return playlistUrlOf(it) }
    return browseIdOf(text)?.takeIf { it.startsWith("MPREb_") || it.startsWith("VL") }?.let {
        if (it.startsWith("VL")) playlistUrlOf(it.removePrefix("VL")) else browseUrlOf(it)
    }
}

/** YouTube Music's address for the playlist with [listId]. */
fun playlistUrlOf(listId: String): String = "https://music.youtube.com/playlist?list=$listId"

/**
 * The shelves on a Home or Explore page: each titled row of cards or songs, with what it holds.
 * Shelves left empty (all moods, say) are dropped.
 */
internal fun JsonElement.shelves(): List<Shelf> =
    (findAll("musicCarouselShelfRenderer") + findAll("musicImmersiveCarouselShelfRenderer")).mapNotNull { shelf ->
        val title = shelf["header"]?.findFirst("title")?.text() ?: return@mapNotNull null
        val items = shelf["contents"].arr().orEmpty().mapNotNull { entry ->
            entry.at("musicTwoRowItemRenderer").obj()?.cardItem()
                ?: entry.at("musicResponsiveListItemRenderer").obj()?.songRow()
        }.distinctBy { it.url }
        items.takeIf { it.isNotEmpty() }?.let { Shelf(title, it) }
    }

/** Where a Home page carries on (its next shelves), or null at the end. */
internal fun JsonElement.nextShelvesToken(): String? =
    findFirst("nextContinuationData")?.get("continuation").str()
        ?: findFirst("continuationCommand")?.get("token").str()

/** The songs in a radio or "up next" answer, without the one it started from. */
internal fun JsonElement.radioSongs(seed: String): List<Track> =
    findAll("playlistPanelVideoRenderer").mapNotNull { it.queueSong() }.filter { it.id != seed }.distinctBy { it.id }

/** The suggested searches in a suggestions answer. */
internal fun JsonElement.suggestionTexts(): List<String> =
    findAll("searchSuggestionRenderer").mapNotNull { it["suggestion"].text() }.distinct()
