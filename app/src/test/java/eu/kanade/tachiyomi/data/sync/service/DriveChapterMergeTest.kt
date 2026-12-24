package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveChapterMergeTest {
    private fun chapter(
        page: Long = 0,
        read: Boolean = false,
        bookmark: Boolean = false,
        memo: String = "{}",
        version: Long = 4,
        url: String = "/1",
    ) = BackupChapter(
        url = url,
        name = "Chapter",
        read = read,
        lastPageRead = page,
        bookmark = bookmark,
        memo = memo.encodeToByteArray(),
        version = version,
    )

    private fun merge(base: BackupChapter?, local: BackupChapter, remote: BackupChapter) =
        DriveChapterMerge.merge(listOfNotNull(base), listOf(local), listOf(remote)).single()

    @Test
    fun urlUnionExcludesAncestorOnlyAndCopiesOneSidedRows() {
        val local = chapter(url = "/a")
        val remote = chapter(url = "/b")
        val result = DriveChapterMerge.merge(listOf(chapter()), listOf(local), listOf(remote))
        assertEquals(listOf("/a", "/b"), result.map { it.url })
        assertNotSame(local, result.first())
        assertNotSame(remote, result.last())
        assertEquals(4L, result.last().version)
    }

    @Test
    fun bootstrapKeepsCompletionAndIndependentBookmarkEvenAtEqualVersion() {
        val a = chapter(3, bookmark = true)
        val b = chapter(20, read = true)
        val result = merge(null, a, b)
        assertTrue(result.read)
        assertEquals(20L, result.lastPageRead)
        assertTrue(result.bookmark)
        assertEquals(5L, result.version)
        assertEquals(5L, merge(null, result, b).version)
    }

    @Test
    fun earlierRevisitsCannotEraseProgressEvenWhenBothCountersAdvance() {
        val base = chapter(17)
        assertEquals(17L, merge(base, chapter(2, version = 8), chapter(6, version = 7)).lastPageRead)
        val result = merge(base, chapter(23, version = 5), chapter(2, version = 8))
        assertEquals(23L, result.lastPageRead)
        assertEquals(9L, result.version)
    }

    @Test
    fun explicitUnreadDoesNotInheritCompletedPageOrLoseConcurrentBookmark() {
        val base = chapter(30, read = true)
        val reset = chapter()
        val bookmarked = chapter(30, read = true, bookmark = true, version = 6)
        for (result in listOf(merge(base, reset, bookmarked), merge(base, bookmarked, reset))) {
            assertFalse(result.read)
            assertEquals(0L, result.lastPageRead)
            assertTrue(result.bookmark)
            assertEquals(7L, result.version)
        }
        assertEquals(3L, merge(base, chapter(3), chapter(1)).lastPageRead)
    }

    @Test
    fun independentClearsUseMemoContentsAndPreserveNewProgress() {
        val note = """{"1":"note"}"""
        val base = chapter(4, bookmark = true, memo = note)
        val local = chapter(12, memo = note)
        val remote = chapter(4, bookmark = true)
        val result = merge(base, local, remote)
        assertFalse(result.bookmark)
        assertArrayEquals(remote.memo, result.memo)
        assertEquals(12L, result.lastPageRead)
        assertEquals(5L, result.version)
        assertArrayEquals(note.encodeToByteArray(), local.memo)
        assertTrue(remote.bookmark)
        assertEquals(4L, remote.lastPageRead)
    }

    @Test
    fun oneSidedMemoEditSurvivesHigherUnchangedCounterAndDoesNotAliasInput() {
        val base = chapter(memo = """{"1":"old"}""")
        val edit = chapter(memo = """{"1":"new"}""")
        val result = merge(base, chapter(memo = """{"1":"old"}""", version = 9), edit)
        assertArrayEquals(edit.memo, result.memo)
        assertNotSame(edit.memo, result.memo)
        assertEquals(10L, result.version)
    }

    @Test
    fun equalCounterWithSingleWinnerAdvancesOnceAndKeepsMetadata() {
        val base = chapter(2)
        val local = chapter(8).apply {
            name = "Eight"
            scanlator = "Group"
            dateFetch = 11
            dateUpload = 12
            chapterNumber = 8.5F
            sourceOrder = 13
            lastModifiedAt = 14
        }
        val result = merge(base, local, chapter(2))
        assertEquals(5L, result.version)
        assertEquals(4L, local.version)
        assertEquals("Eight", result.name)
        assertEquals("Group", result.scanlator)
        assertEquals(11L, result.dateFetch)
        assertEquals(12L, result.dateUpload)
        assertEquals(8.5F, result.chapterNumber, 0F)
        assertEquals(13L, result.sourceOrder)
        assertEquals(14L, result.lastModifiedAt)
        assertEquals(5L, merge(base, result, result).version)
    }

    private fun assertMemoConflict(base: BackupChapter?, a: BackupChapter, b: BackupChapter) {
        val forward = assertThrows(DriveFailure::class.java) { merge(base, a, b) }
        val reverse = assertThrows(DriveFailure::class.java) { merge(base, b, a) }
        assertEquals(DriveIssue.CONFLICT, forward.issue)
        assertEquals(DriveIssue.CONFLICT, reverse.issue)
    }

    @Test
    fun divergentMemoEditsFailRegardlessOfVersionTimestampOrLength() {
        val a = chapter(memo = """{"1":"A"}""")
        val b = chapter(memo = """{"1":"B"}""")
        assertMemoConflict(chapter(), a, b)
        val newer = chapter(memo = """{"1":"longer"}""", version = 9).apply { lastModifiedAt = 42 }
        assertMemoConflict(chapter(), a, newer)
        assertMemoConflict(chapter(memo = """{"1":"old"}"""), chapter(), newer)
    }

    @Test
    fun bootstrapKeepsOnlyUnambiguousMemoContent() {
        val a = chapter(memo = """{"1":"A"}""")
        assertArrayEquals(a.memo, merge(null, chapter(), a).memo)
        assertArrayEquals(a.memo, merge(null, a, chapter(memo = "")).memo)
        assertMemoConflict(null, a, chapter(memo = """{"1":"B"}"""))
    }

    @Test
    fun identicalConcurrentEditsUseContentEqualityAndCopyBytes() {
        val note = """{"1":"same"}"""
        val a = chapter(memo = note)
        val b = chapter(memo = note)
        val result = merge(chapter(), a, b)
        assertArrayEquals(a.memo, result.memo)
        assertNotSame(a.memo, result.memo)
        assertNotSame(b.memo, result.memo)
        assertEquals(4L, result.version)
    }

    @Test
    fun versionNeverWrapsOrFallsBelowAncestor() {
        assertTrue(merge(chapter(version = 12), chapter(), chapter()).version >= 12L)
        assertEquals(Long.MAX_VALUE, merge(null, chapter(version = Long.MAX_VALUE), chapter(5)).version)
    }
}
