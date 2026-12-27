package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupMangaTaste
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class DriveJournalTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val journal get() = DriveJournal(folder.root)
    private val scope = "private-account@example.test/device/file/settings"
    private val empty = Backup(emptyList())

    private fun backup(title: String) = empty.copy(
        backupMangaTastes = listOf(BackupMangaTaste(source = 7, url = "/test", title = title, rating = 2)),
    )

    @Test
    fun onlyExactCompletionPromotesAcrossReopen() {
        assertNull(journal.baseline(scope))
        assertNull(journal.recovery())
        assertNull(journal.remoteRecovery())
        assertFalse(journal.complete("unknown"))
        val merged = backup("merged")
        val token = journal.prepare(scope, empty, null, merged)
        merged.backupMangaTastes = emptyList()
        assertFalse(journal.complete(""))
        assertFalse(journal.complete("$token "))
        assertNull(journal.baseline(scope))
        assertEquals(empty, journal.recovery())
        assertTrue(journal.complete(token))
        assertFalse(journal.complete(token))
        assertEquals(backup("merged"), journal.baseline(scope))
        assertEquals(empty, journal.recovery())
    }

    @Test
    fun rejectedWriteKeepsOriginalLocalAndLatestRemoteAcrossReopen() {
        journal.complete(journal.prepare(scope, empty, null, backup("base")))
        val first = journal.resolve(scope, backup("original"), backup("remote"), "\"1\"") { backup("first") }
        journal.rejected(first.token)
        assertFalse(journal.complete(first.token))
        val retry = journal.resolve(scope, backup("partial"), backup("new remote"), "\"2\"") {
            assertEquals(backup("base"), it)
            backup("second")
        }
        assertNotEquals(first.token, retry.token)
        assertFalse(journal.complete(first.token))
        assertEquals(backup("base"), journal.baseline(scope))
        assertEquals(backup("original"), journal.recovery())
        assertEquals(backup("new remote"), journal.remoteRecovery())
        assertTrue(journal.complete(retry.token))
        assertEquals(backup("new remote"), journal.remoteRecovery())
        assertEquals(backup("second"), journal.baseline(scope))
        assertEquals(backup("original"), journal.recovery())
        journal.prepare(scope, backup("next local"), null, empty)
        assertEquals(backup("next local"), journal.recovery())
        assertNull(journal.remoteRecovery())
    }

    @Test
    fun failedFirstCreateCanRetryAndAcceptedPartialImportCanFinish() {
        journal.checkCanCreate()
        journal.checkCanCreate()
        val a = BackupManga(1, "/a", "First")
        val b = BackupManga(1, "/b", "Second")
        val c = BackupManga(1, "/c", "Third")
        val before = Backup(listOf(a))
        val accepted = Backup(listOf(a, b, c))
        val token = journal.prepare(scope, before, null, accepted)
        assertConflict { journal.checkCanCreate() }
        val imported = b.snapshotRow().apply { lastModifiedAt = 1234567L }
        val partial = Backup(listOf(a, imported))
        val replay = journal.resolve(scope, partial, accepted, "\"1\"") { error("unexpected write") }
        assertTrue(replay.replay)
        assertTrue(journal.complete(token))
        journal.checkCanCreate()
    }

    @Test
    fun interruptedCreationReplaysOnlyWithReturnedIdentity() {
        val first = journal.prepare(scope, empty, null, empty)
        assertConflict { journal.prepare("other", empty, null, empty) }
        val replay = journal.resolve(scope, empty, empty, "\"1\"") { error("unexpected merge") }
        assertTrue(replay.replay)
        assertEquals(first, replay.token)
        assertTrue(journal.complete(replay.token))
        assertNull(journal.remoteRecovery())
    }

    private fun assertConflict(block: () -> Unit) {
        val error = runCatching(block).exceptionOrNull()
        assertEquals(DriveIssue.CONFLICT, (error as DriveFailure).issue)
    }

    @Test
    fun interruptedUploadRebasesLaterUnbookmarkAndKeepsParentOn412() {
        fun library(name: String, marked: Boolean) = Backup(
            backupManga = listOf(
                BackupManga(7, "/book", "Book", favorite = true).apply {
                    chapters = listOf(BackupChapter("/chapter", "Chapter", bookmark = marked))
                },
            ),
            backupCategories = listOf(BackupCategory(name, 1)),
        )
        fun chapter(data: Backup) = data.backupManga.single().chapters.single()
        val base = library("Completed", false)
        val uploaded = library("Pending", true)
        val edited = library("Pending", false)
        journal.complete(journal.prepare(scope, base, null, base))
        val first = journal.resolve(scope, uploaded, base, "\"1\"") { uploaded }
        // The server accepted this device's capture. The process stopped before complete().
        val next = journal.resolve(scope, edited, uploaded, "\"2\"") { parent ->
            val resolved = DriveChapterMerge.merge(
                listOf(chapter(checkNotNull(parent))),
                listOf(chapter(edited)),
                listOf(chapter(uploaded)),
            )
            assertFalse(resolved.single().bookmark)
            edited
        }
        assertFalse(next.replay)
        assertEquals(setOf("Completed"), next.completedCategoryNames)
        assertFalse(journal.complete(first.token))
        assertFalse(chapter(checkNotNull(journal.baseline(scope))).bookmark)
        journal.rejected(next.token)
        val fresh = library("Concurrent", true)
        val last = journal.resolve(scope, edited, fresh, "\"3\"") { parent ->
            assertTrue(chapter(checkNotNull(parent)).bookmark)
            edited
        }
        assertEquals(setOf("Completed"), last.completedCategoryNames)
        assertEquals("Concurrent", journal.remoteRecovery()!!.backupCategories.single().name)
        assertTrue(journal.complete(last.token))
        assertFalse(chapter(checkNotNull(journal.baseline(scope))).bookmark)
    }

    @Test
    fun pendingImportsAreNeverTreatedAsLocalDeletions() {
        val candidate = backup("import")
        val original = backup("before")
        val attempt = journal.resolve(scope, empty, original, "\"1\"") { candidate }
        assertNull(journal.baseline(scope))
        assertEquals(empty, journal.recovery())
        assertEquals(original, journal.remoteRecovery())
        var verified = false
        val replay = journal.resolve(scope, empty, candidate, "\"2\"", verify = {
            verified = true
            assertEquals(candidate, it)
        }) { error("would infer deletion") }
        assertTrue(verified)
        assertTrue(replay.replay)
        assertEquals(attempt.token, replay.token)
        assertEquals(original, journal.remoteRecovery())
        assertTrue(journal.complete(replay.token))
        assertEquals(candidate, journal.baseline(scope))
    }

    @Test
    fun libraryEditedAfterAnInterruptedSyncMergesFromTheCaptureBeforeIt() {
        val before = backup("before")
        val candidate = backup("candidate")
        val first = journal.resolve(scope, before, backup("cloud"), "\"1\"") { candidate }
        val second = journal.resolve(scope, backup("edited"), candidate, "\"2\"") {
            assertEquals(before, it)
            backup("second")
        }
        assertFalse(second.replay)
        assertFalse(journal.complete(first.token))
        // Interrupted again, then edited again.
        val third = journal.resolve(scope, backup("edited twice"), backup("second"), "\"3\"") {
            assertEquals(before, it)
            backup("third")
        }
        assertEquals(before, journal.recovery())
        assertTrue(journal.complete(third.token))
        assertEquals(backup("third"), journal.baseline(scope))
    }

    @Test
    fun driveChangedAfterAnInterruptedSyncMergesFromTheLastCompletedOne() {
        journal.complete(journal.prepare(scope, empty, null, backup("base")))
        journal.resolve(scope, backup("local"), backup("cloud"), "\"1\"") { backup("candidate") }
        val next = journal.resolve(scope, backup("local"), backup("other device"), "\"2\"") {
            assertEquals(backup("base"), it)
            backup("merged")
        }
        assertEquals(backup("local"), journal.recovery())
        assertTrue(journal.complete(next.token))
        assertEquals(backup("merged"), journal.baseline(scope))
    }

    @Test
    fun changedSettingsAndDeletedDriveFileDoNotStayBlockedByAnInterruptedSync() {
        val other = "$scope-other"
        val stale = journal.resolve(scope, backup("local"), backup("cloud"), "\"1\"") { backup("candidate") }
        val next = journal.resolve(other, backup("local"), backup("candidate"), "\"2\"") {
            assertNull(it)
            backup("merged")
        }
        assertFalse(journal.complete(stale.token))
        assertTrue(journal.complete(next.token))
        assertNull(journal.baseline(scope))

        journal.resolve(other, backup("local"), backup("merged"), "\"3\"") { backup("unfinished") }
        journal.checkCanCreate()
        assertTrue(journal.complete(journal.prepare("new file", backup("local"), null, backup("local"))))
    }

    @Test
    fun unchangedStrongRevisionAndBodyAllowRetryOfUnsentCandidate() {
        val before = backup("old cloud")
        val first = journal.resolve(scope, empty, before, "\"etag\"") { backup("never sent") }
        val second = journal.resolve(scope, backup("new local"), before, "\"etag\"") {
            assertNull(it)
            backup("retry")
        }
        assertFalse(second.replay)
        assertFalse(journal.complete(first.token))
        assertTrue(journal.complete(second.token))
        assertEquals(backup("retry"), journal.baseline(scope))
    }

    @Test
    fun failedRecoveryCheckPreservesBothHistoriesAndDoesNotPublishANewToken() {
        val original = backup("original")
        val remote = backup("remote")
        val pending = backup("pending")
        val attempt = journal.resolve(scope, original, remote, "\"1\"") { pending }
        val blocked = runCatching {
            journal.resolve(scope, original, pending, "\"2\"", verify = {
                throw DriveFailure(DriveIssue.REMOVALS)
            }) { error("unexpected merge") }
        }
        assertEquals(DriveIssue.REMOVALS, (blocked.exceptionOrNull() as DriveFailure).issue)
        assertEquals(original, journal.recovery())
        assertEquals(remote, journal.remoteRecovery())
        assertNull(journal.baseline(scope))
        val replay = journal.resolve(scope, original, pending, "\"2\"") { error("unexpected merge") }
        assertEquals(attempt.token, replay.token)
    }

    @Test
    fun discardedSnapshotsAndAbandonedWritesAreReclaimedWithoutTouchingOtherFiles() {
        val first = journal.prepare(scope, backup("old local"), backup("old remote"), backup("old base"))
        assertTrue(journal.complete(first))
        val dir = File(folder.root, "drive-journal-v1")
        val unrelated = listOf(File(folder.root, "1.pb.gz"), File(dir, "11.pb.gz"), File(dir, "notes"))
        unrelated.forEach { it.writeText("keep") }
        val abandoned = File(dir, "10.pb.gz")
        val temp = File(dir, "writing.tmp")
        abandoned.writeText("abandoned")
        temp.writeText("partial")
        assertEquals(backup("old base"), journal.baseline(scope))
        assertFalse(abandoned.exists())
        assertFalse(temp.exists())

        val discarded = journal.prepare(scope, backup("local"), backup("remote"), backup("discarded"))
        journal.rejected(discarded)
        val token = journal.resolve(scope, empty, backup("remote"), "\"2\"") { backup("current") }.token
        assertTrue(journal.complete(token))
        val slots = dir.listFiles().orEmpty().filter { it.name.endsWith(".pb.gz") && it !in unrelated }
        assertEquals(3, slots.size)
        slots.forEach { slot ->
            val contents = GZIPInputStream(slot.inputStream()).use { it.readBytes().toString(Charsets.ISO_8859_1) }
            assertFalse(contents.contains("old "))
            assertFalse(contents.contains("discarded"))
        }
        assertEquals(backup("current"), journal.baseline(scope))
        assertEquals(backup("local"), journal.recovery())
        assertEquals(backup("remote"), journal.remoteRecovery())
        unrelated.forEach { assertEquals("keep", it.readText()) }
    }

    @Test
    fun scopesAreIsolatedAndRawScopeIsNeverStored() {
        val other = scope + "-other"
        journal.complete(journal.prepare(scope, empty, null, backup("a")))
        val stale = journal.prepare(scope, empty, null, backup("stale"))
        assertConflict { journal.prepare(other, backup("local b"), null, backup("b")) }
        assertTrue(journal.complete(stale))
        val current = journal.prepare(other, backup("local b"), null, backup("b"))
        assertFalse(journal.complete(stale))
        assertNull(journal.baseline(other))
        journal.complete(current)
        assertEquals(backup("stale"), journal.baseline(scope))
        assertEquals(backup("b"), journal.baseline(other))
        assertEquals(backup("local b"), journal.recovery())
        for (file in folder.root.walkTopDown()) {
            assertFalse(file.name.contains("private-account"))
            if (file.isFile && file.extension == "gz") {
                val bytes = GZIPInputStream(file.inputStream()).use { it.readBytes() }
                assertFalse(bytes.toString(Charsets.ISO_8859_1).contains("private-account"))
            }
        }
    }

    @Test
    fun failedPublicationLeavesPriorOperationUsable() {
        val token = journal.resolve(scope, backup("original"), empty, "\"1\"") { backup("first") }.token
        val blocked = File(folder.root, "drive-journal-v1/writing.tmp")
        assertTrue(blocked.mkdir())
        val failure = runCatching { journal.resolve(scope, empty, empty, "\"1\"") { backup("replacement") } }
        assertTrue(failure.exceptionOrNull() is IOException)
        assertTrue(blocked.delete())
        journal.complete(token)
        assertEquals(backup("first"), journal.baseline(scope))
        assertEquals(backup("original"), journal.recovery())
    }

    @Test
    fun corruptPendingSnapshotCannotReplaceBaseline() {
        journal.complete(journal.prepare(scope, empty, null, backup("base")))
        val token = journal.prepare(scope, backup("original"), null, backup("candidate"))
        val candidate = folder.root.walkTopDown().single { file ->
            file.name.endsWith(".pb.gz") && GZIPInputStream(file.inputStream()).use {
                it.readBytes().toString(Charsets.ISO_8859_1).contains("candidate")
            }
        }
        candidate.writeBytes(byteArrayOf(1, 2))
        assertTrue(runCatching { journal.complete(token) }.exceptionOrNull() is IOException)
        assertEquals(backup("base"), journal.baseline(scope))
        assertEquals(backup("original"), journal.recovery())
    }

    @Test
    fun oversizedInflatedIndexFailsClosed() {
        journal.prepare(scope, empty, null, empty)
        val index = File(folder.root, "drive-journal-v1/index.gz")
        GZIPOutputStream(index.outputStream()).use { it.write(ByteArray(4097)) }
        assertTrue(runCatching { journal.baseline(scope) }.exceptionOrNull() is IOException)
        assertTrue(runCatching { journal.prepare(scope, empty, null, empty) }.exceptionOrNull() is IOException)
    }

    @Test
    fun repeatedScopesBoundStorageAndRetainRecentBaselines() {
        repeat(12) { i ->
            journal.complete(journal.prepare("scope-$i", empty, backup("remote"), backup("$i")))
        }
        assertNull(journal.baseline("scope-0"))
        for (i in 8..11) assertEquals(backup("$i"), journal.baseline("scope-$i"))
        assertEquals(6, folder.root.walkTopDown().count { it.name.endsWith(".pb.gz") })
    }
}
