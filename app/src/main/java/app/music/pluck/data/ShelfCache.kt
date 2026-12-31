package app.music.pluck.data

import app.music.pluck.extract.ArtistSummary
import app.music.pluck.extract.CollectionKind
import app.music.pluck.extract.CollectionSummary
import app.music.pluck.extract.MusicItem
import app.music.pluck.extract.Shelf
import app.music.pluck.extract.Track
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Shelves kept on the phone, and when they were fetched (milliseconds since 1970). */
data class CachedShelves(val savedAt: Long, val shelves: List<Shelf>)

/**
 * YouTube Music's Home and Explore pages kept in the app's cache folder between launches, so each
 * tab shows what it showed last time straight away while a fresh copy loads, and a copy that's
 * still fresh isn't downloaded again. The same idea as Siphon's ListCache: each page is one small
 * JSON file under `lists/`; Android may clear the cache folder when space runs low, which just
 * means one slower start.
 */
class ShelfCache(cacheDir: File) {
    private val dir = File(cacheDir, "lists")

    /** The page saved as [name], or null if there isn't one (or it can't be read). */
    fun read(name: String): CachedShelves? = runCatching { decodeShelves(File(dir, "$name.json").readText()) }.getOrNull()

    /** Saves [shelves] as [name], fetched now. Written to a side file first, so a crash can't leave half a file. */
    fun write(name: String, shelves: List<Shelf>) {
        runCatching {
            dir.mkdirs()
            val temp = File(dir, "$name.json.tmp")
            temp.writeText(encodeShelves(CachedShelves(System.currentTimeMillis(), shelves)))
            temp.renameTo(File(dir, "$name.json"))
        }
    }
}

/** [cached] as JSON text. */
fun encodeShelves(cached: CachedShelves): String = buildJsonObject {
    put("savedAt", cached.savedAt)
    put(
        "shelves",
        buildJsonArray {
            cached.shelves.forEach { shelf ->
                add(
                    buildJsonObject {
                        put("title", shelf.title)
                        put("items", buildJsonArray { shelf.items.forEach { add(encodeItem(it)) } })
                    },
                )
            }
        },
    )
}.toString()

/** Shelves written by [encodeShelves]; entries it can't read are skipped, and shelves left empty dropped. */
fun decodeShelves(text: String): CachedShelves {
    val root = Json.parseToJsonElement(text).jsonObject
    val shelves = root["shelves"]?.jsonArray.orEmpty().mapNotNull { element ->
        val shelf = element.jsonObject
        val title = (shelf["title"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        val items = shelf["items"]?.jsonArray.orEmpty().mapNotNull { runCatching { decodeItem(it.jsonObject) }.getOrNull() }
        items.takeIf { it.isNotEmpty() }?.let { Shelf(title, it) }
    }
    return CachedShelves(root["savedAt"]?.jsonPrimitive?.longOrNull ?: 0, shelves)
}

/** One entry as JSON, with a "kind" saying which sort it is. */
private fun encodeItem(item: MusicItem): JsonObject = buildJsonObject {
    put("url", item.url)
    when (item) {
        is Track -> {
            put("kind", "track")
            put("id", item.id)
            put("title", item.title)
            put("artist", item.artist)
            put("artistUrl", item.artistUrl)
            put("artworkUrl", item.artworkUrl)
            put("durationSeconds", item.durationSeconds)
            if (item.isVideo) put("isVideo", true)
        }
        is CollectionSummary -> {
            put("kind", "collection")
            put("title", item.title)
            put("artist", item.artist)
            put("artworkUrl", item.artworkUrl)
            put("collectionKind", item.kind.name)
            put("trackCount", item.trackCount)
        }
        is ArtistSummary -> {
            put("kind", "artist")
            put("name", item.name)
            put("pictureUrl", item.pictureUrl)
            put("subscriberCount", item.subscriberCount)
        }
    }
}

/** An entry written by [encodeItem]. */
private fun decodeItem(json: JsonObject): MusicItem {
    fun text(key: String) = (json[key] as? JsonPrimitive)?.contentOrNull
    fun number(key: String) = (json[key] as? JsonPrimitive)?.longOrNull ?: -1
    val url = text("url") ?: error("no url")
    return when (text("kind")) {
        "track" -> Track(
            url = url,
            id = text("id") ?: error("no id"),
            title = text("title").orEmpty(),
            artist = text("artist").orEmpty(),
            artistUrl = text("artistUrl"),
            artworkUrl = text("artworkUrl"),
            durationSeconds = number("durationSeconds"),
            isVideo = text("isVideo") == "true",
        )
        "collection" -> CollectionSummary(
            url = url,
            title = text("title").orEmpty(),
            artist = text("artist"),
            artworkUrl = text("artworkUrl"),
            kind = CollectionKind.entries.firstOrNull { it.name == text("collectionKind") } ?: CollectionKind.Playlist,
            trackCount = number("trackCount"),
        )
        "artist" -> ArtistSummary(url, text("name").orEmpty(), text("pictureUrl"), number("subscriberCount"))
        else -> error("unknown kind")
    }
}
