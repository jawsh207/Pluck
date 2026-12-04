package app.music.pluck.extract

import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.services.youtube.ItagItem
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/*
 * Turning NewPipe Extractor's types into the app's own (Models.kt). This is the file that
 * changes when an extractor release renames or reshapes something.
 */

/** Artwork fills a list row's square or the now-playing screen; 544 px covers both on most phones. */
internal const val ARTWORK_WIDTH = 544

/** Artist pictures are small circles in lists, bigger on their page. */
internal const val PICTURE_WIDTH = 400

/** Banners span the screen. */
internal const val BANNER_WIDTH = 1280

/** The extractor's image sizes, as the app's [ImageOption]s, choosing one for [width]. */
internal fun List<Image>.pick(width: Int): String? =
    pickImage(map { ImageOption(it.url, it.width, it.height) }, width)

/**
 * Whether an address is an album's. YouTube Music's album pages have "MPREb_" ids, and it also
 * keeps every album, single and EP as a playlist whose id starts with "OLAK5uy_"; playlists
 * people make have other ids.
 */
fun isAlbumUrl(url: String): Boolean = url.contains("list=OLAK5uy_") || url.contains("/browse/MPREb_")

/**
 * A list entry from the extractor as the app's [MusicItem], or null for kinds the app doesn't
 * show (and for songs without a usable video id). [albums] says the entry came from an albums
 * search, so a playlist entry is an album even if its id doesn't say so.
 */
internal fun InfoItem.toMusicItem(albums: Boolean = false): MusicItem? = when (this) {
    is StreamInfoItem -> toTrack()
    is ChannelInfoItem -> ArtistSummary(
        url = url,
        name = name,
        pictureUrl = thumbnails.pick(PICTURE_WIDTH),
        subscriberCount = subscriberCount,
    )
    is PlaylistInfoItem -> CollectionSummary(
        url = url,
        title = name,
        artist = uploaderName?.ifBlank { null },
        artworkUrl = thumbnails.pick(ARTWORK_WIDTH),
        kind = if (albums || isAlbumUrl(url)) CollectionKind.Album else CollectionKind.Playlist,
        trackCount = streamCount,
    )
    else -> null
}

/** A song in a list as the app's [Track], or null if its address has no video id. */
internal fun StreamInfoItem.toTrack(): Track? {
    val id = videoIdOf(url) ?: return null
    return Track(
        url = url,
        id = id,
        title = name,
        artist = uploaderName.orEmpty(),
        artistUrl = uploaderUrl?.ifBlank { null },
        artworkUrl = thumbnails.pick(ARTWORK_WIDTH),
        durationSeconds = duration,
    )
}

/** One part of a list from the extractor, keeping only the kinds the app shows. */
internal fun InfoItemsPage<out InfoItem>.toResults(albums: Boolean = false): Results<MusicItem> =
    Results(items.mapNotNull { it.toMusicItem(albums) }, nextPage.toNext())

/** One part of a list from the extractor, keeping only the songs. */
internal fun InfoItemsPage<out InfoItem>.toTracks(): Results<Track> =
    Results(items.mapNotNull { (it as? StreamInfoItem)?.toTrack() }, nextPage.toNext())

/** The extractor's "next page" as the app's opaque [NextPage]; null when the list has ended. */
internal fun Page?.toNext(): NextPage? = if (Page.isValid(this)) NextPage(this!!) else null

/** The extractor's page back out of a [NextPage] this package made. */
internal val NextPage.page: Page get() = value as Page

/**
 * A DASH manifest for one of YouTube's audio files, built from what the extractor knows about
 * it (no network), or null if it can't be built. Playing the file through it makes the player
 * fetch it in small ranges, which YouTube's servers accept; a single request for the whole file
 * is refused or slowed to a crawl.
 */
private fun dashManifestFor(url: String, itag: ItagItem?, durationSeconds: Long): String? = try {
    itag?.let { YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(url, it, durationSeconds) }
} catch (_: Exception) {
    null
}

/** An audio stream as an [AudioOption]. */
internal fun AudioStream.toOption(durationSeconds: Long) = AudioOption(
    url = content,
    mimeType = format?.mimeType,
    bitrate = bitrate,
    codec = codec,
    audioKind = when (audioTrackType) {
        null -> null
        AudioTrackType.ORIGINAL -> AudioKind.Original
        AudioTrackType.DUBBED -> AudioKind.Dubbed
        AudioTrackType.DESCRIPTIVE -> AudioKind.Descriptive
        else -> AudioKind.Other
    },
    dashManifest = dashManifestFor(content, itagItem, durationSeconds),
)
