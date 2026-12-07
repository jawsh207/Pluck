package app.music.pluck.extract

import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo

/**
 * [MusicSource] backed by NewPipe Extractor, which reads YouTube Music's pages and internal API
 * the way a browser would: no API key, no account. Each call runs on the IO dispatcher (the
 * extractor blocks while it fetches) and turns the extractor's errors into [SourceException]s.
 */
class NewPipeMusicSource private constructor(
    private val youtube: StreamingService,
    private val music: YouTubeMusicApi,
) : MusicSource {

    override suspend fun search(query: String, filter: SearchFilter) = call {
        val info = SearchInfo.getInfo(youtube, searchQuery(query, filter))
        markVideos(Results(info.relatedItems.mapNotNull { it.toMusicItem(filter == SearchFilter.Albums) }, info.nextPage.toNext()), filter)
    }

    override suspend fun moreSearch(query: String, filter: SearchFilter, page: NextPage) = call {
        markVideos(SearchInfo.getMoreItems(youtube, searchQuery(query, filter), page.page).toResults(filter == SearchFilter.Albums), filter)
    }

    /** Results of the Videos filter are all music videos; marks them so (Settings can hide them). */
    private fun markVideos(results: Results<MusicItem>, filter: SearchFilter): Results<MusicItem> =
        if (filter != SearchFilter.Videos) results else results.copy(items = results.items.map { if (it is Track) it.copy(isVideo = true) else it })

    override suspend fun suggestions(query: String) = call { music.suggestions(query) }

    override suspend fun home() = call { music.home() }

    override suspend fun explore() = call { music.explore() }

    override suspend fun collection(url: String) = call {
        // YouTube Music's album pages ("MPREb_…", as artist pages link them) come from YouTube
        // Music itself; albums and playlists found by search are playlist addresses NewPipe reads.
        val albumId = browseIdOf(url)?.takeIf { it.startsWith("MPREb_") }
        if (albumId != null) return@call music.album(albumId, url)
        // Playlists (YouTube Music's own, artists' "all songs", and albums kept as playlists) are
        // read from YouTube Music too, a part at a time; NewPipe is the fallback if that fails.
        val listId = runCatching { java.net.URI(url).query }.getOrNull()?.split('&')
            ?.firstOrNull { it.startsWith("list=") }?.removePrefix("list=")
        if (listId != null) {
            try {
                return@call music.playlist(listId, url, album = isAlbumUrl(url))
            } catch (e: SourceException.Broken) {
                // YouTube Music couldn't be read; NewPipe may still manage.
                if (listId.startsWith("RD")) throw e
            }
        }
        val info = PlaylistInfo.getInfo(youtube, url)
        val artwork = info.thumbnails.pick(ARTWORK_WIDTH)
        val album = isAlbumUrl(url)
        val tracks = info.relatedItems.mapNotNull { it.toTrack() }
        Collection(
            url = url,
            title = info.name,
            artist = info.uploaderName?.ifBlank { null },
            artworkUrl = artwork,
            trackCount = info.streamCount,
            // An album's songs all share its cover, which looks better than each video's frame.
            tracks = Results(if (album && artwork != null) tracks.map { it.copy(artworkUrl = artwork) } else tracks, info.nextPage.toNext()),
        )
    }

    override suspend fun moreTracks(collectionUrl: String, page: NextPage) = call {
        when (val at = page.value) {
            is MusicToken -> music.playlistPart(at.token)
            else -> PlaylistInfo.getMoreItems(youtube, collectionUrl, page.page).toTracks()
        }
    }

    override suspend fun artist(url: String) = call {
        val id = browseIdOf(url) ?: throw SourceException.Unavailable("This isn't an artist's page", null)
        val artist = music.artist(id, url)
        // YouTube Music lists top songs for nearly every artist; if it doesn't, their songs are
        // found by searching their name, keeping only songs credited to them.
        if (artist.songs.isNotEmpty()) return@call artist
        artist.copy(
            songs = searchByArtist(artist.name, SearchFilter.Songs).filterIsInstance<Track>()
                .filter { isByArtist(artist.name, url, it.artist, it.artistUrl) },
        )
    }

    /** The first part of a search for an artist's name, or nothing if it fails; the page still shows. */
    private fun searchByArtist(name: String, filter: SearchFilter): List<MusicItem> = try {
        SearchInfo.getInfo(youtube, searchQuery(name, filter)).relatedItems
            .mapNotNull { it.toMusicItem(filter == SearchFilter.Albums) }
    } catch (_: Exception) {
        emptyList()
    }

    override suspend fun radio(videoId: String) = call {
        // YouTube Music's own radio for the song; if that fails, the same radio read as a
        // playlist through NewPipe. Never plain YouTube's suggestions, which aren't all music.
        val radio = try {
            music.radio(videoId)
        } catch (_: SourceException) {
            null
        }
        radio?.takeIf { it.isNotEmpty() }
            ?: PlaylistInfo.getInfo(youtube, "${videoUrlOf(videoId)}&list=RDAMVM$videoId")
                .relatedItems.mapNotNull { it.toTrack() }
                .filter { it.id != videoId }
                .distinctBy { it.id }
    }

    override suspend fun audio(videoId: String, saveData: Boolean) = call {
        val info = StreamInfo.getInfo(youtube, videoUrlOf(videoId))
        // Only files fetched as plain files; YouTube's segmented ("OTF") ones need a manifest
        // built for them, which the player doesn't do.
        val options = info.audioStreams
            .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
            .map { it.toOption(info.duration) }
        val chosen = chooseAudio(options, saveData) ?: throw SourceException.Unavailable("This song has no audio YouTube will play", null)
        // How loud the song is, for evening out the volume; playing doesn't wait on it failing.
        val loudness = runCatching { music.loudness(videoId) }.getOrNull()
        PlayableAudio(chosen.url, chosen.mimeType, chosen.dashManifest, loudness)
    }

    /** The extractor's query for [query] with YouTube Music's own filter for [filter]. */
    private fun searchQuery(query: String, filter: SearchFilter) = youtube.searchQHFactory.fromQuery(
        query,
        listOf(
            when (filter) {
                SearchFilter.Songs -> YoutubeSearchQueryHandlerFactory.MUSIC_SONGS
                SearchFilter.Videos -> YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS
                SearchFilter.Albums -> YoutubeSearchQueryHandlerFactory.MUSIC_ALBUMS
                SearchFilter.Artists -> YoutubeSearchQueryHandlerFactory.MUSIC_ARTISTS
                SearchFilter.Playlists -> YoutubeSearchQueryHandlerFactory.MUSIC_PLAYLISTS
            },
        ),
        "",
    )

    /** Sets up the extractor once and makes the source. */
    companion object {
        /**
         * Starts the extractor with the app's OkHttp [client] and the phone's language and
         * country, which YouTube uses for titles and what it suggests.
         */
        fun start(client: OkHttpClient, locale: Locale): NewPipeMusicSource {
            NewPipe.init(
                HttpDownloader(client),
                Localization.fromLocale(locale),
                ContentCountry(locale.country.ifEmpty { "US" }),
            )
            return NewPipeMusicSource(ServiceList.YouTube, YouTubeMusicApi(client, locale))
        }

        /**
         * The app's one HTTP client: pages for the extractor, artwork, and the player's audio
         * requests (shaped by [StreamRequests]). Cacheable replies are kept in a small cache under
         * [cacheDir].
         */
        fun httpClient(cacheDir: File): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .cache(Cache(File(cacheDir, "http"), 16L * 1024 * 1024))
            // A network interceptor, so redirects between YouTube's media servers are shaped too.
            .addNetworkInterceptor(StreamRequests())
            .build()

        /**
         * Runs [block] off the main thread and turns what the extractor throws into a
         * [SourceException]. The extractor also throws plain runtime errors (a missing field when
         * YouTube changes a page), which count as [SourceException.Broken].
         */
        private suspend fun <T> call(block: () -> T): T = withContext(Dispatchers.IO) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SourceException) {
                throw e
            } catch (e: ReCaptchaException) {
                throw SourceException.Blocked(e)
            } catch (e: SignInConfirmNotBotException) {
                throw SourceException.Blocked(e)
            } catch (e: ContentNotAvailableException) {
                throw SourceException.Unavailable(unavailableReason(e), e)
            } catch (e: ParsingException) {
                // YouTube answering a data request with a web page (its consent or "unusual
                // traffic" page) is it turning this connection away, not a change to its pages.
                if (e.message?.contains("Got HTML document") == true) throw SourceException.Blocked(e)
                throw SourceException.Broken(e)
            } catch (e: IOException) {
                throw SourceException.Offline(e)
            } catch (e: ExtractionException) {
                throw SourceException.Broken(e)
            } catch (e: RuntimeException) {
                throw SourceException.Broken(e)
            }
        }

        /** A short explanation of why a song can't be played, for showing on screen. */
        private fun unavailableReason(e: ContentNotAvailableException): String = when (e) {
            is AgeRestrictedContentException -> "This song is age-restricted"
            is PrivateContentException -> "This is private"
            is GeographicRestrictionException -> "This isn't available in your country"
            is PaidContentException -> "This is for paying members only"
            else -> e.message?.takeIf { it.isNotBlank() } ?: "This isn't available"
        }
    }
}
