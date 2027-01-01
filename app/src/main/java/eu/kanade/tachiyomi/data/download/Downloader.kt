package eu.kanade.tachiyomi.data.download

import android.content.Context
import com.hippo.unifile.UniFile
import eu.kanade.domain.chapter.model.toSChapter
import eu.kanade.domain.manga.model.getComicInfo
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.library.LibraryUpdateNotifier
import eu.kanade.tachiyomi.data.notification.NotificationHandler
import eu.kanade.tachiyomi.source.SourceRuntime
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import eu.kanade.tachiyomi.source.UnmeteredSource
import eu.kanade.tachiyomi.source.getOrThrowSourceRuntimeException
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.rethrowIfFatal
import eu.kanade.tachiyomi.util.storage.DiskUtil
import eu.kanade.tachiyomi.util.storage.saveTo
import exh.source.MERGED_SOURCE_ID
import exh.source.isEhBasedSource
import exh.util.DataSaver
import exh.util.DataSaver.Companion.getImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapMerge
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import logcat.LogPriority
import mihon.core.archive.CbzCrypto
import mihon.core.archive.ZipWriter
import nl.adaptivity.xmlutil.serialization.XML
import okhttp3.Response
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.storage.extension
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import tachiyomi.core.metadata.comicinfo.COMIC_INFO_FILE
import tachiyomi.core.metadata.comicinfo.ComicInfo
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.util.Locale

/**
 * This class is the one in charge of downloading chapters.
 *
 * Its queue contains the list of chapters to download.
 */
@OptIn(DelicateCoroutinesApi::class)
class Downloader(
    private val context: Context,
    private val provider: DownloadProvider,
    private val cache: DownloadCache,
    private val sourceManager: SourceManager = Injekt.get(),
    private val chapterCache: ChapterCache = Injekt.get(),
    private val downloadPreferences: DownloadPreferences = Injekt.get(),
    private val xml: XML = Injekt.get(),
    private val getCategories: GetCategories = Injekt.get(),
    private val getTracks: GetTracks = Injekt.get(),
    // SY -->
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    // SY <--
    private val store: DownloadStore = DownloadStore(context, sourceManager),
    private val requestDownloadJob: (Context) -> Unit = DownloadJob::start,
) {

    /**
     * Queue where active downloads are kept.
     */
    private val _queueState = MutableStateFlow<List<Download>>(emptyList())
    val queueState = _queueState.asStateFlow()
    private val _leadingActiveDownload = MutableStateFlow<Download?>(null)
    val leadingActiveDownload = _leadingActiveDownload.asStateFlow()
    private val queueLock = Any()
    private var restoringQueue = true
    private var queueRestoredSuccessfully = false
    private val cleaningManga = mutableSetOf<Long>()
    private val cleaningChapters = mutableMapOf<Long, Long>()
    private val enqueueingManga = mutableMapOf<Long, Int>()
    private var startAfterRestore = false
    private var retryAllErrorsOnStart = true
    private val queueRetryGeneration = MutableStateFlow(0L)
    private var startGeneration = 0L
    // Cold startup may have a worker already dispatched by WorkManager.
    private var workerStartsAllowed = true
    private var pendingPromotion: Job? = null

    /**
     * Notifier for the downloader state and progress.
     */
    private val notifier by lazy { DownloadNotifier(context) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloaderJob: Job? = null

    /**
     * Whether the downloader is running.
     */
    val isRunning: Boolean
        get() = downloaderJob?.isActive ?: false

    /**
     * Whether the downloader is paused
     */
    @Volatile
    var isPaused: Boolean = false

    internal val queueRestoreJob = scope.launch {
        var restoredSuccessfully = false
        try {
            sourceManager.awaitInitialization()
            val saved = synchronized(queueLock) { store.snapshot() }
            val restored = store.restore(saved)
            synchronized(queueLock) {
                // User mutations update the saved order even while some rows are unresolved.
                val candidates = (restored + _queueState.value).associateBy { it.chapter.id }
                val queue = store.snapshot().mapNotNull { entry ->
                    candidates[entry.chapterId]?.takeIf { it.manga.id == entry.mangaId }
                }
                queue.forEach { it.status = Download.State.QUEUE }
                store.replaceAll(queue)
                _queueState.value = queue
                restoredSuccessfully = true
                queueRestoredSuccessfully = true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            logcat(LogPriority.ERROR) { "Unable to restore the download queue" }
        } finally {
            synchronized(queueLock) { finishQueueRestore() }
        }
        if (restoredSuccessfully) discardRemovedWork(DownloadWorkDirs.chapterIds(context))
    }

    private fun finishQueueRestore() {
        if (!restoringQueue) return
        restoringQueue = false
        val shouldStart = startAfterRestore && _queueState.value.isNotEmpty()
        startAfterRestore = false
        if (shouldStart) dispatchStart()
    }

    internal fun requestStart() = synchronized(queueLock) {
        retryAllErrorsOnStart = true
        requestStartLocked()
    }

    internal fun retrySource(sourceId: Long) = synchronized(queueLock) {
        val retry = queueState.value.filter { it.source.id == sourceId && it.status == Download.State.ERROR }
        if (retry.isEmpty()) return@synchronized
        retry.forEach { it.status = Download.State.QUEUE }
        if (isRunning) {
            queueRetryGeneration.value++
        } else if (!isPaused) {
            retryAllErrorsOnStart = false
            requestStartLocked()
        }
    }

    private fun requestStartLocked() {
        if (!isRunning) {
            if (restoringQueue) startAfterRestore = true else dispatchStart()
        }
    }

    private fun dispatchStart() {
        workerStartsAllowed = true
        requestDownloadJob(context)
    }

    /** Only UI or enqueue requests schedule work. A stale worker cannot reopen admission. */
    internal suspend fun startFromWorker(
        isStopped: () -> Boolean,
        onStarted: (Job) -> Unit = {},
        isNetworkUsable: () -> Boolean,
    ): Boolean {
        val generation = synchronized(queueLock) {
            if (!workerStartsAllowed || isStopped()) return false
            startGeneration
        }
        queueRestoreJob.join()
        val workerContext = currentCoroutineContext()
        return synchronized(queueLock) {
            workerContext.ensureActive()
            if (!workerStartsAllowed || generation != startGeneration || isStopped()) return false
            if (!isNetworkUsable()) return@synchronized false
            val retryErrors = retryAllErrorsOnStart
            retryAllErrorsOnStart = true
            // KMK: capture this exact session before a pause or replacement can acquire the lock.
            if (!start(retryErrors)) return@synchronized false
            onStarted(checkNotNull(downloaderJob))
            true
        }
    }

    private fun start(retryErrors: Boolean = true): Boolean {
        if (isRunning || queueState.value.isEmpty()) {
            return false
        }

        // KMK -->
        notifier.dismissPaused()
        // KMK <--
        // KMK v0.9.0: without a usable download folder every chapter would fail one by one with "unexpected error"
        if (!provider.isDownloadsDirAccessible()) {
            cancelDownloaderJob()
            notifier.onWarning(
                context.stringResource(KMR.strings.download_folder_unavailable),
                contentIntent = NotificationHandler.openStorageLocationPendingActivity(context),
            )
            DownloadJob.stop(context)
            return false
        }

        val pending = queueState.value.filter {
            it.status != Download.State.DOWNLOADED && (retryErrors || it.status != Download.State.ERROR)
        }
        if (pending.isEmpty()) return false
        pending.forEach { if (it.status != Download.State.QUEUE) it.status = Download.State.QUEUE }

        isPaused = false

        launchDownloaderJob()

        return true
    }

    /**
     * Stops the downloader.
     */
    fun stop(reason: String? = null) = stopSession(reason, null)

    internal fun stopSession(reason: String?, session: Job?) {
        synchronized(queueLock) {
            if (session != null && session !== downloaderJob) return
            cancelPendingStart()
            cancelDownloaderJob()
        }
        queueState.value
            .filter { it.status == Download.State.DOWNLOADING }
            .forEach { it.status = Download.State.ERROR }

        if (reason != null) {
            notifier.onWarning(reason)
            return
        }

        if (isPaused && queueState.value.isNotEmpty()) {
            notifier.onPaused()
        } else {
            notifier.onComplete()
        }

        isPaused = false

        DownloadJob.stop(context)
    }

    /**
     * Pauses the downloader
     */
    fun pause() = synchronized(queueLock) {
        cancelPendingStart()
        pauseActiveDownloads()
    }

    private fun cancelPendingStart() {
        startAfterRestore = false
        startGeneration++
        workerStartsAllowed = false
        pendingPromotion?.cancel()
    }

    // A worker being replaced must never pause its successor.
    internal fun pauseSession(session: Job) = synchronized(queueLock) {
        if (session === downloaderJob) pauseActiveDownloads()
    }

    private fun pauseActiveDownloads() {
        cancelDownloaderJob()
        queueState.value
            .filter { it.status == Download.State.DOWNLOADING }
            .forEach { it.status = Download.State.QUEUE }
        isPaused = true
    }

    /**
     * Removes everything from the queue.
     */
    fun clearQueue() {
        val removed = internalClearQueue()
        discardRemovedWork(removed.map { it.chapter.id })
        notifier.dismissProgress()
    }

    /**
     * Prepares the subscriptions to start downloading.
     */
    private fun launchDownloaderJob() {
        if (isRunning) return

        downloaderJob = scope.launch {
            val activeDownloadsFlow = combine(
                queueState,
                downloadPreferences.parallelSourceLimit.changes(),
                queueRetryGeneration,
            ) { queue, limit, _ -> queue to limit }.transformLatest { (queue, parallelCount) ->
                while (true) {
                    val activeDownloads = queue.asSequence()
                        // Ignore completed downloads, leave them in the queue
                        .filter { it.status.value <= Download.State.DOWNLOADING.value }
                        .groupBy { it.source }
                        .toList()
                        .map { (_, downloads) ->
                            downloads.firstOrNull { it.status == Download.State.DOWNLOADING } ?: downloads.first()
                        }
                        .sortedByDescending { it.status == Download.State.DOWNLOADING }
                        .take(parallelCount)
                    emit(activeDownloads)

                    if (activeDownloads.isEmpty()) break
                    // Suspend until a download enters the ERROR state
                    val activeDownloadsErroredFlow =
                        combine(activeDownloads.map(Download::statusFlow)) { states ->
                            states.contains(Download.State.ERROR)
                        }.filter { it }
                    activeDownloadsErroredFlow.first()
                }
            }
                .distinctUntilChanged()

            // Use supervisorScope to cancel child jobs when the downloader job is cancelled
            supervisorScope {
                val downloadJobs = mutableMapOf<Download, Job>()

                activeDownloadsFlow.collectLatest { activeDownloads ->
                    _leadingActiveDownload.value = activeDownloads.firstOrNull()
                    val downloadJobsToStop = downloadJobs.filter { it.key !in activeDownloads }
                    downloadJobsToStop.forEach { (download, job) ->
                        job.cancel()
                        downloadJobs.remove(download)
                    }

                    val downloadsToStart = activeDownloads.filter { it !in downloadJobs }
                    downloadsToStart.forEach { download ->
                        downloadJobs[download] = launchDownloadJob(download)
                    }
                }
            }
        }
    }

    private fun CoroutineScope.launchDownloadJob(download: Download) = launchIO {
        try {
            val registration = provider.awaitSourceFolderRegistration()
            DownloadWorkDirs.withChapter(download.chapter.id) {
                if (download in queueState.value) {
                    if (registration == null) {
                        failDownloadFolder(download)
                    } else {
                        downloadChapter(download, registration)
                    }
                }
            }

            // Remove successful download from queue
            if (download.status == Download.State.DOWNLOADED) {
                removeFromQueue(download)
            }
            if (areAllDownloadsFinished()) {
                stop()
            }
        } catch (e: Throwable) {
            // KMK: only the job's own cancellation stops here; an extension's CancellationException is a failure
            currentCoroutineContext().ensureActive()
            if (e !is CancellationException) rethrowIfFatal(e)
            logcat(LogPriority.ERROR) { "Download job failed" }
            notifier.onError(context.stringResource(MR.strings.download_notifier_unknown_error))
            stop()
        }
    }

    /**
     * Destroys the downloader subscriptions.
     */
    private fun cancelDownloaderJob() {
        downloaderJob?.cancel()
        downloaderJob = null
        _leadingActiveDownload.value = null
    }

    /**
     * Creates a download object for every chapter and adds them to the downloads queue.
     *
     * @param manga the manga of the chapters to download.
     * @param chapters the list of chapters to download.
     * @param autoStart whether to start the downloader after enqueing the chapters.
     */
    internal fun queueChapters(
        manga: Manga,
        chapters: List<Chapter>,
        autoStart: Boolean,
        onSettled: ((List<Long>) -> Unit)? = null,
    ): DownloadEnqueueResult {
        if (chapters.isEmpty()) return DownloadEnqueueResult()
        val available = synchronized(queueLock) {
            if (manga.id in cleaningManga) {
                return DownloadEnqueueResult(requested = chapters.size, cleaningUp = chapters.size)
            }
            val available = chapters.filterNot { it.id in cleaningChapters }
            if (available.isEmpty()) return DownloadEnqueueResult(requested = chapters.size, cleaningUp = chapters.size)
            enqueueingManga[manga.id] = enqueueingManga.getOrDefault(manga.id, 0) + 1
            available
        }
        return try {
            val blocked = chapters.size - available.size
            enqueueChapters(manga, available, autoStart, onSettled) +
                DownloadEnqueueResult(requested = blocked, cleaningUp = blocked)
        } finally {
            synchronized(queueLock) {
                val others = enqueueingManga.getValue(manga.id) - 1
                if (others == 0) enqueueingManga.remove(manga.id) else enqueueingManga[manga.id] = others
            }
        }
    }

    private fun enqueueChapters(
        manga: Manga,
        chapters: List<Chapter>,
        autoStart: Boolean,
        onSettled: ((List<Long>) -> Unit)?,
    ): DownloadEnqueueResult {
        val source = sourceManager.get(manga.source) as? HttpSource
        if (source == null || source.id == MERGED_SOURCE_ID) {
            return DownloadEnqueueResult(requested = chapters.size, unavailable = chapters.size)
        }

        val chaptersToQueue = chapters.asSequence()
            .distinctBy { it.id }
            // Filter out those already downloaded.
            .filter {
                !provider.hasAvailableChapter(it.name, it.scanlator, it.url, manga.ogTitle, source, manga.id, manga.url)
            }
            // Add chapters to queue from the start.
            .sortedByDescending { it.sourceOrder }
            // Create a download for each one.
            .map { Download(source, manga, it) }
            .toList()

        val (added, generationToStart) = addAllToQueue(chaptersToQueue, autoStart)
        // All IDs for this owner are now queued or already present. Report them before starting work.
        onSettled?.invoke(chapters.map { it.id })

        if (generationToStart != null) {
            val queuedDownloads = queueState.value.count { it.source !is UnmeteredSource }
            val maxDownloadsFromSource = queueState.value
                .groupBy { it.source }
                .filterKeys { it !is UnmeteredSource }
                .maxOfOrNull { it.value.size }
                ?: 0
            if (
                queuedDownloads > DOWNLOADS_QUEUED_WARNING_THRESHOLD ||
                maxDownloadsFromSource > CHAPTERS_PER_SOURCE_QUEUE_WARNING_THRESHOLD
            ) {
                notifier.onWarning(
                    context.stringResource(
                        MR.strings.download_queue_size_warning,
                        context.stringResource(MR.strings.app_name),
                    ),
                    WARNING_NOTIF_TIMEOUT_MS,
                    NotificationHandler.openUrl(context, LibraryUpdateNotifier.HELP_WARNING_URL),
                )
            }
            synchronized(queueLock) {
                if (generationToStart == startGeneration) dispatchStart()
            }
        }
        return DownloadEnqueueResult(requested = chapters.size, queued = added)
    }

    /**
     * Downloads a chapter.
     *
     * @param download the chapter to be downloaded.
     */
    private suspend fun downloadChapter(
        download: Download,
        registration: DownloadProvider.SourceFolderRegistration,
    ) {
        // KMK -->
        if (download.source.id == MERGED_SOURCE_ID) return
        // KMK <--

        // An older queue entry can survive a restart before its shared chapter has been verified in this process.
        if (provider.hasSharedDownloadFolders(download.source)) {
            val existing = provider.findOwnedChapterDir(
                download.chapter.name,
                download.chapter.scanlator,
                download.chapter.url,
                download.manga,
                download.source,
            )
            if (existing != null && existing.name?.let(existing::chapterIndexName) != null) {
                val folder = existing.parentFile
                if (folder == null || !completeExistingChapter(download, registration, folder)) failDownloadFolder(download)
                return
            }
        }

        val mangaDir = provider.getMangaDir(download.manga, download.source, registration).getOrElse { e ->
            val reason = e.message?.takeIf {
                provider.currentSourceFolderRegistration === registration && provider.isDownloadsDirAccessible()
            }
            failDownloadFolder(download, reason)
            return
        }

        // An unassigned legacy title is deliberately absent from the synchronous enqueue check.
        // Allocation has now settled ownership, so avoid downloading an existing owned chapter again.
        val existing = provider.getValidChapterDirNames(download.chapter.name, download.chapter.scanlator, download.chapter.url)
            .firstNotNullOfOrNull { name -> mangaDir.findFile(name)?.chapterIndexName(name) }
        if (existing != null) {
            if (completeExistingChapter(download, registration, mangaDir)) {
                cache.addChapter(existing, mangaDir, download.manga)
            } else {
                failDownloadFolder(download)
            }
            return
        }

        val availSpace = DiskUtil.getAvailableStorageSpace(mangaDir)
        if (availSpace != -1L && availSpace < MIN_DISK_SPACE) {
            download.status = Download.State.ERROR
            notifier.onError(
                context.stringResource(MR.strings.download_insufficient_space),
                download.chapter.name,
                download.manga.title,
                download.manga.id,
            )
            return
        }

        val chapterDirname = provider.getChapterDirName(
            download.chapter.name,
            download.chapter.scanlator,
            download.chapter.url,
        )
        // KMK v0.9.0: pages are written to the app's own storage while downloading and moved to the chosen folder once the
        // chapter is complete. Every page used to look through the chapter folder in the chosen location two or three times,
        // which on Android's folder access grows with each page (270 ms per page on the tablet, up to 4 s in long chapters).
        try {
            val tmpDir = DownloadWorkDirs.forChapter(context, download.chapter.id)
                ?: throw Exception(context.stringResource(MR.strings.storage_failed_to_create_download_directory))

            // If the page list already exists, start from the file
            val pageList = download.pages ?: run {
                // Otherwise, pull page list from network and add them to download object
                val pages = SourceRuntime.run(download.source, SourceRuntimeOperation.PageList) {
                    (this as HttpSource).getPageList(download.chapter.toSChapter())
                }.getOrThrowSourceRuntimeException()

                if (pages.isEmpty()) {
                    throw Exception(context.stringResource(MR.strings.page_list_empty_error))
                }
                // Don't trust index from source
                val reIndexedPages = pages.mapIndexed { index, page -> Page(index, page.url, page.imageUrl, page.uri) }
                download.pages = reIndexedPages
                reIndexedPages
            }

            val dataSaver = if (sourcePreferences.dataSaverDownloader.get()) {
                DataSaver(download.source, sourcePreferences)
            } else {
                DataSaver.NoOp
            }

            // Delete all temporary (unfinished) files
            tmpDir.listFiles()
                ?.filter { it.extension == "tmp" }
                ?.forEach { it.delete() }

            download.status = Download.State.DOWNLOADING

            // Start downloading images, consider we can have downloaded images already
            pageList.asFlow().flatMapMerge(concurrency = downloadPreferences.parallelPageLimit.get()) { page ->
                flow {
                    // Fetch image URL if necessary
                    if (page.imageUrl.isNullOrEmpty()) {
                        page.status = Page.State.LoadPage
                        try {
                            page.imageUrl = SourceRuntime.run(download.source, SourceRuntimeOperation.ImageUrl) {
                                (this as HttpSource).getImageUrl(page)
                            }.getOrThrowSourceRuntimeException()
                        } catch (e: Throwable) {
                            // KMK: an extension's own CancellationException fails the page, like any other error
                            currentCoroutineContext().ensureActive()
                            if (e !is CancellationException) rethrowIfFatal(e)
                            page.status = Page.State.Error(e)
                        }
                    }

                    withIOContext { getOrDownloadImage(page, download, tmpDir, dataSaver) }
                    emit(page)
                }
                    .flowOn(Dispatchers.IO)
            }
                .collect {
                    // Do when page is downloaded.
                    notifier.onProgressChange(download)
                }

            // Do after download completes

            if (download.downloadedImages != pageList.size) {
                download.status = Download.State.ERROR
                return
            }

            createComicInfoFile(
                tmpDir,
                download.manga,
                download.chapter,
                download.source,
            )

            val files = DownloadPublication.completedFiles(tmpDir, pageList.size)
            val archive = downloadPreferences.saveChaptersAsCBZ.get()
            val publication = DownloadPublication(context)
            val coroutine = currentCoroutineContext()
            val chapter = publication.publish(
                mangaDir,
                chapterDirname,
                archive,
                withDestination = { write ->
                    provider.writeToCurrentDestination(registration, mangaDir) {
                        coroutine.ensureActive()
                        write()
                    }
                },
            ) { target ->
                if (archive) {
                    archiveChapter(target, files)
                } else {
                    publishChapter(publication, target, files)
                }
            }
            if (!archive) DiskUtil.createNoMediaFile(chapter, context)
            cache.addChapter(chapterDirname, mangaDir, download.manga)

            // KMK v0.9.0
            DownloadWorkDirs.delete(context, download.chapter.id)

            download.status = Download.State.DOWNLOADED
        } catch (error: Throwable) {
            // KMK: an extension's own CancellationException fails the chapter instead of leaving it downloading
            currentCoroutineContext().ensureActive()
            if (error !is CancellationException) rethrowIfFatal(error)
            val reason = DownloadFailureMessage.of(context, error)
            logcat(LogPriority.ERROR) { "Chapter download failed: $reason" }
            download.status = Download.State.ERROR
            notifier.onError(
                reason,
                download.chapter.name,
                download.manga.title,
                download.manga.id,
            )
        }
    }

    private suspend fun completeExistingChapter(
        download: Download,
        registration: DownloadProvider.SourceFolderRegistration,
        folder: UniFile,
    ): Boolean {
        val coroutine = currentCoroutineContext()
        return provider.withCurrentDownloadFolder(registration, folder) {
            coroutine.ensureActive()
            download.status = Download.State.DOWNLOADED
        } != null
    }

    private fun failDownloadFolder(download: Download, reason: String? = null) {
        download.status = Download.State.ERROR
        notifier.onError(
            reason ?: context.stringResource(KMR.strings.download_folder_unavailable),
            download.chapter.name,
            download.manga.title,
            download.manga.id,
        )
    }

    /**
     * Gets the image from the filesystem if it exists or downloads it otherwise.
     *
     * @param page the page to download.
     * @param download the download of the page.
     * @param tmpDir the temporary directory of the download.
     */
    private suspend fun getOrDownloadImage(page: Page, download: Download, tmpDir: UniFile, dataSaver: DataSaver) {
        // If the image URL is empty, do nothing
        if (page.imageUrl == null) {
            return
        }

        val digitCount = (download.pages?.size ?: 0).toString().length.coerceAtLeast(3)
        val filename = "%0${digitCount}d".format(Locale.ENGLISH, page.number)
        val tmpFile = tmpDir.findFile("$filename.tmp")

        // Delete temp file if it exists
        tmpFile?.delete()

        try {
            val imageFile = DownloadWorkDirs.savedPage(tmpDir, filename)
            // If the image is already downloaded, do nothing. Otherwise download from network
            val file = when {
                imageFile != null -> imageFile
                chapterCache.isImageInCache(page.imageUrl!!) ->
                    copyImageFromCache(chapterCache.getImageFile(page.imageUrl!!), tmpDir, filename)
                else -> downloadImage(page, download.source, tmpDir, filename, dataSaver)
            }

            // When the page is ready, set page path, progress (just in case) and status
            page.uri = splitTallImageIfNeeded(file, tmpDir, filename).uri
            page.progress = 100
            page.status = Page.State.Ready
        } catch (e: Throwable) {
            // KMK: an extension's own CancellationException fails the page, like any other error
            currentCoroutineContext().ensureActive()
            if (e !is CancellationException) rethrowIfFatal(e)
            // Mark this page as error and allow to download the remaining
            page.progress = 0
            page.status = Page.State.Error(e)
            notifier.onError(
                DownloadFailureMessage.of(context, e),
                download.chapter.name,
                download.manga.title,
                download.manga.id,
            )
        }
    }

    /**
     * Downloads the image from network to a file in tmpDir.
     *
     * @param page the page to download.
     * @param source the source of the page.
     * @param tmpDir the temporary directory of the download.
     * @param filename the filename of the image.
     */
    private suspend fun downloadImage(
        page: Page,
        source: HttpSource,
        tmpDir: UniFile,
        filename: String,
        dataSaver: DataSaver,
    ): UniFile {
        page.status = Page.State.DownloadImage
        page.progress = 0
        return flow {
            val response = SourceRuntime.run(source, SourceRuntimeOperation.Image) {
                (this as HttpSource).getImage(page, dataSaver)
            }.getOrThrowSourceRuntimeException()
            val file = tmpDir.createFile("$filename.tmp")!!
            try {
                response.body.source().saveTo(file.openOutputStream())
                val extension = getImageExtension(response, file)
                file.renameTo("$filename.$extension")
            } catch (e: Exception) {
                response.close()
                file.delete()
                throw e
            }
            emit(file)
        }
            // Retry 3 times, waiting 2, 4 and 8 seconds between attempts.
            .retryWhen { _, attempt ->
                if (attempt < 3) {
                    delay((2L shl attempt.toInt()) * 1000)
                    if (source.isEhBasedSource()) {
                        page.imageUrl = SourceRuntime.run(source, SourceRuntimeOperation.ImageUrl) {
                            (this as HttpSource).getImageUrl(page)
                        }.getOrThrowSourceRuntimeException()
                    }
                    true
                } else {
                    false
                }
            }
            .first()
    }

    /**
     * Copies the image from cache to file in tmpDir.
     *
     * @param cacheFile the file from cache.
     * @param tmpDir the temporary directory of the download.
     * @param filename the filename of the image.
     */
    private fun copyImageFromCache(cacheFile: File, tmpDir: UniFile, filename: String): UniFile {
        val tmpFile = tmpDir.createFile("$filename.tmp")!!
        cacheFile.inputStream().use { input ->
            tmpFile.openOutputStream().use { output ->
                input.copyTo(output)
            }
        }
        val extension = ImageUtil.findImageType(cacheFile.inputStream()) ?: return tmpFile
        tmpFile.renameTo("$filename.${extension.extension}")
        cacheFile.delete()
        return tmpFile
    }

    /**
     * Returns the extension of the downloaded image from the network response, or if it's null,
     * analyze the file. If everything fails, assume it's a jpg.
     *
     * @param response the network response of the image.
     * @param file the file where the image is already downloaded.
     */
    private fun getImageExtension(response: Response, file: UniFile): String {
        val mime = response.body.contentType()?.run { if (type == "image") "image/$subtype" else null }
        return ImageUtil.getExtensionFromMimeType(mime) { file.openInputStream() }
    }

    private suspend fun splitTallImageIfNeeded(file: UniFile, tmpDir: UniFile, prefix: String): UniFile {
        if (!downloadPreferences.splitTallImages.get() || file.name.orEmpty().startsWith("${prefix}__")) return file
        // Network transfers stay parallel. Only one page at a time owns a decoder and its bitmaps.
        return DownloadWorkDirs.withImageDecoder {
            try {
                if (ImageUtil.splitTallImage(tmpDir, file, prefix) == ImageUtil.SplitResult.UNCHANGED) {
                    return@withImageDecoder file
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                logcat(LogPriority.ERROR) { "Downloaded image split failed" }
            }
            checkNotNull(DownloadWorkDirs.savedPage(tmpDir, prefix))
        }
    }

    private suspend fun publishChapter(publication: DownloadPublication, target: UniFile, files: List<UniFile>) {
        files.asFlow()
            .flatMapMerge(concurrency = downloadPreferences.parallelPageLimit.get().coerceIn(1, 15)) { file ->
                flow {
                    val out = publication.createNew(target, requireNotNull(file.name), directory = false)
                    file.openInputStream().use { input -> out.openOutputStream().use { output -> input.copyTo(output) } }
                    emit(Unit)
                }.flowOn(Dispatchers.IO)
            }
            .collect {}
    }

    private fun archiveChapter(zip: UniFile, files: List<UniFile>) {
        val encrypt = CbzCrypto.getPasswordProtectDlPref() && CbzCrypto.isPasswordSet()
        ZipWriter(context, zip, encrypt).use { writer -> files.forEach(writer::write) }
    }

    /**
     * Creates a ComicInfo.xml file inside the given directory.
     */
    private suspend fun createComicInfoFile(
        dir: UniFile,
        manga: Manga,
        chapter: Chapter,
        source: HttpSource,
    ) {
        val categories = getCategories.await(manga.id).map { it.name.trim() }.takeUnless { it.isEmpty() }
        val urls = getTracks.await(manga.id)
            .mapNotNull { track ->
                track.remoteUrl.takeUnless { url -> url.isBlank() }?.trim()
            }
            .plus(source.getChapterUrl(chapter.toSChapter()).trim())
            .distinct()

        val comicInfo = getComicInfo(
            manga,
            chapter,
            urls,
            categories,
            source.name,
        )

        // Remove the old file
        dir.findFile(COMIC_INFO_FILE)?.delete()
        dir.createFile(COMIC_INFO_FILE)!!.openOutputStream().use {
            val comicInfoString = xml.encodeToString(ComicInfo.serializer(), comicInfo)
            it.write(comicInfoString.toByteArray())
        }
    }

    /**
     * Returns true if all the queued downloads are in DOWNLOADED or ERROR state.
     */
    private fun areAllDownloadsFinished(): Boolean {
        return queueState.value.none { it.status.value <= Download.State.DOWNLOADING.value }
    }

    private fun addAllToQueue(downloads: List<Download>, autoStart: Boolean): Pair<Int, Long?> =
        synchronized(queueLock) {
            val previous = _queueState.value
            val savedIds = if (restoringQueue) store.snapshot().mapTo(HashSet()) { it.chapterId } else emptySet()
            val additions = newQueueEntries(previous, downloads.filterNot { it.chapter.id in savedIds })
            additions.forEach { download ->
                download.status = Download.State.QUEUE
            }
            if (additions.isNotEmpty()) {
                store.addAll(additions)
                _queueState.value = previous + additions
            }
            val shouldStart = additions.isNotEmpty() && autoStart && previous.isEmpty()
            if (restoringQueue && shouldStart) startAfterRestore = true
            additions.size to startGeneration.takeIf { shouldStart && !restoringQueue }
        }

    private fun removeFromQueue(download: Download) {
        synchronized(queueLock) {
            store.remove(download)
            if (download.status == Download.State.DOWNLOADING || download.status == Download.State.QUEUE) {
                download.status = Download.State.NOT_DOWNLOADED
            }
            _queueState.value -= download
        }
    }

    private inline fun removeFromQueueIf(predicate: (chapterId: Long, mangaId: Long) -> Boolean): List<Long> {
        val removed = synchronized(queueLock) {
            pendingPromotion?.cancel()
            val queue = _queueState.value
            val downloads = queue.filter { predicate(it.chapter.id, it.manga.id) }
            val chapterIds = if (restoringQueue) {
                store.snapshot().filter { predicate(it.chapterId, it.mangaId) }.map { it.chapterId }
            } else {
                downloads.map { it.chapter.id }
            }
            store.removeAll(chapterIds)
            downloads.forEach { download ->
                if (download.status == Download.State.DOWNLOADING || download.status == Download.State.QUEUE) {
                    download.status = Download.State.NOT_DOWNLOADED
                }
            }
            _queueState.value = queue - downloads.toSet()
            chapterIds
        }
        discardRemovedWork(removed)
        return removed
    }

    private fun discardRemovedWork(chapterIds: List<Long>) {
        scope.launch {
            for (id in chapterIds) {
                DownloadWorkDirs.discardIfRemoved(context, id) {
                    queueState.value.any { it.chapter.id == id }
                }
            }
        }
    }

    fun removeFromQueue(chapters: List<Chapter>) {
        val chapterIds = chapters.mapTo(HashSet()) { it.id }
        removeFromQueueIf { chapterId, _ -> chapterId in chapterIds }
    }

    internal fun removeFromQueue(manga: Manga): List<Long> =
        removeFromQueueIf { _, mangaId -> mangaId == manga.id }

    internal fun startDownloadNow(chapterId: Long) {
        synchronized(queueLock) {
            pendingPromotion?.cancel()
            val queued = _queueState.value.firstOrNull { it.chapter.id == chapterId }
            if (queued != null) {
                prioritizeDownloads(listOf(queued))
                return
            }
            pendingPromotion = scope.launch {
                try {
                    sourceManager.awaitInitialization()
                    val download = store.resolve(chapterId) ?: return@launch
                    val lookupContext = currentCoroutineContext()
                    synchronized(queueLock) {
                        lookupContext.ensureActive()
                        val current = _queueState.value.firstOrNull { it.chapter.id == chapterId }
                        val next = current ?: download
                        if (next.manga.id in cleaningManga || next.chapter.id in cleaningChapters) {
                            notifier.onWarning(context.getString(R.string.kmk_download_enqueue_during_cleanup))
                            return@launch
                        }
                        promoteDownloads(listOf(next))
                        requestStart()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    logcat(LogPriority.ERROR) { "Unable to prioritize the download" }
                }
            }
        }
    }

    internal fun prioritizeDownloads(downloads: List<Download>) {
        if (downloads.isEmpty()) return
        synchronized(queueLock) {
            val available = downloads.filterNot { it.manga.id in cleaningManga || it.chapter.id in cleaningChapters }
            if (available.size != downloads.size) {
                notifier.onWarning(context.getString(R.string.kmk_download_enqueue_during_cleanup))
            }
            if (available.isEmpty()) return
            pendingPromotion?.cancel()
            promoteDownloads(available)
            requestStart()
        }
    }

    private fun promoteDownloads(downloads: List<Download>) {
        val front = downloads.distinctBy { it.chapter.id }
        val frontIds = front.mapTo(HashSet()) { it.chapter.id }
        if (isRunning) pauseActiveDownloads()
        front.forEach { it.status = Download.State.QUEUE }
        store.prepend(front)
        _queueState.value = front + _queueState.value.filterNot { it.chapter.id in frontIds }
    }

    private fun internalClearQueue(): List<Download> =
        synchronized(queueLock) {
            cancelPendingStart()
            cancelDownloaderJob()
            val previous = _queueState.value
            previous.forEach { download ->
                if (download.status == Download.State.DOWNLOADING || download.status == Download.State.QUEUE) {
                    download.status = Download.State.NOT_DOWNLOADED
                }
            }
            store.replaceAll(emptyList())
            _queueState.value = emptyList()
            previous
        }

    internal fun isQueueReadyForCleanup(): Boolean = synchronized(queueLock) { queueRestoredSuccessfully }

    internal suspend fun <T> cleanUnqueuedManga(mangaId: Long, cleanup: suspend () -> T): T? =
        cleanUnqueued(mangaId, chapterId = null, cleanup = cleanup)

    internal suspend fun <T> cleanUnqueuedChapter(chapter: Chapter, cleanup: suspend () -> T): T? =
        cleanUnqueued(chapter.mangaId, chapter.id) { DownloadWorkDirs.withChapter(chapter.id, cleanup) }

    private suspend fun <T> cleanUnqueued(mangaId: Long, chapterId: Long?, cleanup: suspend () -> T): T? {
        synchronized(queueLock) {
            if (!queueRestoredSuccessfully || mangaId in enqueueingManga ||
                queueState.value.any { it.manga.id == mangaId && (chapterId == null || it.chapter.id == chapterId) }
            ) {
                return null
            }
            if (mangaId in cleaningManga) return null
            if (chapterId == null) {
                if (mangaId in cleaningChapters.values) return null
                cleaningManga.add(mangaId)
            } else {
                if (chapterId in cleaningChapters) return null
                cleaningChapters[chapterId] = mangaId
            }
        }
        return try {
            cleanup()
        } finally {
            synchronized(queueLock) {
                if (chapterId == null) cleaningManga.remove(mangaId) else cleaningChapters.remove(chapterId)
            }
        }
    }

    fun updateQueue(downloads: List<Download>) {
        synchronized(queueLock) {
            val visible = _queueState.value.associateBy { it.chapter.id }
            val ordered = downloads.mapNotNull { visible[it.chapter.id] }
            if (ordered.isEmpty()) return
            // Reorder only current entries. Keep completed rows removed and preserve running and failed states.
            val orderedIds = ordered.mapTo(HashSet()) { it.chapter.id }
            store.prepend(ordered)
            _queueState.value = ordered + _queueState.value.filterNot { it.chapter.id in orderedIds }
        }
    }

    companion object {
        const val TMP_DIR_SUFFIX = "_tmp"
        const val WARNING_NOTIF_TIMEOUT_MS = 30_000L
        const val CHAPTERS_PER_SOURCE_QUEUE_WARNING_THRESHOLD = 15
        private const val DOWNLOADS_QUEUED_WARNING_THRESHOLD = 30
    }
}

/** Call within the queue mutation lock so another enqueue cannot claim the same chapter. */
internal fun newQueueEntries(current: List<Download>, candidates: List<Download>): List<Download> {
    val queuedIds = current.mapTo(HashSet()) { it.chapter.id }
    return candidates.filter { queuedIds.add(it.chapter.id) }
}

// Arbitrary minimum required space to start a download: 200 MB
private const val MIN_DISK_SPACE = 200L * 1024 * 1024
