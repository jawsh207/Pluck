package app.music.pluck.data

import app.music.pluck.extract.PlayableAudio
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * The last audio file found for each song, kept in the cache folder (`resolved/`). The song
 * cache keeps a song's audio by the song and file, not by its address, so a song played before
 * can be played again without a connection: when YouTube can't be reached, the player uses the
 * file remembered here and the cache supplies its data. Small files; Android may clear them with
 * the rest of the cache.
 */
class AudioMemory(cacheDir: File) {
    private val dir = File(cacheDir, "resolved")

    /** Remembers [audio] as the file for [videoId]. */
    fun remember(videoId: String, audio: PlayableAudio) {
        runCatching {
            dir.mkdirs()
            val json = buildJsonObject {
                put("url", audio.url)
                put("mimeType", audio.mimeType)
                put("dashManifest", audio.dashManifest)
                audio.loudnessDb?.let { put("loudnessDb", it) }
            }
            val temp = File(dir, "$videoId.json.tmp")
            temp.writeText(json.toString())
            temp.renameTo(File(dir, "$videoId.json"))
        }
    }

    /** The file last found for [videoId], or null. */
    fun recall(videoId: String): PlayableAudio? = runCatching {
        val o = Json.parseToJsonElement(File(dir, "$videoId.json").readText()).jsonObject
        fun s(key: String) = (o[key] as? JsonPrimitive)?.contentOrNull
        PlayableAudio(s("url") ?: return null, s("mimeType"), s("dashManifest"), (o["loudnessDb"] as? JsonPrimitive)?.floatOrNull)
    }.getOrNull()
}
