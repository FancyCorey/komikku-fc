package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import com.hippo.unifile.UniFile
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.rethrowIfFatal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.storage.extension
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.CategoryChoices
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.interactor.GetAllManga
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.i18n.MR
import tachiyomi.source.local.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

internal data class DownloadEnqueueResult(
    val requested: Int = 0,
    val queued: Int = 0,
    val unavailable: Int = 0,
    val cleaningUp: Int = 0,
) {
    operator fun plus(other: DownloadEnqueueResult) = DownloadEnqueueResult(
        requested + other.requested,
        queued + other.queued,
        unavailable + other.unavailable,
        cleaningUp + other.cleaningUp,
    )

    fun enqueueMessage(
        context: Context,
        @StringRes emptySelectionMessage: Int = R.string.kmk_enqueue_selection_empty,
    ): String = when {
        requested == 0 -> context.getString(emptySelectionMessage)
        queued == 0 && cleaningUp > 0 -> context.getString(R.string.kmk_download_enqueue_during_cleanup)
        queued == 0 && unavailable > 0 -> context.getString(R.string.kmk_enqueue_source_empty)
        queued == 0 -> context.getString(R.string.kmk_enqueue_duplicate_empty)
        queued < requested -> context.resources.getQuantityString(R.plurals.kmk_enqueue_partial, requested, queued, requested)
        else -> context.resources.getQuantityString(R.plurals.kmk_enqueue_success, queued, queued)
    }
}

/**
 * This class is used to manage chapter downloads in the application. It must be instantiated once
 * and retrieved through dependency injection. You can use this class to queue new chapters or query
 * downloaded chapters.
 */
class DownloadManager(
    private val context: Context,
    private val provider: DownloadProvider = Injekt.get(),
    private val cache: DownloadCache = Injekt.get(),
    private val getCategories: GetCategories = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val downloadPreferences: DownloadPreferences = Injekt.get(),
    // Gates DOWNLOAD_DELETED recording below
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val downloader: Downloader = Downloader(context, provider, cache),
    // KMK: lets a removal after reading see a chapter a refresh adds while it runs.
    private val chapterWrites: ChapterWrites = ChapterWrites.Database,
) {

    val isRunning: Boolean
        get() = downloader.isRunning

    /**
     * Queue to delay the deletion of a list of chapters until triggered.
     */
    private val pendingDeleter = DownloadPendingDeleter(context)
    private val pendingDeletionLock = Mutex()
    private val getChapter: GetChapter by injectLazy()

    val queueState
        get() = downloader.queueState

    val leadingActiveDownload
        get() = downloader.leadingActiveDownload

    // For use by DownloadService only
    internal suspend fun downloaderStart(
        isStopped: () -> Boolean,
        onStarted: (Job) -> Unit = {},
        isNetworkUsable: () -> Boolean,
    ) = downloader.startFromWorker(isStopped, onStarted, isNetworkUsable)

    fun downloaderStop(reason: String? = null) = downloader.stop(reason)

    internal fun pauseDownloadSession(session: Job) = downloader.pauseSession(session)

    internal fun stopDownloadSession(reason: String, session: Job?) = downloader.stopSession(reason, session)

    val isDownloaderRunning
        get() = DownloadJob.isRunningFlow(context)

    /**
     * Tells the downloader to begin downloads.
     */
    fun startDownloads() = downloader.requestStart()

    fun retrySourceDownloads(sourceId: Long) = downloader.retrySource(sourceId)

    /**
     * Tells the downloader to pause downloads.
     */
    fun pauseDownloads() {
        downloader.pause()
        downloader.stop()
    }

    /**
     * Empties the download queue.
     */
    fun clearQueue() {
        downloader.clearQueue()
        downloader.stop()
    }

    /**
     * Returns the download from queue if the chapter is queued for download
     * else it will return null which means that the chapter is not queued for download
     *
     * @param chapterId the chapter to check.
     */
    fun getQueuedDownloadOrNull(chapterId: Long): Download? {
        return queueState.value.find { it.chapter.id == chapterId }
    }

    fun startDownloadNow(chapterId: Long) = downloader.startDownloadNow(chapterId)

    /**
     * Reorders the download queue.
     *
     * @param downloads value to set the download queue to
     */
    fun reorderQueue(downloads: List<Download>) {
        downloader.updateQueue(downloads)
    }

    /**
     * Tells the downloader to enqueue the given list of chapters.
     *
     * @param manga the manga of the chapters.
     * @param chapters the list of chapters to enqueue.
     * @param autoStart whether to start the downloader after enqueing the chapters.
     */
    fun downloadChapters(
        manga: Manga,
        chapters: List<Chapter>,
        autoStart: Boolean = true,
        // KMK -->
        /** Asked for by preloading while reading online, not by hand. */
        preload: Boolean = false,
        /** Asked for by reading ahead, not by hand: a preload it asks for again stays one. */
        ahead: Boolean = false,
        // KMK <--
    ) {
        enqueueChapters(manga, chapters, autoStart, preload = preload, ahead = ahead)
    }

    internal fun enqueueChapters(
        manga: Manga,
        chapters: List<Chapter>,
        autoStart: Boolean = true,
        onSettled: ((List<Long>) -> Unit)? = null,
        // KMK -->
        preload: Boolean = false,
        ahead: Boolean = false,
        // KMK <--
    ): DownloadEnqueueResult {
        // KMK: downloading a chapter again cancels a removal still queued for it, such as one kept to retry, unless the
        // download is turned away because the title is being cleaned up. Under the pending queue's lock, which a removal
        // holds while it checks that and takes the chapter off the download queue or deletes its folder.
        return synchronized(pendingDeleter) {
            // Preloading marks only the chapters it adds: not those already saved or queued, such as by hand. Under the
            // lock, so a download by hand can't come between this check and the mark.
            val preloaded = if (!preload) {
                emptyList()
            } else {
                chapters.filter { chapter ->
                    getQueuedDownloadOrNull(chapter.id) == null &&
                        !isChapterDownloaded(chapter.name, chapter.scanlator, chapter.url, manga.ogTitle, manga.source, manga.id)
                }.map { it.id }
            }
            downloader.queueChapters(manga, chapters, autoStart, onSettled).also { result ->
                if (result.cleaningUp == 0) {
                    if (preload) {
                        // Marked once accepted. A preload asks again for chapters already read and queued for
                        // removal: that isn't a reason to keep them.
                        exh.download.TemporaryPreloads.add(downloadPreferences, preloaded)
                    } else if (!ahead) {
                        // Asked for by hand: that cancels a queued removal, and a chapter an earlier, cancelled preload
                        // marked keeps this download. Reading ahead does neither.
                        pendingDeleter.removeChapters(chapters, manga)
                        exh.download.TemporaryPreloads.forget(downloadPreferences, chapters.map { it.id })
                    }
                }
            }
        }
    }

    /**
     * Tells the downloader to enqueue the given list of downloads at the start of the queue.
     *
     * @param downloads the list of downloads to enqueue.
     */
    fun addDownloadsToStartOfQueue(downloads: List<Download>) = downloader.prioritizeDownloads(downloads)

    /** Builds pages from the directory already resolved by the download provider. */
    internal fun buildPagesFromDownload(chapterDir: UniFile?): List<Page> {
        val files = chapterDir?.listFiles().orEmpty()
            .filter { it.isFile && ImageUtil.isImage(it.name) { it.openInputStream() } }

        if (files.isEmpty()) {
            throw Exception(context.stringResource(MR.strings.page_list_empty_error))
        }

        return files.sortedBy { it.name }
            .mapIndexed { i, file ->
                Page(i, uri = file.uri).apply { status = Page.State.Ready }
            }
    }

    /**
     * Returns true if the chapter is downloaded.
     *
     * @param chapterName the name of the chapter to query.
     * @param chapterScanlator scanlator of the chapter to query
     * @param mangaTitle the title of the manga to query.
     * @param sourceId the id of the source of the chapter.
     * @param skipCache whether to skip the directory cache and check in the filesystem.
     */
    fun isChapterDownloaded(
        chapterName: String,
        chapterScanlator: String?,
        chapterUrl: String,
        mangaTitle: String,
        sourceId: Long,
        mangaId: Long,
        skipCache: Boolean = false,
    ): Boolean {
        return cache.isChapterDownloaded(chapterName, chapterScanlator, chapterUrl, mangaTitle, sourceId, mangaId, skipCache)
    }

    /** KMK: see [DownloadCache.awaitListed]. */
    suspend fun awaitDownloadsListed() = cache.awaitListed()

    /**
     * Returns the amount of downloaded chapters.
     */
    fun getDownloadCount(): Int {
        return cache.getTotalDownloadCount()
    }

    /**
     * Returns the amount of downloaded chapters for a manga.
     *
     * @param manga the manga to check.
     */
    fun getDownloadCount(manga: Manga): Int {
        return cache.getDownloadCount(manga)
    }

    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cleanupRunning = AtomicBoolean()

    /** Keeps cleanup alive after its screen closes and serializes cleanup entry points. */
    internal fun <T> startCleanup(cleanup: suspend () -> T, onComplete: (Result<T>) -> Unit): Boolean {
        if (!cleanupRunning.compareAndSet(false, true)) return false
        cleanupScope.launch {
            val result = try {
                awaitQueueRestore()
                check(downloader.isQueueReadyForCleanup()) { "The saved queue could not be restored" }
                Result.success(cleanup())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The exception can name download folders. Log its type only.
                logcat(LogPriority.ERROR) { "Download cleanup failed: ${e::class.simpleName}" }
                Result.failure(e)
            } finally {
                cleanupRunning.set(false)
            }
            withContext(Dispatchers.Main) { onComplete(result) }
        }
        return true
    }

    suspend fun awaitQueueRestore() = downloader.queueRestoreJob.join()

    internal suspend fun prepareDownloadSpaceDeletion(manga: Manga): DownloadSpaceDeletion {
        val counts = CleanupCounts(countOnly = true, isolateDirectories = true)
        scanDownloadsForSpace(manga, counts, deleting = false)
        return DownloadSpaceDeletion(manga, counts.bytes, counts.found.toSet(), counts.skippedDocumentFolders)
    }

    internal suspend fun deleteDownloadSpaceDownloads(plan: DownloadSpaceDeletion): CleanupCounts {
        val counts = CleanupCounts(only = plan.files, isolateDirectories = true)
        if (plan.files.isEmpty()) return counts
        try {
            scanDownloadsForSpace(plan.manga, counts, deleting = true)
        } finally {
            // A provider error can occur after removing a file. Recheck disk instead of evicting by chapter name.
            cache.invalidateCache()
        }
        counts.titles = if (counts.downloads > 0) 1 else 0
        counts.incomplete = counts.incomplete || counts.downloads != plan.files.size
        return counts
    }

    private suspend fun scanDownloadsForSpace(manga: Manga, counts: CleanupCounts, deleting: Boolean) {
        checkNotNull(provider.awaitSourceFolderRegistration())
        val source = sourceManager.get(manga.source)?.takeUnless { it.isLocal() } ?: return
        val getManga = Injekt.get<GetManga>()
        val current = getManga.await(manga.id) ?: return
        if (current.source != manga.source || current.url != manga.url || current.ogTitle != manga.ogTitle) return
        val chapters = checkNotNull(Injekt.get<GetChaptersByMangaId>().awaitOrNull(manga.id))
            .filter { it.mangaId == manga.id }
        scanDownloadSpace(
            provider,
            current,
            source,
            chapters,
            counts,
            stillEligible = { chapter ->
                val live = getChapter.await(chapter.id) ?: return@scanDownloadSpace false
                val liveManga = getManga.await(manga.id) ?: return@scanDownloadSpace false
                live.mangaId == chapter.mangaId && live.url == chapter.url &&
                    live.name == chapter.name && live.scanlator == chapter.scanlator &&
                    liveManga.source == manga.source && liveManga.url == manga.url && liveManga.ogTitle == manga.ogTitle &&
                    liveManga.title == current.title &&
                    sourceManager.get(manga.source) === source &&
                    queueState.value.none { it.chapter.id == chapter.id }
            },
            withChapter = { chapter, delete ->
                if (deleting) downloader.cleanUnqueuedChapter(chapter, delete) else delete()
            },
        )
    }

    /** With [confirmed], deletes nothing the reader wasn't told about. */
    internal fun startOutsideLibraryCleanup(confirmed: OutsideLibraryDownloads? = null) =
        startChapterCleanup(readOnly = false, only = confirmed?.found)

    /** Finds what [startOutsideLibraryCleanup] would delete. False when a cleanup is already running. */
    internal fun countDownloadsOutsideLibrary(onComplete: (Result<OutsideLibraryDownloads>) -> Unit): Boolean =
        startCleanup(::findDownloadsOutsideLibrary, onComplete)

    internal suspend fun findDownloadsOutsideLibrary(): OutsideLibraryDownloads =
        clearKnownDownloads(readOnly = false, countOnly = true).let {
            OutsideLibraryDownloads(it.downloads, it.titles, it.incomplete, it.found)
        }

    internal fun startReadChapterCleanup() = startChapterCleanup(readOnly = true)

    private fun startChapterCleanup(readOnly: Boolean, only: Set<String>? = null) {
        val app = context.applicationContext
        val started = startCleanup({ if (readOnly) clearKnownDownloads(readOnly = true) else clearDownloadsOutsideLibrary(only) }) { result ->
            val message = result.fold(
                onSuccess = { counts ->
                    app.getString(
                        if (counts.incomplete) R.string.kmk_cleanup_partial else R.string.kmk_cleanup_result,
                        counts.downloads,
                        counts.titles,
                    )
                },
                onFailure = { app.getString(R.string.kmk_download_cleanup_failed) },
            )
            Toast.makeText(app, message, Toast.LENGTH_LONG).show()
        }
        Toast.makeText(
            app,
            if (started) R.string.kmk_download_cleanup_started else R.string.kmk_download_cleanup_in_progress,
            Toast.LENGTH_SHORT,
        ).show()
    }

    internal suspend fun clearDownloadsOutsideLibrary(only: Set<String>? = null): CleanupCounts =
        clearKnownDownloads(readOnly = false, only = only)

    private suspend fun clearKnownDownloads(
        readOnly: Boolean,
        refreshedManga: Manga? = null,
        countOnly: Boolean = false,
        only: Set<String>? = null,
    ): CleanupCounts {
        checkNotNull(provider.awaitSourceFolderRegistration())
        val ownership = checkNotNull(provider.chapterStatusLookup())
        val getManga = Injekt.get<GetManga>()
        val getChapters = Injekt.get<GetChaptersByMangaId>()
        val queued = queueState.value.mapTo(hashSetOf()) { it.manga.id }
        val counts = CleanupCounts(countOnly, only)
        for (manga in if (refreshedManga == null) Injekt.get<GetAllManga>().await() else listOf(refreshedManga)) {
            if ((!readOnly && manga.favorite) || manga.id in queued) continue
            val before = counts.downloads
            try {
                val source = sourceManager.get(manga.source)?.takeUnless { it.isLocal() } ?: continue
                val folders = provider.findMangaDirs(manga, source).distinctBy { it.uri }.toList()
                if (folders.isEmpty()) continue
                val rows = getChapters.awaitOrNull(manga.id)
                if (rows == null) {
                    counts.incomplete = true
                    continue
                }
                val chapters = rows.filter { it.mangaId == manga.id }
                if (chapters.isEmpty()) continue
                val candidates = when {
                    refreshedManga != null -> {
                        val history = Injekt.get<GetHistory>().await(manga.id)
                        listOfNotNull(latestCompletedDownloadCandidate(chapters, history))
                    }
                    readOnly -> chapters.filter { it.read }
                    else -> chapters
                }
                val eligible = getChaptersToDelete(candidates, manga).mapTo(hashSetOf()) { it.id }
                val names = unambiguousDownloadNames(chapters, eligible, provider)
                if (names.isEmpty()) continue
                val clean: suspend () -> Unit = {
                    for (folder in folders) {
                        // Check membership after the final potentially slow provider lookup or directory scan.
                        counts.deleteKnownDownloads(folder, names.keys, outsideLibrary = {
                            val current = getManga.await(manga.id) ?: return@deleteKnownDownloads false
                            (readOnly || !current.favorite) && current.source == manga.source && current.url == manga.url &&
                                current.ogTitle == manga.ogTitle
                        }) { name, file ->
                            val candidate = names.getValue(name)
                            if (!provider.matchesCleanupChapter(file, folder, source, candidate)) {
                                if (readOnly && refreshedManga == null) counts.incomplete = true
                                return@deleteKnownDownloads false
                            }
                            // Metadata reads may be slow. Refresh only this row and its protection policy afterwards.
                            val live = getChapter.await(candidate.id) ?: return@deleteKnownDownloads false
                            if (live.mangaId != manga.id || live.url != candidate.url ||
                                live.name != candidate.name || live.scanlator != candidate.scanlator ||
                                (readOnly && !live.read) ||
                                getChaptersToDelete(listOf(live), manga).isEmpty()
                            ) {
                                return@deleteKnownDownloads false
                            }

                            if (sourceManager.get(manga.source) !== source) return@deleteKnownDownloads false
                            if (!ownership.ownsCleanupFolder(folder, manga)) {
                                counts.incomplete = true
                                return@deleteKnownDownloads false
                            }
                            refreshedManga == null || downloadPreferences.removeAfterReadSlots.get() == 0
                        }
                    }
                }
                // Counting deletes nothing, so it doesn't need to hold back new downloads of the manga
                if (countOnly) clean() else downloader.cleanUnqueuedManga(manga.id, clean)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                counts.incomplete = true
            } finally {
                if (counts.downloads > before) counts.titles++
            }
        }
        if (!countOnly && (counts.downloads > 0 || counts.incomplete)) cache.invalidateCache()
        return counts
    }

    /** Catch up on the latest completed chapter when its title is refreshed. */
    internal suspend fun deleteLastReadDownloadAfterRefresh(manga: Manga, source: Source) {
        if (downloadPreferences.removeAfterReadSlots.get() != 0 || source.isLocal()) return
        try {
            if (sourceManager.get(manga.source) === source && provider.isDownloadsDirAccessible() && getDownloadCount(manga) > 0) {
                clearKnownDownloads(readOnly = true, refreshedManga = manga)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            logcat(LogPriority.WARN) { "Could not remove the last read download after refresh" }
        }
    }

    fun cancelQueuedDownloads(downloads: List<Download>) {
        // KMK: a cancelled preload is no longer one: a later download of the chapter by hand is kept. Together, under the
        // pending queue's lock, so a new preload of the chapter marked meanwhile keeps its mark.
        synchronized(pendingDeleter) {
            val queued = downloads.mapNotNull { getQueuedDownloadOrNull(it.chapter.id) }
            removeFromDownloadQueue(downloads.map { it.chapter })
            // Only downloads that were still waiting or running when they were taken off: one that finished, before or
            // meanwhile, stays a preload.
            val cancelled = queued.filter { it.status != Download.State.DOWNLOADED }
            exh.download.TemporaryPreloads.forget(downloadPreferences, cancelled.map { it.chapter.id })
        }
    }

    /**
     * Deletes the directories of a list of downloaded chapters.
     *
     * @param chapters the list of chapters to delete.
     * @param manga the manga of the chapters.
     * @param source the source of the chapters.
     * @return the [Job] of the launched delete -- fire-and-forget by default, but callers that need
     * to know the delete has actually finished (e.g. to safely record it as a completed action) can
     * `.join()` it. Existing callers that ignore the return value are unaffected.
     */
    fun deleteChapters(
        chapters: List<Chapter>,
        manga: Manga,
        source: Source,
        // KMK -->
        /** Ignore categories exclusion */
        ignoreCategoryExclusion: Boolean = false,
        // KMK <--
    ): Job {
        return launchIO {
            val filteredChapters = getChaptersToDelete(
                chapters,
                manga,
                // KMK -->
                ignoreCategoryExclusion,
                // KMK <--
            )
            if (filteredChapters.isEmpty()) {
                return@launchIO
            }

            removeFromDownloadQueue(filteredChapters)

            val (mangaDir, chapterDirs) = provider.findChapterDirs(filteredChapters, manga, source)
            val deletedChapters = deleteChapterDirectories(chapterDirs)
            cache.removeChapters(deletedChapters, manga)

            recordDeletedDownloads(manga, deletedChapters)

            // Delete manga directory if empty
            if (mangaDir?.listFiles()?.isEmpty() == true) {
                mangaDir.delete()
            }
        }
    }

    private fun recordDeletedDownloads(manga: Manga, deletedChapters: List<Chapter>) {
        // Only recorded after a delete has genuinely completed, and only with the exact chapter ids that were deleted --
        // see NonUndoableEventType.DOWNLOAD_DELETED and DownloadReceipt's own doc for why
        // deleteManga (below) never records this.
        if (deletedChapters.isNotEmpty() && sourcePreferences.evaluationMode().get()) {
            val id = exh.util.NonUndoableEvent.newId()
            exh.util.NonUndoableEventJournal.record(
                exh.util.NonUndoableEvent(
                    id = id,
                    timestamp = System.currentTimeMillis(),
                    eventType = exh.util.NonUndoableEventType.DOWNLOAD_DELETED,
                ),
            )
            exh.util.DownloadReceiptJournal.record(
                exh.util.DownloadReceipt(
                    id = id,
                    timestamp = System.currentTimeMillis(),
                    mangaId = manga.id,
                    sourceId = manga.source,
                    chapterIds = deletedChapters.map { it.id },
                ),
            )
        }
    }

    /**
     * Deletes the directory of a downloaded manga.
     *
     * @param manga the manga to delete.
     * @param source the source of the manga.
     * @param removeQueued whether to also remove queued downloads.
     * @return the [Job] of the launched delete -- fire-and-forget by default, but callers that need
     * to know the delete has actually finished can `.join()` it. Existing callers that ignore the
     * return value are unaffected.
     */
    fun deleteManga(manga: Manga, source: Source, removeQueued: Boolean = true): Job {
        return launchIO {
            val complete = try {
                check(manga.source == source.id)
                awaitQueueRestore()
                check(downloader.isQueueReadyForCleanup())
                if (!source.isLocal()) {
                    checkNotNull(provider.awaitSourceFolderRegistration())
                    check(provider.isDownloadsDirAccessible())
                }
                val removed = if (removeQueued) downloader.removeFromQueue(manga) else emptyList()
                downloader.cleanUnqueuedManga(manga.id) {
                    // Queue removal can precede the active job closing its publication stream.
                    removed.forEach { chapterId -> DownloadWorkDirs.withChapter(chapterId) {} }
                    val folders = provider.findMangaDirs(manga, source).distinctBy { it.uri }.toList()
                    val deleted = folders.mapNotNullTo(hashSetOf()) { folder ->
                        val uri = folder.uri
                        uri.takeIf { folder.tryDeleteDownload() }
                    }
                    cache.removeMangaFolders(source.id, deleted)
                    deleted.size == folders.size
                } == true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (!complete) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, R.string.kmk_download_cleanup_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun removeFromDownloadQueue(chapters: List<Chapter>) {
        val wasRunning = downloader.isRunning
        if (wasRunning) {
            downloader.pause()
        }

        downloader.removeFromQueue(chapters)

        if (wasRunning) {
            if (queueState.value.isEmpty()) {
                downloader.stop()
            } else if (queueState.value.isNotEmpty()) {
                downloader.requestStart()
            }
        }
    }

    // SY -->
    /**
     * return the list of all manga folders
     */
    fun getMangaFolders(source: Source): List<UniFile> {
        return provider.findSourceDir(source)?.listFiles()?.toList().orEmpty()
    }

    /**
     * Deletes the directories of chapters that were read or have no match
     *
     * @param allChapters the list of chapters to delete.
     * @param manga the manga of the chapters.
     * @param source the source of the chapters.
     */
    suspend fun cleanupChapters(
        allChapters: List<Chapter>,
        manga: Manga,
        source: Source,
        removeRead: Boolean,
        removeNonFavorite: Boolean,
    ): Int {
        return downloader.cleanUnqueuedManga(manga.id) {
            if (removeNonFavorite && !manga.favorite && Injekt.get<GetManga>().await(manga.id)?.favorite == false) {
                val mangaFolder = provider.findMangaDir(manga, source) ?: return@cleanUnqueuedManga 0
                val uri = mangaFolder.uri
                val folderCount = 1 + mangaFolder.listFiles().orEmpty().size
                check(mangaFolder.tryDeleteDownload()) { "The download folder could not be removed" }
                cache.removeMangaFolders(source.id, setOf(uri))
                return@cleanUnqueuedManga folderCount
            }

            val temporary = provider.findKnownTemporaryChapterDirs(allChapters, manga, source)
            val deletedTemporary = temporary.count { it.tryDeleteDownload() }
            check(temporary.size == deletedTemporary) { "Some temporary downloads could not be removed" }

            val read = if (removeRead) getChaptersToDelete(allChapters.filter { it.read }, manga) else emptyList()
            val readDirs = if (read.isEmpty()) emptyList() else provider.findChapterDirs(read, manga, source).second
            val deletedRead = deleteChapterDirectories(readDirs)
            cache.removeChapters(deletedRead, manga)
            check(readDirs.size == deletedRead.size) { "Some read downloads could not be removed" }

            val mangaFolder = provider.findMangaDir(manga, source)
            if (mangaFolder?.listFiles()?.isEmpty() == true) {
                val uri = mangaFolder.uri
                if (mangaFolder.tryDeleteDownload()) cache.removeMangaFolders(source.id, setOf(uri))
            }
            deletedTemporary + deletedRead.size
        } ?: 0
    }
    // SY <--

    /**
     * Adds a list of chapters to be deleted later.
     *
     * @param chapters the list of chapters to delete.
     * @param manga the manga of the chapters.
     * @param temporary KMK: chapters saved by preloading, removed after reading whatever the setting says.
     * @param slots KMK: the "remove after read" setting that chose them; the current one when not given.
     * @return KMK: the chapters queued, after exclusions and bookmark protection.
     */
    suspend fun enqueueChaptersToDelete(
        chapters: List<Chapter>,
        manga: Manga,
        temporary: Boolean = false,
        slots: Int? = null,
    ): List<Chapter> {
        val setting = slots ?: downloadPreferences.removeAfterReadSlots.get()
        val protected = getChaptersToDelete(chapters, manga)
        return synchronized(pendingDeleter) {
            // KMK: a preload is taken as one only if still marked, together with queuing it: a download by hand
            // meanwhile, which clears the mark and the queue, comes wholly before or after.
            val marked = if (temporary) chapters.filter { exh.download.TemporaryPreloads.isMarked(downloadPreferences, it.id) } else emptyList()
            val queued = if (!temporary) protected else protected.filter { chapter -> marked.any { it.id == chapter.id } }
            // KMK: with the setting it was queued under, checked again when the queue is worked through.
            pendingDeleter.addChapters(queued, manga, temporary, setting)
            // The mark stays until its folder goes: kept for now (such as bookmarked by then), it's still a preload.
            queued
        }
    }

    /**
     * Triggers the execution of the deletion of pending chapters.
     *
     * @param only KMK: when given, only the pending chapters with these ids; the rest stay queued.
     * @return KMK: the ids of [only] no longer queued afterwards: removed, protected, or never queued.
     */
    suspend fun deletePendingChapters(
        only: Set<Long>? = null,
        // KMK: asked before each chapter; once false, the rest stay queued.
        proceed: () -> Boolean = { true },
    ): Set<Long> = pendingDeletionLock.withLock {
        if (!provider.isDownloadsDirAccessible()) return@withLock emptySet()
        val claims = QueuedFolderClaims(::folderClaims)
        chapterWrites.watch(claims::changed).use {
            var stopped = false
            for ((manga, pending) in pendingDeleter.getPendingChapters()) {
                val chapters = if (only == null) pending else pending.filter { it.id in only }
                if (chapters.isEmpty()) continue
                val source = sourceManager.get(manga.source) ?: continue
                // KMK: one chapter at a time, each checked just before its folder goes; one left stays queued.
                if (source.isLocal()) {
                    pendingDeleter.removeChapters(chapters, manga)
                    continue
                }
                for (queued in chapters) {
                    val outcome = if (stopped || !proceed()) {
                        QueuedOutcome(QueuedDeletion.Stopped)
                    } else {
                        deleteQueuedChapter(queued, manga, source, claims, proceed)
                    }
                    if (outcome.result == QueuedDeletion.Stopped) stopped = true
                    // Only the entry as it was judged: queued again meanwhile (as a preload), it stays.
                    if (outcome.result == QueuedDeletion.Settled && outcome.judged != null) {
                        pendingDeleter.removeChapter(queued, manga, outcome.judged)
                    }
                }
            }
        }
        if (only == null) return@withLock emptySet()
        val stillQueued = pendingDeleter.getPendingChapters().values.flatten().mapTo(hashSetOf()) { it.id }
        only - stillQueued
    }

    // KMK -->
    private class QueuedOutcome(val result: QueuedDeletion, val judged: DownloadPendingDeleter.QueueReason? = null)

    private enum class QueuedDeletion {
        /** Removed, or no longer to be removed: leaves the queue. */
        Settled,

        /** Couldn't be done now (a folder that wasn't deleted, an unreadable title): stays queued for a later try. */
        Kept,

        /** Told to stop: this one and the rest stay queued. */
        Stopped,
    }

    /**
     * Removes one queued chapter's folder, checking just before it goes that it's still wanted: the setting, the live
     * chapter (read, not bookmarked, not excluded), the folder's own metadata and the folder names the title's
     * chapters answer to now.
     */
    private suspend fun deleteQueuedChapter(
        queued: Chapter,
        manga: Manga,
        source: Source,
        claims: QueuedFolderClaims,
        proceed: () -> Boolean,
    ): QueuedOutcome {
        val step = QueuedStep(queued, manga)
        val result = try {
            deleteQueuedChapterNow(step, source, claims, proceed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A provider or database error proves nothing: tried again later.
            rethrowIfFatal(e)
            logcat(LogPriority.WARN) { "Queued download removal failed: ${e::class.simpleName}" }
            QueuedDeletion.Kept
        }
        return QueuedOutcome(result, step.judged)
    }

    /** One queued chapter's removal, and how its queue entry looked when last judged. */
    private inner class QueuedStep(val queued: Chapter, val manga: Manga) {
        var judged: DownloadPendingDeleter.QueueReason? = null

        /**
         * Still queued (a new download cancels it) and wanted under the setting as it is now. A preload's removal only
         * while it's still a preload; one queued by an earlier version, which took the mark as it queued it, as before.
         */
        fun stillWanted(): Boolean {
            val reason = pendingDeleter.getQueueReason(queued, manga)
            judged = reason
            val setting = downloadPreferences.removeAfterReadSlots.get()
            return reason != null && when {
                !reason.temporary || reason.token == 0L || exh.download.TemporaryPreloads.isMarked(downloadPreferences, queued.id) ->
                    stillQueuedBy(reason, setting)
                // No longer a preload: only the usual removal it was also queued for, if any.
                else -> reason.slots != null && stillQueuedBy(DownloadPendingDeleter.QueueReason(false, reason.slots), setting)
            }
        }
    }

    private suspend fun deleteQueuedChapterNow(
        step: QueuedStep,
        source: Source,
        claims: QueuedFolderClaims,
        proceed: () -> Boolean,
    ): QueuedDeletion {
        val queued = step.queued
        val manga = step.manga
        if (!step.stillWanted()) return QueuedDeletion.Settled
        val looked = claims.revision()
        val lookedProtection = protectionSettings()
        val live = deletableChapter(queued, manga) ?: return QueuedDeletion.Settled
        // A new download meanwhile must not be taken off the download queue: checked and done under the pending queue's
        // lock, which a new download's cancellation of the removal waits for.
        synchronized(pendingDeleter) {
            if (!step.stillWanted()) return QueuedDeletion.Settled
            // The reader may have come back to it.
            if (!proceed()) return QueuedDeletion.Stopped
            // Bookmarked, another chapter written, or a protection setting changed since it was looked at: its download
            // is left, and it's tried again.
            if (claims.revision() != looked || protectionSettings() != lookedProtection) return QueuedDeletion.Kept
            val inFlight = getQueuedDownloadOrNull(live.id)
            removeFromDownloadQueue(listOf(live))
            // A preload cancelled before it finished is no longer one.
            if (inFlight != null && inFlight.status != Download.State.DOWNLOADED) {
                exh.download.TemporaryPreloads.forget(downloadPreferences, listOf(live.id))
            }
        }
        val dirs = provider.findChapterDirs(listOf(live), manga, source).second
        val folder = dirs.firstOrNull { (chapter) -> chapter.id == live.id }?.second
            // Gone, unless the storage itself went away meanwhile: then it's tried again. Gone, it's no longer a saved
            // preload, unless a download of it was queued again meanwhile.
            ?: return if (provider.isDownloadsDirAccessible()) {
                synchronized(pendingDeleter) {
                    if (getQueuedDownloadOrNull(live.id) == null &&
                        !isChapterDownloaded(live.name, live.scanlator, live.url, manga.ogTitle, manga.source, manga.id)
                    ) {
                        exh.download.TemporaryPreloads.forget(downloadPreferences, listOf(live.id))
                    }
                }
                QueuedDeletion.Settled
            } else {
                QueuedDeletion.Kept
            }
        // A folder whose name can't be read can't be checked against other chapters.
        val claimKey = claimKey(folder.name) ?: return QueuedDeletion.Kept
        // Only a folder surely this chapter's: an older one under the same display name may be another chapter's, such
        // as one left by a deleted chapter. Kept, and no longer queued.
        if (!provider.provesQueuedChapter(folder, source, live)) return QueuedDeletion.Settled
        // The last checks, after every slow lookup and right before the folder goes. A chapter write or a change to
        // the protection settings while they run, such as a refresh or a bookmark, runs them again.
        repeat(QUEUED_REMOVAL_FINAL_CHECKS) {
            val revision = claims.revision()
            val protection = protectionSettings()
            // Another chapter answering to this folder, such as one a refresh just added under an older name
            // without the URL hash, may hold its pages here.
            val titleClaims = claims.current(manga) ?: return QueuedDeletion.Kept
            val claimants = titleClaims[claimKey].orEmpty()
            if (claimants.any { it != live.id }) return QueuedDeletion.Settled
            // A bookmark, exclusion or rename meanwhile keeps it.
            deletableChapter(queued, manga)?.takeIf { it.name == live.name && it.scanlator == live.scanlator }
                ?: return QueuedDeletion.Settled
            if (claims.revision() != revision || protectionSettings() != protection) return@repeat
            // Under the pending queue's lock: a new download of it, which cancels the removal, waits until the folder is
            // gone instead of finding it still there and skipping the download.
            val deleted = synchronized(pendingDeleter) {
                // The setting changed, or a new download of it cancelled the removal.
                if (!step.stillWanted()) return QueuedDeletion.Settled
                // The reader may have come back to it.
                if (!proceed()) return QueuedDeletion.Stopped
                // Bookmarked, or another chapter or setting changed, since it was looked at: look again.
                if (claims.revision() != revision || protectionSettings() != protection) return@repeat
                // Its ComicInfo last: part-deleted, it's still proved this chapter's on the next try.
                folder.tryDeleteDownloadProofLast().also { gone ->
                    // No longer a saved preload. Under the lock: a preload of it queued again marks it after this.
                    if (gone) exh.download.TemporaryPreloads.forget(downloadPreferences, listOf(live.id))
                }
            }
            // Possibly part-deleted when it fails: opened again, it's read from the source. The title folder itself
            // is left: an empty listing can also be a failed one, and its removal would be recursive.
            cache.removeChapters(listOf(live), manga)
            if (!deleted) return QueuedDeletion.Kept
            try {
                recordDeletedDownloads(manga, listOf(live))
            } catch (e: Exception) {
                // Removed: what follows doesn't make it a failure to try again.
                rethrowIfFatal(e)
            }
            return QueuedDeletion.Settled
        }
        // Chapters kept changing: tried again later.
        return QueuedDeletion.Kept
    }

    private fun protectionSettings() = Triple(
        downloadPreferences.removeExcludeCategories.get(),
        downloadPreferences.removeBookmarkedChapters.get(),
        downloadPreferences.removeAfterReadSlots.get(),
    )

    /** The live chapter, if it's still this title's, read, and neither bookmarked nor excluded from removal. */
    private suspend fun deletableChapter(queued: Chapter, manga: Manga): Chapter? {
        val live = getChapter.await(queued.id)
            ?.takeIf { current -> current.mangaId == manga.id && current.url == queued.url && current.read }
            ?: return null
        return getChaptersToDelete(listOf(live), manga).firstOrNull()
    }
    // KMK <--

    // KMK -->
    /**
     * The folder names each chapter of the title answers to. A folder another chapter also answers to, such as
     * an older name without the URL hash, may hold that chapter's pages, so it isn't removed after reading.
     */
    private suspend fun folderClaims(manga: Manga): Map<String, Set<Long>>? {
        val all = Injekt.get<GetChaptersByMangaId>().awaitOrNull(manga.id) ?: return null
        val claims = HashMap<String, MutableSet<Long>>()
        for (chapter in all) {
            if (chapter.mangaId != manga.id) continue
            provider.getValidChapterDirNames(chapter.name, chapter.scanlator, chapter.url)
                .forEach { name -> claims.getOrPut(name.lowercase(Locale.ROOT)) { hashSetOf() }.add(chapter.id) }
        }
        return claims
    }
    // KMK <--

    internal suspend fun retainMangaDownloadFolder(manga: Manga, newTitle: String): Boolean =
        provider.retainMangaFolder(manga, sourceManager.getOrStub(manga.source), newTitle)

    fun cleanUnclaimedMangaFolder(source: Source, folder: UniFile): Int =
        provider.cleanUnclaimedMangaFolder(source, folder)

    /**
     * Renames an already downloaded chapter
     *
     * @param source the source of the manga.
     * @param manga the manga of the chapter.
     * @param oldChapter the existing chapter with the old name.
     * @param newChapter the target chapter with the new name.
     */
    suspend fun renameChapter(source: Source, manga: Manga, oldChapter: Chapter, newChapter: Chapter) {
        val oldDownload = provider.findOwnedChapterDir(oldChapter.name, oldChapter.scanlator, oldChapter.url, manga, source, allowSharedLegacy = false)
            ?: return
        val mangaDir = oldDownload.parentFile ?: return

        var newName = provider.getChapterDirName(newChapter.name, newChapter.scanlator, newChapter.url)
        if (oldDownload.isFile && oldDownload.extension == "cbz") {
            newName += ".cbz"
        }

        if (oldDownload.name == newName) return

        if (oldDownload.renameTo(newName)) {
            cache.removeChapter(oldChapter, manga)
            cache.addChapter(newName, mangaDir, manga)
        } else {
            logcat(LogPriority.ERROR) { "Downloaded chapter rename failed" }
        }
    }

    private suspend fun getChaptersToDelete(
        chapters: List<Chapter>,
        manga: Manga,
        // KMK -->
        /** Ignore categories exclusion */
        ignoreCategoryExclusion: Boolean = false,
        // KMK <--
    ): List<Chapter> {
        // KMK -->
        val filteredCategoryManga = if (ignoreCategoryExclusion) {
            chapters
        } else {
            // KMK <--
            val categoriesForManga = getCategories.await(manga.id)
                .map { it.id }
                .ifEmpty { listOf(0L) }
            // KMK -->
            val allCategories = getCategories.await()
            // KMK <--
            // Retrieve the categories that are set to exclude from being deleted on read
            // KMK: read after the categories, so it's the current one.
            val categoriesToExclude = downloadPreferences.removeExcludeCategories.get().map(String::toLong).toSet()
            // KMK: a sub-category without its own choice follows its main category
            if (CategoryChoices(allCategories, emptySet(), categoriesToExclude).isExcluded(categoriesForManga)) {
                chapters.filterNot { it.read }
            } else {
                chapters
            }
        }

        return if (!downloadPreferences.removeBookmarkedChapters.get() &&
            // KMK -->
            // if manually deleting single chapter then will allow deleting bookmark chapter
            (chapters.size > 1 || !ignoreCategoryExclusion)
            // KMK <--
        ) {
            filteredCategoryManga.filterNot { it.bookmark }
        } else {
            filteredCategoryManga
        }
    }

    fun statusFlow(): Flow<Download> = queueState
        .flatMapLatest { downloads ->
            downloads
                .map { download ->
                    download.statusFlow.drop(1).map { download }
                }
                .merge()
        }
        .onStart {
            emitAll(
                queueState.value.filter { download -> download.status == Download.State.DOWNLOADING }.asFlow(),
            )
        }

    fun progressFlow(): Flow<Download> = queueState
        .flatMapLatest { downloads ->
            downloads
                .map { download ->
                    download.progressFlow.drop(1).map { download }
                }
                .merge()
        }
        .onStart {
            emitAll(
                queueState.value.filter { download -> download.status == Download.State.DOWNLOADING }
                    .asFlow(),
            )
        }
}

// KMK -->
/**
 * Whether a queued chapter is still to be removed under the current "remove after read" [setting]: a preload always
 * is; otherwise not once the setting is off, nor when it now keeps more chapters than when it was queued (reading on
 * queues it again when it's that far behind). An entry from before this was recorded counts as "Last read chapter",
 * the setting that keeps the fewest.
 */
private const val QUEUED_REMOVAL_FINAL_CHECKS = 3

/** Storage may match folder names regardless of case, so claims do too. */
private fun claimKey(name: String?): String? = name?.lowercase(Locale.ROOT)

internal fun stillQueuedBy(reason: DownloadPendingDeleter.QueueReason, setting: Int): Boolean = when {
    reason.temporary -> true
    setting < 0 -> false
    else -> setting <= (reason.slots ?: 0)
}
// KMK <--
