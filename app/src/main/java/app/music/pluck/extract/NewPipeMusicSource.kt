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
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/**
 * [MusicSource] backed by NewPipe Extractor, which reads YouTube Music's pages and internal API
 * the way a browser would: no API key, no account. Each call runs on the IO dispatcher (the
 * extractor blocks while it fetches) and turns the extractor's errors into [SourceException]s.
 */
class NewPipeMusicSource private constructor(private val youtube: StreamingService) : MusicSource {

    override suspend fun search(query: String, filter: SearchFilter) = call {
        val info = SearchInfo.getInfo(youtube, searchQuery(query, filter))
        Results(info.relatedItems.mapNotNull { it.toMusicItem(filter == SearchFilter.Albums) }, info.nextPage.toNext())
    }

    override suspend fun moreSearch(query: String, filter: SearchFilter, page: NextPage) = call {
        SearchInfo.getMoreItems(youtube, searchQuery(query, filter), page.page).toResults(filter == SearchFilter.Albums)
    }

    override suspend fun suggestions(query: String) = call {
        youtube.suggestionExtractor.suggestionList(query)
    }

    override suspend fun collection(url: String) = call {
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
        PlaylistInfo.getMoreItems(youtube, collectionUrl, page.page).toTracks()
    }

    override suspend fun artist(url: String) = call {
        val info = ChannelInfo.getInfo(youtube, url)
        val songsTab = info.tabs.firstOrNull { it.contentFilters.firstOrNull() == ChannelTabs.TRACKS }
            ?: info.tabs.firstOrNull { it.contentFilters.firstOrNull() == ChannelTabs.VIDEOS }
        val albumsTab = info.tabs.firstOrNull { it.contentFilters.firstOrNull() == ChannelTabs.ALBUMS }
        val songs = songsTab?.let { tab -> tabItems(tab).mapNotNull { (it as? StreamInfoItem)?.toTrack() } }.orEmpty()
        val albums = albumsTab?.let { tab ->
            tabItems(tab).mapNotNull { it.toMusicItem(albums = true) as? CollectionSummary }
        }.orEmpty()
        Artist(
            url = info.url,
            name = info.name,
            pictureUrl = info.avatars.pick(PICTURE_WIDTH),
            bannerUrl = info.banners.pick(BANNER_WIDTH),
            subscriberCount = info.subscriberCount,
            // Many artists' channels (YouTube Music's own artist pages especially) list no songs
            // or releases, so then they're found by searching the artist's name.
            songs = songs.ifEmpty {
                searchByArtist(info.name, SearchFilter.Songs).filterIsInstance<Track>()
                    .filter { isByArtist(info.name, info.url, it.artist, it.artistUrl) }
            },
            albums = albums.ifEmpty {
                searchByArtist(info.name, SearchFilter.Albums).filterIsInstance<CollectionSummary>()
                    .filter { isByArtist(info.name, info.url, it.artist, null) }
            },
        )
    }

    /** The first part of a search for an artist's name, or nothing if it fails; the page still shows. */
    private fun searchByArtist(name: String, filter: SearchFilter): List<MusicItem> = try {
        SearchInfo.getInfo(youtube, searchQuery(name, filter)).relatedItems
            .mapNotNull { it.toMusicItem(filter == SearchFilter.Albums) }
    } catch (_: Exception) {
        emptyList()
    }

    /** The first part of a channel tab, or nothing if it can't be read; the rest of the page still shows. */
    private fun tabItems(tab: ListLinkHandler) = try {
        ChannelTabInfo.getInfo(youtube, tab).relatedItems
    } catch (_: Exception) {
        emptyList()
    }

    override suspend fun radio(videoId: String) = call {
        // YouTube Music's own radio for the song, then the plain YouTube mix; both are playlists
        // whose ids are built from the song's.
        val mix = listOf("RDAMVM$videoId", "RD$videoId").firstNotNullOfOrNull { list ->
            try {
                PlaylistInfo.getInfo(youtube, "${videoUrlOf(videoId)}&list=$list")
                    .relatedItems.mapNotNull { it.toTrack() }.takeIf { it.size > 1 }
            } catch (_: Exception) {
                // Not every song has a mix; fall back to the next kind.
                null
            }
        }
        (mix ?: StreamInfo.getInfo(youtube, videoUrlOf(videoId)).relatedItems.mapNotNull { (it as? StreamInfoItem)?.toTrack() })
            .filter { it.id != videoId }
            .distinctBy { it.id }
    }

    override suspend fun audio(videoId: String) = call {
        val info = StreamInfo.getInfo(youtube, videoUrlOf(videoId))
        // Only files fetched as plain files; YouTube's segmented ("OTF") ones need a manifest
        // built for them, which the player doesn't do.
        val options = info.audioStreams
            .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
            .map { it.toOption(info.duration) }
        val chosen = chooseAudio(options) ?: throw SourceException.Unavailable("This song has no audio YouTube will play", null)
        PlayableAudio(chosen.url, chosen.mimeType, chosen.dashManifest)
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
            return NewPipeMusicSource(ServiceList.YouTube)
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
