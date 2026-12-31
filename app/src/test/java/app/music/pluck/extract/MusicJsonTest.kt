package app.music.pluck.extract

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The YouTube Music readers against small answers shaped like YouTube Music's own (trimmed to
 * the fields that matter). The live tests check the real thing.
 */
class MusicJsonTest {
    private fun json(text: String) = Json.parseToJsonElement(text)

    private val artistRun = """{"text":"Daft Punk","navigationEndpoint":{"browseEndpoint":{"browseId":"UC_kRDKYrUlrbtrSiyu5Tflg",
        "browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}}}}"""

    private fun songRow(id: String, title: String, second: String, clock: String? = null) = """
        {"musicResponsiveListItemRenderer":{
          "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[
            {"url":"https://lh3.googleusercontent.com/abc=w60-h60-l90-rj","width":60,"height":60},
            {"url":"https://lh3.googleusercontent.com/abc=w120-h120-l90-rj","width":120,"height":120}]}}},
          "flexColumns":[
            {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$title",
              "navigationEndpoint":{"watchEndpoint":{"videoId":"$id"}}}]}}},
            {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[$second]}}}],
          ${if (clock != null) """"fixedColumns":[{"musicResponsiveListItemFixedColumnRenderer":{"text":{"runs":[{"text":"$clock"}]}}}],""" else ""}
          "playlistItemData":{"videoId":"$id"}}}"""

    @Test fun clocks() {
        assertEquals(225L, parseClock("3:45"))
        assertEquals(3723L, parseClock("1:02:03"))
        assertEquals(-1L, parseClock("3 min"))
        assertEquals(-1L, parseClock(null))
    }

    @Test fun artworkIsResizedOnlyForYouTubeMusicImages() {
        assertEquals("https://lh3.googleusercontent.com/x=w544-h544-l90-rj", resizeArtwork("https://lh3.googleusercontent.com/x=w60-h60-l90-rj", 544))
        assertEquals("https://i.ytimg.com/vi/abc/hqdefault.jpg", resizeArtwork("https://i.ytimg.com/vi/abc/hqdefault.jpg", 544))
    }

    @Test fun pageIds() {
        assertEquals("UC_kRDKYrUlrbtrSiyu5Tflg", browseIdOf("https://music.youtube.com/channel/UC_kRDKYrUlrbtrSiyu5Tflg"))
        assertEquals("MPREb_abc", browseIdOf(browseUrlOf("MPREb_abc")))
        assertNull(browseIdOf("https://music.youtube.com/watch?v=abc"))
    }

    @Test fun artistPage() {
        val page = json(
            """{"header":{"musicImmersiveHeaderRenderer":{
                "title":{"runs":[{"text":"Daft Punk"}]},
                "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://lh3.googleusercontent.com/p=w540-h225","width":540}]}}},
                "subscriptionButton":{"subscribeButtonRenderer":{"subscriberCountText":{"runs":[{"text":"9.87M"}]}}},
                "monthlyListenerCount":{"runs":[{"text":"25.1M monthly audience"}]}}},
              "contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
                {"musicShelfRenderer":{"title":{"runs":[{"text":"Top songs"}]},"contents":[
                  ${songRow("5NV6Rdv1a3I", "Get Lucky", artistRun)},
                  ${songRow("gAjR4_CbPpQ", "Instant Crush", """{"text":"1.2B plays"}""")}]}},
                {"musicCarouselShelfRenderer":{"contents":[
                  {"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"Random Access Memories"}]},
                    "thumbnailRenderer":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://lh3.googleusercontent.com/r=w226-h226","width":226}]}}},
                    "navigationEndpoint":{"browseEndpoint":{"browseId":"MPREb_ram","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ALBUM"}}}}}},
                  {"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"Justice"}]},
                    "navigationEndpoint":{"browseEndpoint":{"browseId":"UCjustice","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ARTIST"}}}}}},
                  {"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"French House"}]},
                    "navigationEndpoint":{"browseEndpoint":{"browseId":"VLRDCLAK5uy_fh","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_PLAYLIST"}}}}}}]}}
              ]}}}}]}}}""",
        )
        val artist = page.artistPage("https://music.youtube.com/channel/UC_kRDKYrUlrbtrSiyu5Tflg")
        assertEquals("Daft Punk", artist.name)
        assertEquals("9.87M", artist.subscribers)
        assertEquals("25.1M monthly audience", artist.audience)
        assertEquals(listOf("5NV6Rdv1a3I", "gAjR4_CbPpQ"), artist.songs.map { it.id })
        assertEquals("Daft Punk", artist.songs[0].artist)
        assertEquals("https://www.youtube.com/channel/UC_kRDKYrUlrbtrSiyu5Tflg", artist.songs[0].artistUrl)
        // A song whose second column is a play count is credited to the page's artist.
        assertEquals("Daft Punk", artist.songs[1].artist)
        assertEquals("https://lh3.googleusercontent.com/abc=w544-h544-l90-rj", artist.songs[0].artworkUrl)
        assertEquals(listOf("Random Access Memories"), artist.albums.map { it.title })
        assertEquals("https://music.youtube.com/browse/MPREb_ram", artist.albums[0].url)
        assertEquals(listOf("Justice"), artist.similar.map { it.name })
        assertEquals(listOf("French House"), artist.playlists.map { it.title })
    }

    @Test fun albumPage() {
        val page = json(
            """{"contents":{"twoColumnBrowseResultsRenderer":{
                "tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[{"musicResponsiveHeaderRenderer":{
                  "title":{"runs":[{"text":"Random Access Memories"}]},
                  "straplineTextOne":{"runs":[$artistRun]},
                  "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://lh3.googleusercontent.com/r=w544-h544","width":544}]}}}}}]}}}}],
                "secondaryContents":{"sectionListRenderer":{"contents":[{"musicShelfRenderer":{"contents":[
                  ${songRow("a1", "Give Life Back to Music", "", "4:34")},
                  ${songRow("a2", "The Game of Love", "", "5:21")}]}}]}}}}}""",
        )
        val album = page.albumPage("https://music.youtube.com/browse/MPREb_ram")
        assertEquals("Random Access Memories", album.title)
        assertEquals("Daft Punk", album.artist)
        assertEquals(listOf("a1", "a2"), album.tracks.items.map { it.id })
        assertEquals(274L, album.tracks.items[0].durationSeconds)
        assertEquals("Daft Punk", album.tracks.items[1].artist)
        assertEquals(2L, album.trackCount)
        assertNull(album.tracks.next)
    }

    @Test fun radioSkipsTheSeedAndVideoVersions() {
        fun panel(id: String, title: String) = """{"videoId":"$id","title":{"runs":[{"text":"$title"}]},
            "longBylineText":{"runs":[$artistRun,{"text":" • "},{"text":"Discovery"}]},"lengthText":{"runs":[{"text":"3:32"}]},
            "thumbnail":{"thumbnails":[{"url":"https://lh3.googleusercontent.com/t=w60-h60","width":60}]}}"""
        val answer = json(
            """{"contents":{"playlistPanelRenderer":{"contents":[
              {"playlistPanelVideoRenderer":${panel("seed", "One More Time")}},
              {"playlistPanelVideoWrapperRenderer":{"primaryRenderer":{"playlistPanelVideoRenderer":${panel("b", "Digital Love")}},
                "counterpart":[{"counterpartRenderer":{"playlistPanelVideoRenderer":${panel("video", "Digital Love (Official Video)")}}}]}},
              {"playlistPanelVideoRenderer":${panel("c", "Harder, Better, Faster, Stronger")}}]}}}""",
        )
        val songs = answer.radioSongs("seed")
        assertEquals(listOf("b", "c"), songs.map { it.id })
        assertEquals("Daft Punk", songs[0].artist)
        assertEquals(212L, songs[0].durationSeconds)
    }

    @Test fun homeShelves() {
        fun card(title: String, endpoint: String) = """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"$title"}]},
            "subtitle":{"runs":[{"text":"Album"},{"text":" • "},$artistRun]},
            "thumbnailRenderer":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://lh3.googleusercontent.com/c=w226-h226","width":226}]}}},
            "navigationEndpoint":$endpoint}}"""
        fun browse(id: String, type: String) = """{"browseEndpoint":{"browseId":"$id","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"$type"}}}}"""
        val page = json(
            """{"contents":{"sectionListRenderer":{"contents":[
              {"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"Quick picks"}]}}},
                "contents":[${songRow("q1", "One More Time", artistRun)}]}},
              {"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"New releases"}]}}},
                "contents":[
                  ${card("Homework", browse("MPREb_hw", "MUSIC_PAGE_TYPE_ALBUM"))},
                  ${card("Daft Hits", browse("VLRDCLAK5uy_hits", "MUSIC_PAGE_TYPE_PLAYLIST"))},
                  ${card("Thomas Bangalter", browse("UCtb", "MUSIC_PAGE_TYPE_ARTIST"))},
                  ${card("Around the World", """{"watchEndpoint":{"videoId":"w1"}}""")},
                  ${card("Chill", browse("FEmusic_moods", "MUSIC_PAGE_TYPE_UNKNOWN"))}]}},
              {"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"Moods"}]}}},"contents":[]}}
            ],"continuations":[{"nextContinuationData":{"continuation":"abc="}}]}}}""",
        )
        val shelves = page.shelves()
        assertEquals(listOf("Quick picks", "New releases"), shelves.map { it.title })
        assertEquals("q1", (shelves[0].items[0] as Track).id)
        val items = shelves[1].items
        assertEquals(4, items.size)
        assertEquals(CollectionKind.Album, (items[0] as CollectionSummary).kind)
        assertEquals("Daft Punk", (items[0] as CollectionSummary).artist)
        assertEquals("https://music.youtube.com/playlist?list=RDCLAK5uy_hits", items[1].url)
        assertEquals(CollectionKind.Playlist, (items[1] as CollectionSummary).kind)
        assertEquals("Thomas Bangalter", (items[2] as ArtistSummary).name)
        assertEquals("w1", (items[3] as Track).id)
        assertEquals("Daft Punk", (items[3] as Track).artist)
        assertEquals("abc=", page.nextShelvesToken())
    }

    @Test fun playlistPageKeepsEachSongsOwnArtist() {
        val page = json(
            """{"header":{"musicEditablePlaylistDetailHeaderRenderer":{"header":{"musicResponsiveHeaderRenderer":{
                "title":{"runs":[{"text":"Daft Hits"}]},
                "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://lh3.googleusercontent.com/p=w544-h544","width":544}]}}}}}}},
              "contents":{"musicPlaylistShelfRenderer":{"contents":[
                ${songRow("p1", "Get Lucky", artistRun)},
                ${songRow("p2", "Lose Yourself to Dance", """{"text":"Someone Else","navigationEndpoint":{"browseEndpoint":{"browseId":"UCelse"}}}""")}]}}}""",
        )
        val playlist = page.albumPage("https://music.youtube.com/playlist?list=RDCLAK5uy_hits", album = false)
        assertEquals("Daft Hits", playlist.title)
        assertEquals(listOf("Daft Punk", "Someone Else"), playlist.tracks.items.map { it.artist })
    }

    @Test fun songCounts() {
        assertEquals(123L, songCountIn("123 songs • 7 hours"))
        assertEquals(123L, songCountIn("1.2M views • 123 songs • 7 hours"))
        assertEquals(1234L, songCountIn("1,234 songs • 80+ hours"))
        assertEquals(1234L, songCountIn("12 k vues • 1\u202F234 titres • 80 heures"))
        assertEquals(12L, songCountIn("12 songs"))
        assertNull(songCountIn(null))
        assertNull(songCountIn("No songs"))
    }

    @Test fun suggestions() {
        val answer = json(
            """{"contents":[{"searchSuggestionsSectionRenderer":{"contents":[
              {"searchSuggestionRenderer":{"suggestion":{"runs":[{"text":"daft p","bold":true},{"text":"unk"}]}}},
              {"searchSuggestionRenderer":{"suggestion":{"runs":[{"text":"daft punk get lucky"}]}}},
              {"musicResponsiveListItemRenderer":{}}]}}]}""",
        )
        assertEquals(listOf("daft punk", "daft punk get lucky"), answer.suggestionTexts())
    }
}
