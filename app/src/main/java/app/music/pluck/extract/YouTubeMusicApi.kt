package app.music.pluck.extract

import java.io.IOException
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper

/**
 * A small client for YouTube Music's own internal API ("InnerTube", as music.youtube.com's web
 * player uses it), for the parts NewPipe Extractor reads from plain YouTube instead: suggestions,
 * artist pages, albums and radio. Asking YouTube Music directly means only its music catalog
 * comes back.
 *
 * Which version of the web player to claim to be isn't written here: NewPipe Extractor works it
 * out from YouTube Music itself (and keeps it up to date with its releases), along with the
 * headers the web player sends. Calls block; [NewPipeMusicSource] runs them off the main thread.
 */
internal class YouTubeMusicApi(private val client: OkHttpClient, private val locale: Locale) {

    /** Suggested searches for what's been typed so far. */
    fun suggestions(input: String): List<String> =
        post("music/get_search_suggestions") { put("input", input) }.suggestionTexts()

    /** An artist's page by their channel [id], kept under [url]. */
    fun artist(id: String, url: String): Artist = post("browse") { put("browseId", id) }.artistPage(url)

    /** An album's page by its "MPREb_…" [id], kept under [url]. */
    fun album(id: String, url: String): Collection = post("browse") { put("browseId", id) }.albumPage(url)

    /** YouTube Music's radio for the song [videoId]: what its "up next" fills with. */
    fun radio(videoId: String): List<Track> = post("next") {
        put("videoId", videoId)
        put("playlistId", "RDAMVM$videoId")
        put("isAudioOnly", true)
        put("enablePersistentPlaylistPanel", true)
    }.radioSongs(videoId)

    /**
     * Sends a request to the InnerTube [endpoint] with the web player's context and the fields
     * [body] adds, and returns the answer. YouTube asking for a captcha, or refusing too many
     * requests, is [SourceException.Blocked]; any other refusal [SourceException.Broken].
     */
    private fun post(endpoint: String, body: JsonObjectBuilder.() -> Unit): JsonElement {
        val version = YoutubeParsingHelper.getYoutubeMusicClientVersion()
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", version)
                    put("hl", locale.language.ifEmpty { "en" })
                    put("gl", locale.country.ifEmpty { "US" })
                    put("platform", "DESKTOP")
                    put("utcOffsetMinutes", 0)
                }
                putJsonObject("user") { put("lockedSafetyMode", false) }
            }
            body()
        }
        val request = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false")
            .post(payload.toString().toRequestBody(JSON))
            .header("User-Agent", HttpDownloader.USER_AGENT)
            .header("Cookie", YoutubeParsingHelper.generateConsentCookie())
            .apply {
                YoutubeParsingHelper.getYoutubeMusicHeaders().forEach { (name, values) -> values.forEach { addHeader(name, it) } }
            }
            .build()
        client.newCall(request).execute().use { reply ->
            val text = reply.body.string()
            when {
                reply.code == 429 -> throw SourceException.Blocked(IOException("YouTube Music answered HTTP 429"))
                !reply.isSuccessful -> throw SourceException.Broken(IOException("YouTube Music answered HTTP ${reply.code} to $endpoint"))
                text.trimStart().startsWith("<") -> throw SourceException.Blocked(IOException("YouTube Music answered with a web page"))
            }
            return Json.parseToJsonElement(text).takeIf { it is JsonObject }
                ?: throw SourceException.Broken(IOException("YouTube Music's answer to $endpoint isn't JSON"))
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}
