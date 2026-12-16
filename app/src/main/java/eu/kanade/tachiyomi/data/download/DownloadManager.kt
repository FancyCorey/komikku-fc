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
    internal suspend fun downloaderStart(isStopped: () -> Boolean, isNetworkUsable: () -> Boolean) =
        downloader.startFromWorker(isStopped, isNetworkUsable)
    fun downloaderStop(reason: String? = null) = downloader.stop(reason)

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
    fun downloadChapters(manga: Manga, chapters: List<Chapter>, autoStart: Boolean = true) {
        enqueueChapters(manga, chapters, autoStart)
    }

    internal fun enqueueChapters(
        manga: Manga,
        chapters: List<Chapter>,
        autoStart: Boolean = true,
        onSettled: ((List<Long>) -> Unit)? = null,
    ): DownloadEnqueueResult = downloader.queueChapters(manga, chapters, autoStart, onSettled)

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

    internal fun startOutsideLibraryCleanup() = startChapterCleanup(readOnly = false)

    internal fun startReadChapterCleanup() = startChapterCleanup(readOnly = true)

    private fun startChapterCleanup(readOnly: Boolean) {
        val app = context.applicationContext
        val started = startCleanup({ if (readOnly) clearKnownDownloads(readOnly = true) else clearDownloadsOutsideLibrary() }) { result ->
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

    internal suspend fun clearDownloadsOutsideLibrary(): CleanupCounts = clearKnownDownloads(readOnly = false)

    private suspend fun clearKnownDownloads(readOnly: Boolean, refreshedManga: Manga? = null): CleanupCounts {
        checkNotNull(provider.awaitSourceFolderRegistration())
        val ownership = checkNotNull(provider.chapterStatusLookup())
        val getManga = Injekt.get<GetManga>()
        val getChapters = Injekt.get<GetChaptersByMangaId>()
        val queued = queueState.value.mapTo(hashSetOf()) { it.manga.id }
        val counts = CleanupCounts()
        for (manga in if (refreshedManga == null) Injekt.get<GetAllManga>().await() else listOf(refreshedManga)) {
            if ((!readOnly && manga.favorite) || manga.id in queued) continue
            val before = counts.downloads
            try {
                val source = sourceManager.get(manga.source)?.takeUnless { it.isLocal() } ?: continue
                val folders = provider.findMangaDirs(manga, source).distinctBy { it.uri }.toList()
                if (folders.isEmpty()) continue
                val chapters = getChapters.await(manga.id).filter { it.mangaId == manga.id }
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
                downloader.cleanUnqueuedManga(manga.id) {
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
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                counts.incomplete = true
            } finally {
                if (counts.downloads > before) counts.titles++
            }
        }
        if (counts.downloads > 0 || counts.incomplete) cache.invalidateCache()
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
        removeFromDownloadQueue(downloads.map { it.chapter })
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

            // Only recorded after the delete
            // above has genuinely completed, and only with the exact chapter ids that were deleted --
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

            // Delete manga directory if empty
            if (mangaDir?.listFiles()?.isEmpty() == true) {
                mangaDir.delete()
            }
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
            if (removeQueued) {
                downloader.removeFromQueue(manga)
            }
            provider.findMangaDirs(manga, source).toList().forEach { it.delete() }
            cache.removeManga(manga)

            // KMK -->
            if (source.isLocal()) return@launchIO
            // KMK <--

            // Delete source directory if empty
            val sourceDir = provider.findSourceDir(source)
            if (sourceDir?.listFiles()?.isEmpty() == true) {
                sourceDir.delete()
                cache.removeSource(source)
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
        val deleteTitle = removeNonFavorite && !manga.favorite &&
            Injekt.get<GetManga>().await(manga.id)?.favorite == false
        return downloader.cleanUnqueuedManga(manga.id) {
            if (deleteTitle) {
                val mangaFolder = provider.findMangaDir(manga, source) ?: return@cleanUnqueuedManga 0
                val folderCount = 1 + mangaFolder.listFiles().orEmpty().size
                check(mangaFolder.delete()) { "The download folder could not be removed" }
                cache.removeManga(manga)
                return@cleanUnqueuedManga folderCount
            }

            val unmatched = provider.findUnmatchedChapterDirs(allChapters, manga, source)
            val deletedUnmatched = unmatched.filter { it.delete() }
            cache.removeFolders(deletedUnmatched.mapNotNull { it.name }, manga)
            check(unmatched.size == deletedUnmatched.size) { "Some outdated downloads could not be removed" }

            val read = if (removeRead) allChapters.filter { it.read } else emptyList()
            val readDirs = if (read.isEmpty()) emptyList() else provider.findChapterDirs(read, manga, source).second
            val deletedRead = deleteChapterDirectories(readDirs)
            cache.removeChapters(deletedRead, manga)
            check(readDirs.size == deletedRead.size) { "Some read downloads could not be removed" }

            val mangaFolder = provider.findMangaDir(manga, source)
            if (mangaFolder?.listFiles()?.isEmpty() == true && mangaFolder.delete()) {
                cache.removeManga(manga)
            }
            deletedUnmatched.size + deletedRead.size
        } ?: 0
    }
    // SY <--

    /**
     * Adds a list of chapters to be deleted later.
     *
     * @param chapters the list of chapters to delete.
     * @param manga the manga of the chapters.
     */
    suspend fun enqueueChaptersToDelete(chapters: List<Chapter>, manga: Manga) {
        pendingDeleter.addChapters(getChaptersToDelete(chapters, manga), manga)
    }

    /**
     * Triggers the execution of the deletion of pending chapters.
     */
    suspend fun deletePendingChapters() = pendingDeletionLock.withLock {
        if (!provider.isDownloadsDirAccessible()) return@withLock
        for ((manga, chapters) in pendingDeleter.getPendingChapters()) {
            val source = sourceManager.get(manga.source) ?: continue
            if (!source.isLocal()) {
                // Use the live chapter to recheck ownership, read status and bookmark protection.
                val readChapters = chapters.mapNotNull { queued ->
                    getChapter.await(queued.id)?.takeIf { current ->
                        current.mangaId == manga.id && current.url == queued.url && current.read
                    }
                }
                if (readChapters.isNotEmpty()) {
                    val deletion = deleteChapters(readChapters, manga, source)
                    deletion.join()
                    if (deletion.isCancelled) continue
                }
            }
            pendingDeleter.removeChapters(chapters, manga)
        }
    }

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
            // Retrieve the categories that are set to exclude from being deleted on read
            val categoriesToExclude = downloadPreferences.removeExcludeCategories.get().map(String::toLong).toSet()

            val categoriesForManga = getCategories.await(manga.id)
                .map { it.id }
                .ifEmpty { listOf(0) }
            if (categoriesForManga.intersect(categoriesToExclude).isNotEmpty()) {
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
