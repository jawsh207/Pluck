package app.music.pluck.ui.home

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.music.pluck.extract.Shelf
import app.music.pluck.extract.SourceException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * One of YouTube Music's pages of shelves (Home or Explore), loaded with [fetch] the first time
 * it's shown and kept while the app runs, so switching tabs or screens doesn't reload it. Pulling
 * the tab down loads it again.
 */
@Stable
class ShelvesState(private val fetch: suspend () -> List<Shelf>, private val scope: CoroutineScope) {
    /** The shelves, once loaded. */
    var shelves: List<Shelf>? by mutableStateOf(null)
        private set

    /** Whether a load is under way. */
    var loading by mutableStateOf(false)
        private set

    /** Why the last load failed, or null. Shelves already shown stay. */
    var error: SourceException? by mutableStateOf(null)
        private set

    /** Loads the page, unless it's loaded (or loading) already; [again] loads it anyway. */
    fun load(again: Boolean = false) {
        if (loading || (shelves != null && !again)) return
        loading = true
        error = null
        scope.launch {
            try {
                shelves = fetch()
            } catch (e: SourceException) {
                error = e
            } finally {
                loading = false
            }
        }
    }
}
