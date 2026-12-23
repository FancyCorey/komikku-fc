package eu.kanade.tachiyomi.ui.reader.loader

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class HttpPageLoaderLifecycleSourceTest {

    private val source = File(
        "src/main/java/eu/kanade/tachiyomi/ui/reader/loader/HttpPageLoader.kt",
    ).readText()

    @Test
    fun `off skips both speculative paths but keeps visible page requests`() {
        assertTrue(source.contains("resourceConfig.preloadSize > 0 && readerPreferences.aggressivePageLoading.get()"))
        assertTrue(source.contains("if (amount == 0) return emptyList()"))
        assertTrue(source.contains("queue.put(page, ReaderPageRequestPriority.CURRENT)"))
    }

    @Test
    fun `recycle closes owned work and hands the page snapshot to the cache`() {
        val recycleBody = source
            .substringAfter("override fun recycle()")
            .substringBefore("private fun startWorkers")

        assertTrue(recycleBody.contains("queue.close()"))
        assertTrue(recycleBody.contains("scope.cancel()"))
        assertFalse(recycleBody.contains("launchIO"))
        assertFalse(recycleBody.contains("putPageListToCache"))
        assertTrue(recycleBody.contains("chapterCache.savePageListOnRecycle"))
        assertTrue(source.contains("if (isRecycled) return@also"))
    }

    @Test
    fun `queued HTTP work is bounded and instant retries share the worker limit`() {
        assertTrue(source.contains("BoundedReaderPageQueue(resourceConfig.queueCapacity)"))
        assertTrue(source.contains("queue.put(page, priority)"))
        assertTrue(source.contains("Semaphore(resourceConfig.workerCount)"))
        assertTrue(source.contains("loadPermits.withPermit"))
        assertFalse(source.contains("PriorityBlockingQueue"))
        assertFalse(source.contains("queue.offer(PriorityPage"))
    }

    @Test
    fun `page cancellation is rethrown before ordinary error state is assigned`() {
        val loadMethod = source.substringAfter("private suspend fun internalLoadPage")
        val catchBody = loadMethod.substringAfter("} catch (e: Throwable) {")
        val cancellationRethrow = catchBody.indexOf("if (e is CancellationException)")
        val errorAssignment = catchBody.indexOf("Page.State.Error(e)")

        assertTrue(cancellationRethrow >= 0)
        assertTrue(errorAssignment > cancellationRethrow)
    }

    @Test
    fun `reader background cancels workers and foreground restarts the same bounded owner`() {
        assertTrue(source.contains("override fun onReaderBackground()"))
        assertTrue(source.contains("queue.pause()"))
        assertTrue(source.contains("workerJobs.forEach { it.cancel() }"))
        assertTrue(source.contains("instantRetryJobs.toList().forEach { it.cancel() }"))
        assertTrue(source.contains("override fun onReaderForeground()"))
        assertTrue(source.contains("queue.resume()"))
        assertTrue(source.contains("startWorkers()"))
        assertTrue(source.contains("requeueInstantRetry(page)"))
    }
}
