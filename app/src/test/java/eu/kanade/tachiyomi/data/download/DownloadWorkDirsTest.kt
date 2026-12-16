package eu.kanade.tachiyomi.data.download

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class DownloadWorkDirsTest {
    @TempDir
    lateinit var files: File

    private fun context(): Context = mockk { every { filesDir } returns files }

    private fun dir(id: Long) = File(DownloadWorkDirs.root(context()), id.toString())

    @Test
    fun decoderIsBoundedAcrossChaptersAndReleasesOnFailure() = runBlocking {
        val active = java.util.concurrent.atomic.AtomicInteger()
        val peak = java.util.concurrent.atomic.AtomicInteger()
        runCatching { DownloadWorkDirs.withImageDecoder { error("interrupted") } }
        kotlinx.coroutines.coroutineScope {
            repeat(15) {
                launch(kotlinx.coroutines.Dispatchers.Default) {
                    DownloadWorkDirs.withImageDecoder {
                        val count = active.incrementAndGet()
                        peak.updateAndGet { previous -> maxOf(previous, count) }
                        Thread.sleep(5)
                        active.decrementAndGet()
                    }
                }
            }
        }
        assertEquals(1, peak.get())
    }

    @Test
    fun workDirectoryFailureIsLocalToOneChapter() {
        val ctx = context()
        DownloadWorkDirs.root(ctx).mkdirs()
        dir(7).writeText("occupied")
        assertNull(DownloadWorkDirs.forChapter(ctx, 7))
        assertNotNull(DownloadWorkDirs.forChapter(ctx, 8))
        assertEquals("occupied", dir(7).readText())
    }

    @Test
    fun clearWaitsForWriterAndReclaimsPagesWithoutAnotherStart() = runBlocking {
        val ctx = context()
        val release = CompletableDeferred<Unit>()
        val writer = launch(start = CoroutineStart.UNDISPATCHED) {
            DownloadWorkDirs.withChapter(7) {
                dir(7).mkdirs()
                dir(7).resolve("001.jpg").writeText("page")
                release.await()
                assertTrue(dir(7).resolve("001.jpg").exists())
            }
        }
        val cleanup = launch(start = CoroutineStart.UNDISPATCHED) {
            DownloadWorkDirs.discardIfRemoved(ctx, 7) { false }
        }
        assertFalse(cleanup.isCompleted)
        release.complete(Unit)
        writer.join()
        cleanup.join()
        assertFalse(dir(7).exists())
    }

    @Test
    fun queuedChaptersKeepPagesDuringPauseReorderAndRequeue() = runBlocking {
        val ctx = context()
        dir(7).mkdirs()
        val page = dir(7).resolve("001.jpg").apply { writeText("page") }
        DownloadWorkDirs.discardIfRemoved(ctx, 7) { true }
        assertEquals("page", page.readText())
    }
}
