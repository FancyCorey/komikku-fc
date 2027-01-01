package eu.kanade.tachiyomi.data.download

import android.app.Application
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hippo.unifile.UniFile
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.core.metadata.comicinfo.COMIC_INFO_FILE
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.history.model.History
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.util.Date

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30])
class OutsideLibraryCleanupTest {
    @get:Rule
    val temp = TemporaryFolder()

    // The Windows host lacks both Android lstat and a JDK file key. Supply an identity
    // for the tiny fixtures only. On hosts with native keys, exercise the production path.
    private fun fileCleanup(countOnly: Boolean = false, only: Set<String>? = null) = if (java.io.File.separatorChar == '/') {
        CleanupCounts(countOnly, only)
    } else {
        CleanupCounts(countOnly, only) { file, attrs ->
            attrs.fileKey() ?: if (attrs.isDirectory) attrs.creationTime() else file.readBytes().toList()
        }
    }

    @Test
    fun refreshFindsTheLatestUniqueCompletedChapterInReadingHistory() {
        val previous = Chapter.create().copy(id = 11, read = true)
        val latest = previous.copy(id = 12)
        val unfinished = previous.copy(id = 13, read = false)
        val chapters = listOf(previous, latest, unfinished)
        val oldest = History(1, previous.id, Date(1), 1)
        val recent = History(2, latest.id, Date(2), 1)
        val stillReading = History(3, unfinished.id, Date(3), 1)
        assertEquals(latest, latestCompletedDownloadCandidate(chapters, listOf(recent, oldest, stillReading)))
        assertNull(latestCompletedDownloadCandidate(chapters, listOf(oldest.copy(readAt = Date(0)))))
        assertNull(latestCompletedDownloadCandidate(chapters, listOf(recent, oldest.copy(readAt = recent.readAt))))
    }

    @Test
    fun missingFileIdentityPreservesBothArchivesAndDirectories() = runBlocking {
        val folder = temp.newFolder("One")
        val page = folder.resolve("001.jpg").apply { writeText("page") }
        val archive = temp.newFile("Two.cbz").apply { writeText("archive") }
        val counts = CleanupCounts { _, _ -> null }
        counts.deleteKnownDownloads(requireNotNull(UniFile.fromFile(temp.root)), setOf("One", "Two.cbz")) { _, _ ->
            error("Unknown files must not reach deletion checks")
        }
        assertEquals(0, counts.downloads)
        assertFalse(counts.incomplete)
        assertTrue(page.exists())
        assertTrue(archive.exists())
    }

    @Test
    fun onlyKnownDownloadsDisappearFromDisk() = runBlocking {
        val chapter = temp.newFolder("One")
        chapter.resolve("001.jpg").writeText("page")
        chapter.resolve("ComicInfo.xml").writeText("metadata")
        val archive = temp.newFile("Two.cbz")
        val mixed = temp.newFolder("Three")
        mixed.resolve("001.jpg").writeText("page")
        val note = mixed.resolve("notes.txt").apply { writeText("keep") }
        val extra = temp.newFile("Other.cbz")
        val staging = temp.newFolder("Four_tmp")
        staging.resolve("002.png").writeText("unfinished")
        val counts = fileCleanup()
        counts.deleteKnownDownloads(
            requireNotNull(UniFile.fromFile(temp.root)),
            setOf("One", "Two.cbz", "Three", "Four_tmp"),
        ) { _, _ -> true }
        assertEquals(2, counts.downloads)
        assertFalse(counts.incomplete)
        assertFalse(chapter.exists())
        assertFalse(archive.exists())
        assertTrue(extra.exists())
        assertTrue(staging.exists())
        assertEquals("keep", note.readText())
    }

    @Test
    fun partialDownloadSpaceDeletionKeepsRemainingFilesUnderAnUnpublishedName() = runBlocking {
        val chapter = temp.newFolder("Chapter")
        chapter.resolve("001.jpg").writeText("page 1")
        chapter.resolve("002.jpg").writeText("page 2")
        chapter.resolve(COMIC_INFO_FILE).writeText("metadata")
        val root = requireNotNull(UniFile.fromFile(temp.root))
        fun counts(countOnly: Boolean, only: Set<String>? = null) =
            CleanupCounts(countOnly, only, isolateDirectories = true) { file, attrs ->
                val afterFirstDeletion = file.parentFile?.name.orEmpty().startsWith(".kmk-cleanup-") &&
                    file.parentFile?.list()?.size == 2
                if (afterFirstDeletion) null else attrs.fileKey() ?: attrs.creationTime()
            }
        val preview = counts(countOnly = true)
        preview.deleteKnownDownloads(root, setOf("Chapter")) { _, _ -> true }
        assertEquals(1, preview.downloads)

        val cleanup = counts(countOnly = false, only = preview.found)
        cleanup.deleteKnownDownloads(root, setOf("Chapter")) { _, _ -> true }

        assertTrue(cleanup.incomplete)
        assertTrue(cleanup.retainedDirectory)
        assertEquals(0, cleanup.downloads)
        assertFalse(chapter.exists())
        val isolated = temp.root.listFiles()!!.single()
        assertNull(requireNotNull(UniFile.fromFile(isolated)).chapterIndexName(isolated.name))
        assertEquals("metadata", isolated.resolve(COMIC_INFO_FILE).readText())
        assertEquals(1, isolated.listFiles()!!.count { it.extension == "jpg" })
    }

    @Test
    fun downloadSpaceReportsDocumentFoldersWithoutDeletingThem() = runBlocking {
        val document = mockk<UniFile> {
            every { name } returns "Chapter"
            every { isFile } returns false
            every { isDirectory } returns true
            every { uri } returns Uri.parse("content://fixture/document/chapter")
        }
        val root = mockk<UniFile> {
            every { listFiles() } returns arrayOf(document)
        }
        val preview = CleanupCounts(countOnly = true, isolateDirectories = true)
        preview.deleteKnownDownloads(root, setOf("Chapter")) { _, _ -> true }
        assertTrue(preview.skippedDocumentFolders)
        assertTrue(preview.found.isEmpty())

        val cleanup = CleanupCounts(isolateDirectories = true)
        cleanup.deleteKnownDownloads(root, setOf("Chapter")) { _, _ -> true }
        assertTrue(cleanup.skippedDocumentFolders)
        assertEquals(0, cleanup.downloads)
        verify(exactly = 0) { document.delete() }
    }

    @Test
    fun countingDeletesNothingAndTheCleanupKeepsWhatWasNotCounted() = runBlocking {
        val chapter = temp.newFolder("One")
        chapter.resolve("001.jpg").writeText("page")
        val archive = temp.newFile("Two.cbz").apply { writeText("archive") }
        val names = setOf("One", "Two.cbz", "Three.cbz")
        val root = requireNotNull(UniFile.fromFile(temp.root))

        val counted = fileCleanup(countOnly = true)
        counted.deleteKnownDownloads(root, names) { _, _ -> true }
        assertEquals(2, counted.downloads)
        assertFalse(counted.incomplete)
        assertTrue(chapter.resolve("001.jpg").exists() && archive.exists())

        // Finished after the reader saw the count
        val later = temp.newFile("Three.cbz").apply { writeText("later") }
        val deleted = fileCleanup(only = counted.found)
        deleted.deleteKnownDownloads(root, names) { _, _ -> true }
        assertEquals(2, deleted.downloads)
        assertFalse(chapter.exists() || archive.exists())
        assertTrue(later.exists())
    }

    @Test
    fun interruptedCleanupPreservesNewChangedAndNewlyProtectedDownloads() = runBlocking {
        repeat(12) { seed ->
            val rng = kotlin.random.Random(seed)
            val dir = temp.newFolder("batch$seed")
            val root = requireNotNull(UniFile.fromFile(dir))
            val files = List(6) { dir.resolve("$it.cbz").apply { writeText("original") } }.shuffled(rng)
            val names = files.map { it.name }.toSet() + "late.cbz"
            val counted = fileCleanup(countOnly = true)
            counted.deleteKnownDownloads(root, names) { _, _ -> true }
            assertEquals(6, counted.downloads)
            val changed = files.take(2)
            val protectedFiles = files.drop(2).take(2)
            val late = dir.resolve("late.cbz")
            val events = listOf<() -> Unit>(
                { late.writeText("new download") },
                { changed.first().appendText("more pages") },
                { changed.last().writeText("different upload") },
            )
            events.shuffled(rng).forEach { it() }
            val cleanup = fileCleanup(only = counted.found)
            cleanup.deleteKnownDownloads(root, names) { name, _ -> name !in protectedFiles.map { it.name } }
            assertEquals("seed=$seed", 2, cleanup.downloads)
            assertTrue("seed=$seed", (changed + protectedFiles + late).all { it.isFile })
            assertTrue(files.takeLast(2).none { it.exists() })
        }
    }

    @Test
    fun aCountedDownloadThatIsProtectedAfterwardsIsKept() = runBlocking {
        val archive = temp.newFile("One.cbz").apply { writeText("archive") }
        val root = requireNotNull(UniFile.fromFile(temp.root))
        val counted = fileCleanup(countOnly = true)
        counted.deleteKnownDownloads(root, setOf("One.cbz")) { _, _ -> true }
        val deleted = fileCleanup(only = counted.found)
        deleted.deleteKnownDownloads(root, setOf("One.cbz"), outsideLibrary = { false }) { _, _ -> true }
        assertEquals(0, deleted.downloads)
        assertTrue(archive.exists())
    }

    @Test
    fun pageAddedAfterConfirmationPreservesEntireChapter() = runBlocking {
        val chapter = temp.newFolder("One")
        val page = chapter.resolve("001.jpg").apply { writeText("page") }
        val root = requireNotNull(UniFile.fromFile(temp.root))
        val counted = fileCleanup(countOnly = true)
        counted.deleteKnownDownloads(root, setOf("One")) { _, _ -> true }
        assertEquals(1, counted.downloads)
        val later = chapter.resolve("002.jpg").apply { writeText("later") }
        val deleted = fileCleanup(only = counted.found)
        deleted.deleteKnownDownloads(root, setOf("One")) { _, _ -> true }
        assertEquals(0, deleted.downloads)
        assertTrue(page.exists() && later.exists())
    }

    @Test
    fun noteAddedDuringEligibilityCheckPreservesEntireChapter() = runBlocking {
        val chapter = temp.newFolder("One")
        val page = chapter.resolve("001.jpg").apply { writeText("page") }
        val metadata = chapter.resolve("ComicInfo.xml").apply { writeText("metadata") }
        val note = chapter.resolve("notes.txt")
        val checking = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val counts = fileCleanup()
        withTimeout(5_000) {
            val cleanup = launch {
                counts.deleteKnownDownloads(requireNotNull(UniFile.fromFile(temp.root)), setOf("One")) { _, _ ->
                    checking.complete(Unit)
                    resume.await()
                    true
                }
            }
            checking.await()
            note.writeText("keep")
            resume.complete(Unit)
            cleanup.join()
        }
        assertEquals(0, counts.downloads)
        assertEquals("keep", note.readText())
        assertEquals("page", page.readText())
        assertEquals("metadata", metadata.readText())
    }

    @Test
    fun sameNameReplacementsWithMatchingSizeAndTimeAreKept() = runBlocking {
        val chapter = temp.newFolder("One")
        val page = chapter.resolve("001.jpg").apply { writeText("old") }
        val archive = temp.newFile("Two.cbz").apply { writeText("old") }
        val metadata = chapter.resolve("ComicInfo.xml").apply { writeText("metadata") }
        val counts = fileCleanup()
        var checks = 0
        counts.deleteKnownDownloads(requireNotNull(UniFile.fromFile(temp.root)), setOf("One", "Two.cbz")) { name, _ ->
            checks++
            yield()
            val target = if (name == "One") page else archive
            val modified = Files.getLastModifiedTime(target.toPath())
            val parentTime = Files.getLastModifiedTime(chapter.toPath())
            // Keep the old inode allocated so the replacement cannot accidentally reuse it.
            Files.move(target.toPath(), temp.root.resolve("saved-$name").toPath())
            target.writeText("new")
            Files.setLastModifiedTime(target.toPath(), modified)
            Files.setLastModifiedTime(chapter.toPath(), parentTime)
            true
        }
        assertEquals(2, checks)
        assertEquals(0, counts.downloads)
        assertEquals("new", archive.readText())
        assertEquals("new", page.readText())
        assertEquals("metadata", metadata.readText())
    }

    @Test
    fun changedMetadataOnSameArchiveIsKept() = runBlocking {
        val archive = temp.newFile("One.cbz").apply { writeText("old") }
        val counts = fileCleanup()
        counts.deleteKnownDownloads(requireNotNull(UniFile.fromFile(temp.root)), setOf("One.cbz")) { _, _ ->
            val changed = FileTime.fromMillis(archive.lastModified() + 10_000)
            archive.writeText("new")
            Files.setLastModifiedTime(archive.toPath(), changed)
            true
        }
        assertEquals(0, counts.downloads)
        assertEquals("new", archive.readText())
    }

    private fun archive(
        filename: String,
        deleted: Boolean,
        document: String = filename,
        modified: Long = 1234L,
    ) = mockk<UniFile> {
        every { name } returns filename
        every { isFile } returns true
        every { uri } returns Uri.parse("content://downloads/document/$document")
        every { lastModified() } returns modified
        every { length() } returns 42L
        every { delete() } returns deleted
    }

    @Test
    fun titleAddedToLibraryDuringFinalDocumentLookupKeepsItsDownload() = runBlocking {
        val first = archive("One.cbz", true)
        var favorite = false
        val folder = mockk<UniFile> {
            every { listFiles() } returns arrayOf(first)
            every { findFile("One.cbz") } answers {
                favorite = true
                first
            }
        }
        val counts = CleanupCounts()
        counts.deleteKnownDownloads(folder, setOf("One.cbz"), outsideLibrary = { !favorite }) { _, _ -> true }
        assertTrue(favorite)
        assertEquals(0, counts.downloads)
        verify(exactly = 0) { first.delete() }
    }

    @Test
    fun changedDocumentIdentityOrTimestampAndUnknownMetadataPreventDeletion() = runBlocking {
        val first = archive("One.cbz", true)
        val second = archive("Two.cbz", true)
        val unknown = archive("Three.cbz", true, modified = 0)
        val replacement = archive("One.cbz", true, document = "replacement")
        val changed = archive("Two.cbz", true, modified = 5678)
        val folder = mockk<UniFile> {
            every { listFiles() } returns arrayOf(first, second, unknown)
            every { findFile("One.cbz") } returns replacement
            every { findFile("Two.cbz") } returns changed
        }
        val counts = CleanupCounts()
        counts.deleteKnownDownloads(folder, setOf("One.cbz", "Two.cbz", "Three.cbz")) { _, _ -> true }
        assertEquals(0, counts.downloads)
        assertFalse(counts.incomplete)
        verify(exactly = 1) { folder.findFile("One.cbz") }
        verify(exactly = 1) { folder.findFile("Two.cbz") }
        verify(exactly = 0) { folder.findFile("Three.cbz") }
        for (file in listOf(first, second, unknown, replacement, changed)) {
            verify(exactly = 0) { file.delete() }
        }
    }

    @Test
    fun staleSuccessAndRefusalAreNotCounted() = runBlocking {
        val stale = archive("One.cbz", true)
        val refused = archive("Two.cbz", false)
        val gone = archive("Three.cbz", true)
        val folder = mockk<UniFile> {
            every { listFiles() } returnsMany listOf(arrayOf(stale, refused, gone), arrayOf(stale, refused))
            every { findFile("One.cbz") } returns stale
            every { findFile("Two.cbz") } returns refused
            every { findFile("Three.cbz") } returns gone
        }
        val counts = CleanupCounts()
        counts.deleteKnownDownloads(folder, setOf("One.cbz", "Two.cbz", "Three.cbz")) { _, _ -> true }
        assertEquals(1, counts.downloads)
        assertTrue(counts.incomplete)
        verify(exactly = 0) { folder.delete() }
    }

    @Test
    fun ambiguousLegacyNamesAreKeptEvenWhenOnlyOneChapterIsEligible() {
        val first = Chapter.create().copy(id = 1, name = "One")
        val protected = first.copy(id = 2, name = "Two", bookmark = true)
        val provider = mockk<DownloadProvider> {
            every { getValidChapterDirNames("One", any(), any()) } returns listOf("One", "Shared")
            every { getValidChapterDirNames("Two", any(), any()) } returns listOf("Two", "Shared")
        }
        assertEquals(setOf("One"), unambiguousDownloadNames(listOf(first, protected), setOf(1L), provider).keys)
    }
}
