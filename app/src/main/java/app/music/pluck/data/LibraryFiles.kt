package app.music.pluck.data

import app.music.pluck.extract.CollectionKind
import app.music.pluck.extract.Track
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** One of the user's playlists in a library file: its name and songs, in order. */
data class SavedPlaylist(val name: String, val tracks: List<Track>)

/**
 * Everything in the user's library that's worth keeping in a file (Settings → Export library):
 * liked songs, their own playlists, saved albums and playlists, and followed artists. History
 * isn't included; it's only for Recently played and Home.
 */
data class LibrarySnapshot(
    val liked: List<Track>,
    val playlists: List<SavedPlaylist>,
    val collections: List<SavedCollection>,
    val artists: List<FollowedArtist>,
)

/** The format's name and version, written into every file. */
private const val FORMAT = "pluck-library"
private const val VERSION = 1

/** [snapshot] as the JSON text of a library file. */
fun encodeLibrary(snapshot: LibrarySnapshot): String = buildJsonObject {
    put("format", FORMAT)
    put("version", VERSION)
    put("liked", buildJsonArray { snapshot.liked.forEach { add(encodeTrack(it)) } })
    put(
        "playlists",
        buildJsonArray {
            snapshot.playlists.forEach { playlist ->
                add(
                    buildJsonObject {
                        put("name", playlist.name)
                        put("songs", buildJsonArray { playlist.tracks.forEach { add(encodeTrack(it)) } })
                    },
                )
            }
        },
    )
    put(
        "collections",
        buildJsonArray {
            snapshot.collections.forEach {
                add(
                    buildJsonObject {
                        put("url", it.url)
                        put("title", it.title)
                        put("artist", it.artist)
                        put("artworkUrl", it.artworkUrl)
                        put("kind", it.kind.name)
                        put("savedAt", it.savedAt)
                    },
                )
            }
        },
    )
    put(
        "artists",
        buildJsonArray {
            snapshot.artists.forEach {
                add(
                    buildJsonObject {
                        put("url", it.url)
                        put("name", it.name)
                        put("pictureUrl", it.pictureUrl)
                        put("followedAt", it.followedAt)
                    },
                )
            }
        },
    )
}.toString()

/**
 * A library file written by [encodeLibrary], or null if [text] isn't one. Entries it can't read are
 * skipped.
 */
fun decodeLibrary(text: String): LibrarySnapshot? {
    val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
    if ((root["format"] as? JsonPrimitive)?.contentOrNull != FORMAT) return null
    fun list(key: String): JsonArray = (root[key] as? JsonArray) ?: JsonArray(emptyList())
    return LibrarySnapshot(
        liked = list("liked").mapNotNull(::decodeTrack),
        playlists = list("playlists").mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            val name = o.text("name") ?: return@mapNotNull null
            SavedPlaylist(name, (o["songs"] as? JsonArray)?.mapNotNull(::decodeTrack).orEmpty())
        },
        collections = list("collections").mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            SavedCollection(
                url = o.text("url") ?: return@mapNotNull null,
                title = o.text("title").orEmpty(),
                artist = o.text("artist"),
                artworkUrl = o.text("artworkUrl"),
                kind = CollectionKind.entries.firstOrNull { it.name == o.text("kind") } ?: CollectionKind.Playlist,
                savedAt = o.number("savedAt") ?: 0,
            )
        },
        artists = list("artists").mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            FollowedArtist(o.text("url") ?: return@mapNotNull null, o.text("name").orEmpty(), o.text("pictureUrl"), o.number("followedAt") ?: 0)
        },
    )
}

/** A song as JSON. */
private fun encodeTrack(track: Track): JsonObject = buildJsonObject {
    put("id", track.id)
    put("title", track.title)
    put("artist", track.artist)
    put("artistUrl", track.artistUrl)
    put("artworkUrl", track.artworkUrl)
    put("durationSeconds", track.durationSeconds)
}

/** A song written by [encodeTrack], or null. */
private fun decodeTrack(element: JsonElement): Track? {
    val o = element as? JsonObject ?: return null
    val id = o.text("id") ?: return null
    return SongFields(id, o.text("title").orEmpty(), o.text("artist").orEmpty(), o.text("artistUrl"), o.text("artworkUrl"), o.number("durationSeconds") ?: -1).toTrack()
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.number(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
