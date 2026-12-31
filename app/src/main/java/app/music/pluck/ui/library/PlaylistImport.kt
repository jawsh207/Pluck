package app.music.pluck.ui.library

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.music.pluck.data.Library
import app.music.pluck.extract.MusicSource
import app.music.pluck.extract.SourceException
import app.music.pluck.extract.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The most parts of a playlist read. */
private const val IMPORT_PARTS = 200

/** The most songs an imported playlist brings in. */
private const val IMPORT_LIMIT = 5000

/**
 * Bringing in a YouTube playlist: reads all its songs, a part at a time, and makes one of the user's
 * own playlists of them. Kept by the app rather than the dialog that starts it
 * ([ImportPlaylistDialog]), so turning the phone doesn't stop it. Used from the main thread.
 */
@Stable
class PlaylistImport(private val source: MusicSource, private val library: Library, private val scope: CoroutineScope) {
    /** Whether one is being read. */
    var busy by mutableStateOf(false)
        private set

    /** How many songs have been found so far. */
    var found by mutableIntStateOf(0)
        private set

    /** Why the last one failed, or null. */
    var problem by mutableStateOf<String?>(null)
        private set

    /** The new playlist, once it's made, until [clear]. */
    var made by mutableStateOf<Long?>(null)
        private set

    private var job: Job? = null

    /** Brings in the playlist or album at [url]. */
    fun start(url: String) {
        if (busy) return
        clear()
        busy = true
        job = scope.launch(Dispatchers.Main) {
            try {
                val collection = source.collection(url)
                val tracks = ArrayList<Track>(collection.tracks.items)
                found = tracks.size
                var next = collection.tracks.next
                var parts = 0
                // Counted too, in case YouTube keeps answering with nothing in it.
                while (next != null && tracks.size < IMPORT_LIMIT && ++parts < IMPORT_PARTS) {
                    val part = source.moreTracks(url, next)
                    tracks += part.items
                    found = tracks.size
                    next = part.next
                }
                val id = library.createPlaylist(collection.title)
                library.addAllToPlaylist(id, tracks.distinctBy { it.id })
                made = id
            } catch (e: SourceException) {
                problem = e.message
            } finally {
                busy = false
            }
        }
    }

    /** Says why a link can't be used. */
    fun refuse(why: String) {
        problem = why
    }

    /** Stops reading, making no playlist. */
    fun cancel() {
        job?.cancel()
        clear()
    }

    /** Forgets how the last one went. */
    fun clear() {
        problem = null
        made = null
        found = 0
    }
}
