package eu.kanade.tachiyomi.ui.reader.loader

import android.app.Application
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.database.models.toDomainChapter
import eu.kanade.tachiyomi.source.SourceRuntime
import eu.kanade.tachiyomi.source.SourceRuntimeFailureRegistry
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import eu.kanade.tachiyomi.source.getOrThrowSourceRuntimeException
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.rethrowIfFatal
import eu.kanade.tachiyomi.ui.reader.ReaderEffectiveResourcePolicy
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.util.system.connectivityManager
import exh.source.isEhBasedSource
import exh.util.DataSaver
import exh.util.DataSaver.Companion.getImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.coroutines.coroutineContext
import kotlin.math.min

/**
 * Loader used to load chapters from an online source.
 */
@OptIn(DelicateCoroutinesApi::class)
internal class HttpPageLoader(
    private val chapter: ReaderChapter,
    private val source: HttpSource,
    private val chapterCache: ChapterCache = Injekt.get(),
    // SY -->
    private val readerPreferences: ReaderPreferences = Injekt.get(),
    sourcePreferences: SourcePreferences = Injekt.get(),
    // SY <--
    // KMK -->
    private val isMobileData: () -> Boolean = { Injekt.get<Application>().connectivityManager.isActiveNetworkMetered },
    // KMK <--
) : PageLoader() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val workerLock = Any()
    private val workerJobs = mutableListOf<Job>()
    private val instantRetryJobs = mutableSetOf<Job>()
    private val explicitRetries = mutableMapOf<ReaderPage, RetryRoute>()
    // KMK -->
    private val pageSubscribers = mutableMapOf<ReaderPage, PageSubscribers>()
    // Data Saver temporarily rewrites page.imageUrl while the source fetches it.
    private val downloadingImageUrls = mutableMapOf<ReaderPage, String>()
    // KMK <--
    private var backgrounded = false

    private val resourceConfig = ReaderEffectiveResourcePolicy.resolve(
        rawWorkerCount = readerPreferences.readerThreads.get(),
        rawPreloadSize = readerPreferences.preloadSize.get(),
        rawCacheSizeMb = readerPreferences.cacheSize.get(),
        rawArchiveReaderMode = readerPreferences.archiveReaderMode.get(),
    )
    private val queue = BoundedReaderPageQueue(resourceConfig.queueCapacity)
    // Only one overflow admission may block on a full queue, even while workers are paused.
    private val queueAdmissionDispatcher = Dispatchers.IO.limitedParallelism(1)

    // SY -->
    private val dataSaver = DataSaver(source, sourcePreferences)
    // SY <--

    private val loadPermits = Semaphore(resourceConfig.workerCount)

    private enum class RetryRoute {
        QUEUED,
        INSTANT,
    }

    // KMK -->
    private class PageSubscribers {
        var count = 0
        val admission = Mutex()
        var request: ReaderPageQueueRequest? = null
    }
    // KMK <--

    init {
        startWorkers()
    }

    override var isLocal: Boolean = false

    override fun onReaderBackground() {
        synchronized(workerLock) {
            if (isRecycled) return
            backgrounded = true
            queue.pause()
            workerJobs.forEach { it.cancel() }
            workerJobs.clear()
            instantRetryJobs.toList().forEach { it.cancel() }
        }
    }

    override fun onReaderForeground() {
        synchronized(workerLock) {
            if (isRecycled) return
            backgrounded = false
            queue.resume()
            startWorkers()
        }
    }

    /**
     * Returns the page list for a chapter. It tries to return the page list from the local cache,
     * otherwise fallbacks to network.
     */
    override suspend fun getPages(): List<ReaderPage> {
        val pages = try {
            chapterCache.getPageListFromCache(chapter.chapter.toDomainChapter()!!)
        } catch (e: Throwable) {
            if (e is CancellationException) {
                throw e
            }
            // KMK v0.8.10-fix6/fix7: this cache-miss fallback call was NOT covered by the outer
            // catch(Throwable) -- a LinkageError thrown here would still propagate out of getPages()
            // uncaught, since we're already inside the catch block that handles it, not wrapping the
            // fallback expression itself. Route through SourceRuntime. fix7: ChapterLoader.loadChapter()
            // already wraps this in catch(Throwable) and sets ReaderChapter.State.Error(e) before
            // rethrowing, so this specific escape is not itself an app-crash today -- but
            // getOrThrowSourceRuntimeException() converts a recoverable failure into an Exception
            // (RecoverableSourceRuntimeException) instead of a raw Error, so any downstream
            // Exception-only handling in the reader chain is also protected, with no behavior change
            // for the existing catch(Throwable) path.
            SourceRuntime.run(source, SourceRuntimeOperation.PageList) {
                getPageList(chapter.chapter)
            }.getOrThrowSourceRuntimeException().also { fetchedPages ->
                if (isRecycled) return@also
                try {
                    chapterCache.putPageListToCache(chapter.chapter.toDomainChapter()!!, fetchedPages)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    rethrowIfFatal(e)
                }
            }
        }
        // SY -->
        val rp = pages.mapIndexed { index, page ->
            // Don't trust sources and use our own indexing
            ReaderPage(index, page.url, page.imageUrl)
        }
        // KMK: Both background paths respect Off. Visible pages still use CURRENT.
        if (resourceConfig.preloadSize > 0 && readerPreferences.aggressivePageLoading.get() && !savesMobileData()) {
            rp.forEach {
                if (it.status == Page.State.Queue) {
                    queue.offer(it, ReaderPageRequestPriority.PRELOAD)
                }
            }
        }
        return rp
        // SY <--
    }

    /**
     * Loads a page through the queue. Handles re-enqueueing pages if they were evicted from the cache.
     */
    // KMK -->
    override suspend fun loadPage(page: ReaderPage) = withIOContext {
        val imageUrl = page.imageUrl
        val imageMissing = page.status == Page.State.Ready && imageUrl != null && !chapterCache.isImageInCache(imageUrl)
        val subscribers = synchronized(workerLock) {
            if (isRecycled) return@withIOContext
            // A fresh subscription can recover an error or a cache eviction. Explicit retries
            // reserve the page as loading and own recovery until they finish.
            if (page.status is Page.State.Error ||
                (imageMissing && page.status == Page.State.Ready && page.imageUrl == imageUrl)
            ) {
                page.status = Page.State.Queue
            }
            pageSubscribers.getOrPut(page, ::PageSubscribers).also { it.count++ }
        }

        var preloads = emptyList<ReaderPageQueueRequest>()
        try {
            // Only one subscriber can wait for queue capacity for this page. If it is cancelled,
            // the next subscriber can admit the page after the waiting reservation is released.
            subscribers.admission.withLock {
                if (page.status == Page.State.Queue) {
                    val admission = runInterruptible {
                        queue.put(page, ReaderPageRequestPriority.CURRENT).also {
                            if (it is ReaderPageQueueAdmission.Enqueued) subscribers.request = it.request
                        }
                    }
                    if (admission == ReaderPageQueueAdmission.Closed) return@withIOContext
                }
            }
            preloads = preloadNextPages(page, if (savesMobileData()) MOBILE_DATA_PRELOAD else resourceConfig.preloadSize)
            awaitCancellation()
        } finally {
            synchronized(workerLock) {
                if (--subscribers.count == 0) {
                    pageSubscribers.remove(page)
                    if (page.status == Page.State.Queue) {
                        subscribers.request?.let(queue::remove)
                    }
                }
                preloads.forEach { request ->
                    if (request.page.status == Page.State.Queue) {
                        queue.remove(request)
                    }
                }
            }
        }
    }
    // KMK <--

    /**
     * Retries every failed page in the requested page's chapter. The individual page holders use
     * this same entry point, so tapping any visible Retry action recovers the complete current
     * failed set, including the tapped page if the viewer could not decode its cached image.
     */
    override fun retryPage(page: ReaderPage) {
        scheduleRetries(page, includeDecodeFailure = true)
    }

    fun retryFailedPages(preferredPage: ReaderPage?): Int {
        return scheduleRetries(preferredPage, includeDecodeFailure = false)
    }

    private fun scheduleRetries(preferredPage: ReaderPage?, includeDecodeFailure: Boolean): Int {
        synchronized(workerLock) {
            if (isRecycled) return 0
            val pages = chapter.pages.orEmpty()
            val retries = pages.filter { it.status is Page.State.Error }.toMutableList()
            // A decoder can offer Retry while the downloaded page is still marked Ready.
            if (preferredPage != null && preferredPage in pages &&
                (retries.remove(preferredPage) || (includeDecodeFailure && preferredPage.status == Page.State.Ready))
            ) {
                retries.add(0, preferredPage)
            }
            if (retries.isEmpty()) return 0

            SourceRuntimeFailureRegistry.clear(source.id)
            val instant = !backgrounded && readerPreferences.readerInstantRetry.get()
            retries.forEach { page ->
                val direct = instant && page === preferredPage
                explicitRetries[page] = if (direct) RetryRoute.INSTANT else RetryRoute.QUEUED
                page.status = Page.State.LoadPage
                if (direct) startInstantRetry(page) else enqueue(page, ReaderPageRequestPriority.RETRY)
            }
            return retries.size
        }
    }

    // KMK -->
    override fun recycle() {
        val pagesToSave = synchronized(workerLock) {
            if (isRecycled) return
            super.recycle()
            backgrounded = true
            explicitRetries.clear()
            workerJobs.clear()
            queue.close()
            scope.cancel()
            val snapshot = chapter.pages?.map { page ->
                Page(page.index, page.url, downloadingImageUrls[page] ?: page.imageUrl)
            }
            downloadingImageUrls.clear()
            pageSubscribers.clear()
            snapshot
        }
        if (pagesToSave != null) {
            chapter.chapter.toDomainChapter()?.let { chapterCache.savePageListOnRecycle(it, pagesToSave) }
        }
    }
    // KMK <--

    private fun startWorkers() {
        synchronized(workerLock) {
            if (isRecycled || backgrounded || workerJobs.any { it.isActive }) return
            repeat(resourceConfig.workerCount) {
                workerJobs += scope.launchIO { runWorker() }
            }
        }
    }

    private suspend fun runWorker() {
        while (true) {
            val request = runInterruptible { queue.take() } ?: return
            loadRequest(request.page, request)
        }
    }

    private fun startInstantRetry(page: ReaderPage) {
        var entered = false
        val job = scope.launch(start = CoroutineStart.LAZY) {
            entered = true
            loadRequest(page, request = null)
        }
        instantRetryJobs += job
        job.invokeOnCompletion {
            synchronized(workerLock) {
                instantRetryJobs.remove(job)
                if (!entered) requeueInstantRetry(page)
            }
        }
        job.start()
    }

    private fun requeueInstantRetry(page: ReaderPage) {
        if (!isRecycled && explicitRetries[page] == RetryRoute.INSTANT) {
            explicitRetries[page] = RetryRoute.QUEUED
            enqueue(page, ReaderPageRequestPriority.RETRY)
        }
    }

    private suspend fun loadRequest(page: ReaderPage, request: ReaderPageQueueRequest?) {
        var result: Page.State? = null
        var cancelled = false
        try {
            loadPermits.withPermit {
                coroutineContext.ensureActive()
                val force = synchronized(workerLock) {
                    if (backgrounded || isRecycled) {
                        cancelled = true
                        return
                    }
                    val retry = explicitRetries[page]
                    if (request == null) {
                        if (retry != RetryRoute.INSTANT) return
                    } else if (retry == RetryRoute.INSTANT || (retry == null && page.status != Page.State.Queue)) {
                        return
                    }
                    page.status = Page.State.LoadPage
                    retry != null
                }
                result = internalLoadPage(page, force)
            }
        } catch (e: CancellationException) {
            cancelled = true
            throw e
        } finally {
            // KMK -->
            synchronized(workerLock) {
                downloadingImageUrls.remove(page)
                request?.let(queue::complete)
                if (!isRecycled) {
                    // A synchronous cache write can finish after backgrounding has cancelled this job.
                    val wasCancelled = cancelled || !coroutineContext.isActive
                    val terminalStatus = result.takeUnless { wasCancelled }
                    if (terminalStatus != null) {
                        explicitRetries.remove(page)
                        if (terminalStatus == Page.State.Ready) {
                            val imageUrl = page.imageUrl!!
                            val cache = chapterCache
                            page.stream = { cache.getImageFile(imageUrl).inputStream() }
                        }
                        page.status = terminalStatus
                    } else if (request == null) {
                        if (wasCancelled) requeueInstantRetry(page)
                    } else if (explicitRetries[page] == RetryRoute.QUEUED) {
                        // This request may have been taken just before an explicit retry reserved
                        // the page. Its attempted queue admission then saw the page as active.
                        enqueue(page, ReaderPageRequestPriority.RETRY)
                    } else if (wasCancelled && explicitRetries[page] == null &&
                        (
                            page.status == Page.State.Queue || page.status == Page.State.LoadPage ||
                                page.status == Page.State.DownloadImage
                            )
                    ) {
                        page.status = Page.State.Queue
                        enqueue(page, request.priority)
                    }
                }
                Unit
            }
            // KMK <--
        }
    }

    // KMK -->
    private fun savesMobileData(): Boolean =
        resourceConfig.preloadSize > MOBILE_DATA_PRELOAD && readerPreferences.saveMobileData.get() && isMobileData()
    // KMK <--

    /**
     * Preloads the given [amount] of pages after the [currentPage] with a lower priority.
     *
     * @return queue requests that were added and therefore belong to the current subscriber
     */
    private fun preloadNextPages(currentPage: ReaderPage, amount: Int): List<ReaderPageQueueRequest> {
        if (amount == 0) return emptyList()
        val pageIndex = currentPage.index
        val pages = currentPage.chapter.pages ?: return emptyList()
        if (pageIndex == pages.lastIndex) return emptyList()

        return pages
            .subList(pageIndex + 1, min(pageIndex + 1 + amount, pages.size))
            .mapNotNull {
                if (it.status == Page.State.Queue) {
                    when (val admission = queue.offer(it, ReaderPageRequestPriority.PRELOAD)) {
                        is ReaderPageQueueAdmission.Enqueued -> admission.request
                        else -> null
                    }
                } else {
                    null
                }
            }
    }

    /**
     * Loads the page, retrieving the image URL and downloading the image if necessary.
     * Downloaded images are stored in the chapter cache.
     *
     * @param page the page whose source image has to be downloaded.
     */
    // KMK -->
    private suspend fun internalLoadPage(page: ReaderPage, force: Boolean): Page.State {
        return try {
            val refreshImageUrl = force && source.isEhBasedSource()
            val cachedImageUrl = synchronized(workerLock) {
                coroutineContext.ensureActive()
                if (refreshImageUrl) page.imageUrl = null
                page.imageUrl
            }
            val imageUrl = if (cachedImageUrl.isNullOrEmpty()) {
                val resolvedUrl = SourceRuntime.run(source, SourceRuntimeOperation.ImageUrl) {
                    (this as HttpSource).getImageUrl(page)
                }.getOrThrowSourceRuntimeException()
                synchronized(workerLock) {
                    coroutineContext.ensureActive()
                    page.imageUrl = resolvedUrl
                }
                resolvedUrl
            } else {
                cachedImageUrl
            }

            if (force || !chapterCache.isImageInCache(imageUrl)) {
                synchronized(workerLock) {
                    coroutineContext.ensureActive()
                    downloadingImageUrls[page] = imageUrl
                    page.status = Page.State.DownloadImage
                }
                val imageResponse = SourceRuntime.run(source, SourceRuntimeOperation.Image) {
                    (this as HttpSource).getImage(page, dataSaver)
                }.getOrThrowSourceRuntimeException()
                chapterCache.putImageToCache(imageUrl, imageResponse, requireWrite = force)
            }

            Page.State.Ready
        } catch (e: Throwable) {
            if (e is CancellationException) {
                throw e
            }
            rethrowIfFatal(e)
            Page.State.Error(e)
        }
    }
    // KMK <--

    fun boostPage(page: ReaderPage) {
        synchronized(workerLock) {
            if (!isRecycled && page.status == Page.State.Queue) {
                enqueue(page, ReaderPageRequestPriority.RETRY)
            }
        }
    }

    private fun enqueue(page: ReaderPage, priority: ReaderPageRequestPriority) {
        if (queue.offer(page, priority) == ReaderPageQueueAdmission.Full) {
            scope.launch(queueAdmissionDispatcher) {
                runInterruptible { queue.put(page, priority) }
            }
        }
    }

    // KMK -->
    private companion object {
        const val MOBILE_DATA_PRELOAD = 2
    }
    // KMK <--
}
