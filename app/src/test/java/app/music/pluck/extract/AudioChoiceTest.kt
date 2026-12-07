package app.music.pluck.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioChoiceTest {
    private fun option(url: String, bitrate: Int, codec: String = "mp4a.40.2", kind: AudioKind? = null) =
        AudioOption(url = url, mimeType = null, bitrate = bitrate, codec = codec, audioKind = kind)

    @Test fun highestBitrateWins() {
        val chosen = chooseAudio(listOf(option("low", 48_000), option("high", 130_000), option("mid", 70_000)))
        assertEquals("high", chosen?.url)
    }

    @Test fun opusBreaksTies() {
        val chosen = chooseAudio(listOf(option("aac", 128_000), option("opus", 128_000, codec = "opus")))
        assertEquals("opus", chosen?.url)
    }

    @Test fun originalSoundBeatsDubs() {
        val chosen = chooseAudio(
            listOf(
                option("dub", 160_000, kind = AudioKind.Dubbed),
                option("original", 128_000, kind = AudioKind.Original),
                option("described", 160_000, kind = AudioKind.Descriptive),
            ),
        )
        assertEquals("original", chosen?.url)
    }

    @Test fun unmarkedBeatsMarkedDubsWhenNoOriginal() {
        val chosen = chooseAudio(listOf(option("dub", 160_000, kind = AudioKind.Dubbed), option("plain", 64_000)))
        assertEquals("plain", chosen?.url)
    }

    @Test fun savingDataPicksTheSmallestOpus() {
        val options = listOf(option("aac-low", 48_000), option("opus-low", 50_000, codec = "opus"), option("opus-high", 160_000, codec = "opus"))
        assertEquals("opus-low", chooseAudio(options, saveData = true)?.url)
        assertEquals("opus-high", chooseAudio(options)?.url)
    }

    @Test fun nothingToChoose() {
        assertNull(chooseAudio(emptyList()))
    }

    @Test fun albumAddresses() {
        assertTrue(isAlbumUrl("https://music.youtube.com/playlist?list=OLAK5uy_abc"))
        assertFalse(isAlbumUrl("https://music.youtube.com/playlist?list=PLabc"))
    }
}
