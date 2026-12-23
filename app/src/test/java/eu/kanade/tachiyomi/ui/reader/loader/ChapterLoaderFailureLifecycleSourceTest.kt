package eu.kanade.tachiyomi.ui.reader.loader

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class ChapterLoaderFailureLifecycleSourceTest {

    private val source = File(
        "src/main/java/eu/kanade/tachiyomi/ui/reader/loader/ChapterLoader.kt",
    ).readText()

    @Test
    fun `only the latest load of a chapter attaches its loader, publishes or records a failure`() {
        val loadMethod = source
            .substringAfter("suspend fun loadChapter")
            .substringBefore("private fun chapterIsReady")
        val cancellationCatch = loadMethod.indexOf("catch (e: CancellationException)")
        val ordinaryCatch = loadMethod.indexOf("catch (e: Throwable)")

        assertTrue(cancellationCatch >= 0)
        assertTrue(ordinaryCatch > cancellationCatch)
        // The owner is claimed before any suspension, with readiness rechecked under the chapter's lock.
        val claim = loadMethod.indexOf("chapter.loadAttempt = attempt")
        assertTrue(claim in 0 until loadMethod.indexOf("withContext(loadDispatcher)"))
        assertTrue(loadMethod.lastIndexOf("if (chapterIsReady(chapter)) return", claim) > loadMethod.lastIndexOf("synchronized(chapter) {", claim))
        assertTrue(loadMethod.contains("if (!adopt(chapter, attempt, createdLoader))"))
        assertTrue(loadMethod.contains("if (chapter.loadAttempt !== attempt || chapter.pageLoader !== createdLoader)"))
        assertTrue(
            loadMethod.indexOf("settleFailedLoad(chapter, attempt, loader, ReaderChapter.State.Wait)", cancellationCatch) in
                (cancellationCatch + 1)..<ordinaryCatch,
        )
        // An ordinary failure is an error only while the load is still active; a cancelled load waits.
        assertTrue(loadMethod.indexOf("if (isActive) ReaderChapter.State.Error(e) else ReaderChapter.State.Wait", ordinaryCatch) > ordinaryCatch)
        assertTrue(loadMethod.indexOf("settleFailedLoad(chapter, attempt, loader, failure)", ordinaryCatch) > ordinaryCatch)
        assertTrue(source.contains("if (chapter.loadAttempt !== attempt) return"))
        // A load cancelled before its block starts on the load dispatcher is settled too.
        assertTrue(loadMethod.contains("settleFailedLoad(chapter, attempt, null, ReaderChapter.State.Wait)"))
    }
}
