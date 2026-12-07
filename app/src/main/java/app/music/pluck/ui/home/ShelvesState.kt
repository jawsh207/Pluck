package app.music.pluck.ui.home

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.music.pluck.data.ShelfCache
import app.music.pluck.extract.Shelf
import app.music.pluck.extract.SourceException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How long a saved page is shown without asking YouTube Music again. */
private const val FRESH_FOR_MS = 30 * 60_000L

/**
 * One of YouTube Music's pages of shelves (Home or Explore), kept as [name] in [cache] on the
 * phone, as Siphon keeps its Home. The first time the tab is shown, the saved copy appears at once
 * (no spinner, even offline); if it's more than half an hour old, a fresh copy is fetched with
 * [fetch] behind it and replaces it when it arrives. Only a first launch, with nothing saved,
 * waits on YouTube Music. Kept while the app runs, so switching tabs or screens doesn't reload
 * it; pulling the tab down loads it again.
 */
@Stable
class ShelvesState(
    private val name: String,
    private val cache: ShelfCache,
    private val fetch: suspend () -> List<Shelf>,
    private val scope: CoroutineScope,
) {
    /** The shelves: the saved copy, then the fresh one once loaded. */
    var shelves: List<Shelf>? by mutableStateOf(null)
        private set

    /** Whether the user pulled the tab down and the page is loading again. */
    var refreshing by mutableStateOf(false)
        private set

    /** Why the last load failed, or null. Shelves already shown stay. */
    var error: SourceException? by mutableStateOf(null)
        private set

    private var started = false
    private var loading = false

    /** Shows the saved copy and fetches a fresh one if it's stale; does nothing after the first call. */
    fun load() {
        if (started) return
        started = true
        scope.launch {
            val saved = withContext(Dispatchers.IO) { cache.read(name) }
            if (saved != null && saved.shelves.isNotEmpty()) shelves = saved.shelves
            if (saved == null || saved.shelves.isEmpty() || System.currentTimeMillis() - saved.savedAt > FRESH_FOR_MS) fetchNow()
        }
    }

    /** Fetches the page again (pulling the tab down, or Try again after a failure). */
    fun reload() {
        if (loading) return
        refreshing = shelves != null
        scope.launch { fetchNow() }
    }

    /** Fetches the page, shows it and saves it for next time. */
    private suspend fun fetchNow() {
        if (loading) return
        loading = true
        error = null
        try {
            val fresh = fetch()
            shelves = fresh
            withContext(Dispatchers.IO) { cache.write(name, fresh) }
        } catch (e: SourceException) {
            error = e
        } finally {
            loading = false
            refreshing = false
        }
    }
}
