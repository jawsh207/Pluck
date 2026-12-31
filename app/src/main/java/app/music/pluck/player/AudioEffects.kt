package app.music.pluck.player

import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.pow
import kotlin.math.roundToInt

/** The most a quiet song is turned up, in decibels, so a very quiet one doesn't distort. */
private const val MAX_BOOST_DB = 6f

/**
 * The sound effects on the player's audio: the equalizer, and evening out the volume between
 * songs. Made once for the app; the playback service attaches it to the player's audio session
 * ([attach]) and the Equalizer screen changes it directly. Choices are kept in [prefs].
 *
 * Volume levelling uses how loud YouTube says each song is (its loudness in decibels against a
 * reference): a louder song is turned down by the player's volume, a quieter one turned up (by
 * at most [MAX_BOOST_DB]) with Android's loudness enhancer, as YouTube Music itself does.
 */
class AudioEffects(private val prefs: PlayerPrefs) {
    private var equalizer: Equalizer? = null
    private var enhancer: LoudnessEnhancer? = null

    /** The equalizer's bands' centre frequencies, in hertz; empty until a player is attached. */
    var bandFrequencies: List<Int> by mutableStateOf(emptyList())
        private set

    /** The lowest and highest level a band can be set to, in millibels. */
    var levelRange: IntRange by mutableStateOf(-1500..1500)
        private set

    /** The phone's equalizer presets ("Rock", "Jazz"…), by name. */
    var presets: List<String> by mutableStateOf(emptyList())
        private set

    /** Each band's current level, in millibels. */
    var bandLevels: List<Int> by mutableStateOf(emptyList())
        private set

    /** Starts the effects on the player's audio [sessionId] (again if it changed). */
    fun attach(sessionId: Int) {
        release()
        if (sessionId <= 0) return
        runCatching {
            val eq = Equalizer(0, sessionId)
            equalizer = eq
            bandFrequencies = (0 until eq.numberOfBands).map { eq.getCenterFreq(it.toShort()) / 1000 }
            levelRange = eq.bandLevelRange.let { it[0].toInt()..it[1].toInt() }
            presets = (0 until eq.numberOfPresets).map { eq.getPresetName(it.toShort()) }
            applyEqualizer()
        }
        runCatching { enhancer = LoudnessEnhancer(sessionId) }
    }

    /** Stops the effects (the player is going away). */
    fun release() {
        runCatching { equalizer?.release() }
        runCatching { enhancer?.release() }
        equalizer = null
        enhancer = null
    }

    /** Turns the equalizer on or off. */
    fun setEqualizerOn(on: Boolean) {
        prefs.equalizerOn = on
        applyEqualizer()
    }

    /** Chooses the phone's preset at [index]. */
    fun usePreset(index: Int) {
        prefs.equalizerPreset = index
        applyEqualizer()
    }

    /** Goes back to the user's own levels, or makes the preset's levels theirs if they have none. */
    fun useOwnLevels() {
        if (prefs.equalizerBands.isEmpty()) prefs.equalizerBands = bandLevels
        prefs.equalizerPreset = -1
        applyEqualizer()
    }

    /** Sets one band's level (in millibels), switching to the user's own levels. */
    fun setBand(band: Int, level: Int) {
        val levels = bandLevels.toMutableList()
        if (band !in levels.indices) return
        levels[band] = level.coerceIn(levelRange)
        prefs.equalizerBands = levels
        prefs.equalizerPreset = -1
        applyEqualizer()
    }

    /** Puts the saved choices into the equalizer, and reads back where each band ended up. */
    private fun applyEqualizer() {
        val eq = equalizer ?: return
        runCatching {
            eq.enabled = prefs.equalizerOn
            val preset = prefs.equalizerPreset
            if (preset in 0 until eq.numberOfPresets) {
                eq.usePreset(preset.toShort())
            } else {
                prefs.equalizerBands.forEachIndexed { band, level ->
                    if (band < eq.numberOfBands) eq.setBandLevel(band.toShort(), level.toShort())
                }
            }
            bandLevels = (0 until eq.numberOfBands).map { eq.getBandLevel(it.toShort()).toInt() }
        }
    }

    /**
     * Evens out a song's volume from its [loudnessDb] (null when unknown): returns the player
     * volume to use, and turns the enhancer up for quiet songs. Everything goes back to normal
     * when levelling is off or the loudness isn't known.
     */
    fun level(loudnessDb: Float?): Float {
        val db = loudnessDb?.takeIf { prefs.levelVolume } ?: 0f
        val boost = (-db).coerceIn(0f, MAX_BOOST_DB)
        runCatching {
            enhancer?.setTargetGain((boost * 100).roundToInt())
            enhancer?.enabled = boost > 0f
        }
        return if (db > 0f) 10f.pow(-db / 20f).coerceIn(0.05f, 1f) else 1f
    }
}
