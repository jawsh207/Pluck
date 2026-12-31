package app.music.pluck.ui

import androidx.lifecycle.ViewModel
import app.music.pluck.extract.MusicSource
import app.music.pluck.ui.collection.CollectionStates
import app.music.pluck.ui.search.SearchState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Search results and the albums and playlists opened lately, for as long as the app is open, so
 * coming back to one, or turning the phone, finds everything that had loaded, at the same place.
 */
class KeptLists(source: MusicSource) : ViewModel() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** The search screen's results. */
    val search = SearchState(source, scope)

    /** The albums and playlists opened lately. */
    val collections = CollectionStates(source, scope)

    override fun onCleared() = scope.cancel()
}
