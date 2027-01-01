package eu.kanade.tachiyomi.ui.reader

import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.ui.reader.loader.ArchiveReaderDegradation
import eu.kanade.tachiyomi.ui.reader.loader.ChapterLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import exh.metadata.metadata.RaisedSearchMetadata
import tachiyomi.domain.category.model.CategoryReadingMode
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga

/** All mutable resources that must move together when the reader changes manga routes. */
internal class ReaderRouteState(
    val generation: Long,
    val manga: Manga,
    val metadata: RaisedSearchMetadata?,
    val mergedManga: Map<Long, Manga>?,
    val unfilteredChapterList: List<Chapter>,
    val chapterList: List<ReaderChapter>,
    val loader: ChapterLoader,
    val incognitoMode: Boolean,
    val selectedChapterId: Long,
    val dateRelativeTime: Boolean,
    val autoScrollFrequency: Float,
    val archiveDegradations: List<ArchiveReaderDegradation>,
    private val restoreQueuedDownload: (Download) -> Unit,
    val preview: Boolean = false,
    /** The mode this manga's categories chose, for a manga without a reading mode of its own. */
    val categoryReadingMode: CategoryReadingMode? = null,
) {
    // KMK: populated before commit and discarded with the route.
    var comparison: ReaderMainPair? = null

    private val releaseLock = Any()

    @Volatile
    private var released = false

    @Volatile
    var viewerChapters: ViewerChapters? = null

    @Volatile
    var pendingDownload: Download? = null

    // KMK: chapters finished here whose downloads "Last read chapter" removes once the reader has moved past them.
    val finishedDownloads: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    // KMK: loads opening each chapter (until published); their downloads aren't removed meanwhile.
    private val openingChapters = java.util.concurrent.ConcurrentHashMap<Long, Int>()

    fun beginOpening(chapterId: Long) {
        openingChapters.merge(chapterId, 1, Int::plus)
    }

    fun endOpening(chapterId: Long) {
        openingChapters.computeIfPresent(chapterId) { _, count -> (count - 1).takeIf { it > 0 } }
    }

    fun isOpening(chapterId: Long): Boolean = openingChapters.containsKey(chapterId)

    // KMK: the page-selection serial when each chapter was last shown; a finish from before it isn't recorded.
    private val shownAt = HashMap<Long, Long>()

    // The page selection that finished each recorded chapter, when known.
    private val finishedAtSelection = HashMap<Long, Long>()

    /**
     * A chapter shown again after [selection] keeps its download while reading (until Back), unless it's finished
     * again: a record from a finish after [selection] (the visit being shown) stays.
     */
    fun chapterShown(chapterId: Long, selection: Long) = synchronized(shownAt) {
        shownAt[chapterId] = selection
        val finishedAt = finishedAtSelection[chapterId]
        if (finishedAt == null || finishedAt <= selection) {
            finishedDownloads.remove(chapterId)
            finishedAtSelection.remove(chapterId)
        }
    }

    /** Records a finished chapter whose download goes once the reader moves past it, unless [finishedAt] is stale. */
    fun recordFinished(chapterId: Long, finishedAt: Long?): Boolean = synchronized(shownAt) {
        val shown = shownAt[chapterId]
        if (finishedAt != null && shown != null && finishedAt <= shown) return false
        finishedDownloads.add(chapterId)
        // The latest finish counts: a delayed earlier one doesn't replace it.
        if (finishedAt != null) finishedAtSelection.merge(chapterId, finishedAt, ::maxOf)
        true
    }

    fun isReleased(): Boolean = released

    fun release() {
        val viewer: ViewerChapters?
        val download: Download?
        synchronized(releaseLock) {
            if (released) return
            released = true
            viewer = viewerChapters
            viewerChapters = null
            download = pendingDownload
            pendingDownload = null
        }

        viewer?.unref()
        // KMK: under each chapter's lock, so a load still running cannot publish into a released route.
        chapterList.forEach(ReaderChapter::release)
        download?.let(restoreQueuedDownload)
    }
}
