package eu.kanade.tachiyomi.ui.reader.model

import eu.kanade.domain.chapter.model.toDbChapter
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.ui.reader.loader.PageLoader
import kotlinx.coroutines.flow.MutableStateFlow
import tachiyomi.core.common.util.system.logcat

/** A route owns this chapter's mutable pages and loader, even when another route opens the same database chapter. */
class ReaderChapter(val chapter: Chapter) {

    val stateFlow = MutableStateFlow<State>(State.Wait)
    var state: State
        get() = stateFlow.value
        set(value) {
            stateFlow.value = value
        }

    val pages: List<ReaderPage>?
        get() = (state as? State.Loaded)?.pages

    var pageLoader: PageLoader? = null

    var requestedPage: Int = 0

    private var references = 0

    constructor(chapter: tachiyomi.domain.chapter.model.Chapter) : this(chapter.toDbChapter())

    fun ref() {
        references++
    }

    // KMK -->
    /** The load that owns this chapter until it settles. Read and written under this chapter's lock. */
    internal var loadAttempt: Any? = null
    // KMK <--

    fun unref() {
        references--
        if (references == 0) {
            if (pageLoader != null) {
                logcat { "Recycling chapter ${chapter.name}" }
            }
            release()
        }
    }

    // KMK -->
    /**
     * Recycles this chapter's loader and leaves the chapter waiting. A load still running can no longer
     * publish. Loaders are recycled under the chapter's lock, so a loader is never recycled twice.
     */
    internal fun release() = synchronized(this) {
        loadAttempt = null
        pageLoader?.let { if (!it.isRecycled) it.recycle() }
        pageLoader = null
        state = State.Wait
    }

    /** Set while this chapter's download is being removed. A load waits for it, then opens the chapter. */
    internal var downloadRemoval: kotlinx.coroutines.CompletableDeferred<Unit>? = null
        private set

    /** Releases a chapter the viewer no longer shows and claims it for [removal], unless a load is running. */
    internal fun releaseForDownloadRemoval(removal: kotlinx.coroutines.CompletableDeferred<Unit>): Boolean = synchronized(this) {
        // A pass that already ended (a late answer) changes nothing.
        if (state == State.Loading || removal.isCompleted) return false
        release()
        downloadRemoval = removal
        true
    }

    internal fun endDownloadRemoval(removal: kotlinx.coroutines.CompletableDeferred<Unit>) = synchronized(this) {
        if (downloadRemoval === removal) downloadRemoval = null
    }

    /** Recycles a loader one of this chapter's loads created, once. */
    internal fun recycleOnce(loader: PageLoader) = synchronized(this) {
        if (!loader.isRecycled) loader.recycle()
    }
    // KMK <--

    sealed interface State {
        data object Wait : State
        data object Loading : State
        data class Error(val error: Throwable) : State
        data class Loaded(val pages: List<ReaderPage>) : State
    }
}
