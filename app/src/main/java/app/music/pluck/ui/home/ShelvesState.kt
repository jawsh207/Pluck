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

/** Rows made from something that has changed since are made again if they're at least this old. */
private const val CHANGED_AFTER_MS = 10 * 60_000L

/**
 * A tab's shelves (Home's, made from the user's music, or Explore's), kept as [name] in [cache] on the
 * phone, as Siphon keeps its Home. The first time the tab is shown, the saved copy appears at once
 * (no spinner, even offline); if it's more than [freshFor] ms old, a fresh copy is fetched with
 * [fetch] behind it and replaces it when it arrives. Only a first launch, with nothing saved,
 * waits on YouTube Music. Kept while the app runs, so switching tabs or screens doesn't reload
 * it; pulling the tab down loads it again, and [onRefreshFailed] hears why if that fails.
 */
@Stable
class ShelvesState(
    private val name: String,
    private val cache: ShelfCache,
    private val fetch: suspend () -> List<Shelf>,
    private val scope: CoroutineScope,
    private val freshFor: Long,
    private val onRefreshFailed: (SourceException) -> Unit = {},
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
    private var restored = false
    private var loading = false
    private var madeAt = 0L
    private var basis: Any? = null

    /**
     * Shows the saved copy and fetches a fresh one if it's stale, each time the tab is shown.
     * [basis] is what the shelves are made from, if that can change (the user's favourite
     * artists): when it has, they count as stale sooner.
     */
    fun load(basis: Any? = null) {
        if (started) {
            val age = System.currentTimeMillis() - madeAt
            if (restored && !loading && (age > freshFor || (basis != this.basis && age > CHANGED_AFTER_MS))) {
                this.basis = basis
                scope.launch { fetchNow() }
            }
            return
        }
        started = true
        this.basis = basis
        scope.launch {
            val saved = withContext(Dispatchers.IO) { cache.read(name) }
            if (saved != null && saved.shelves.isNotEmpty()) {
                shelves = saved.shelves
                madeAt = saved.savedAt
            }
            restored = true
            if (System.currentTimeMillis() - madeAt > freshFor) fetchNow()
        }
    }

    /** Fetches the page again (pulling the tab down, or Try again after a failure). */
    fun reload() {
        refreshing = shelves != null
        // One already loading behind the shelves will do.
        if (loading) return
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
            madeAt = System.currentTimeMillis()
            withContext(Dispatchers.IO) { cache.write(name, fresh) }
        } catch (e: SourceException) {
            error = e
            if (refreshing) onRefreshFailed(e)
        } finally {
            loading = false
            refreshing = false
        }
    }
}
