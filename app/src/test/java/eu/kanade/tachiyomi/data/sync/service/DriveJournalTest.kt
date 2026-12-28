package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.sync.models.SyncSettings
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
        imported.notes = "Edited"
        val shared = Backup(listOf(a, BackupManga(1, "/b", "Second"), c))
        val retry = journal.resolve(scope, partial, shared, "\"1\"") { base ->
            assertEquals(listOf("/a", "/b"), base!!.backupManga.map { it.url })
            assertEquals("", base.backupManga.single { it.url == "/b" }.notes)
            assertFalse(base.backupManga.any { it.url == "/c" })
            DriveMerge.merge(base, partial, shared, empty, SyncSettings())
        }
        assertFalse(retry.replay)
        assertEquals("Edited", retry.candidate.backupManga.single { it.url == "/b" }.notes)
        assertTrue(retry.candidate.backupManga.any { it.url == "/c" })
        assertFalse(journal.complete(token))
        assertTrue(journal.complete(retry.token))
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

    private fun bookmarkBook(marked: Boolean, note: String = "") = Backup(
        listOf(
            BackupManga(7, "/book", "Book", favorite = true).apply {
                notes = note
                chapters = listOf(BackupChapter("/chapter", "Chapter", bookmark = marked))
            },
        ),
    )

    @Test
    fun changedHeadPreservesLaterUnbookmarkAndPhoneEditThrough412() {
        val base = bookmarkBook(false)
        val uploaded = bookmarkBook(true)
        val local = bookmarkBook(false)
        assertTrue(journal.complete(journal.prepare(scope, base, null, base)))
        val first = journal.resolve(scope, uploaded, base, "\"1\"") { uploaded }
        fun retry(note: String, revision: String): DriveJournal.Resolution {
            val remote = bookmarkBook(true, note)
            return journal.resolve(scope, local, remote, revision) { parent ->
                DriveMerge.merge(parent, local, remote, empty, SyncSettings(), priorLocal, pendingBookmarks, pendingMarks)
            }.also {
                val row = it.candidate.backupManga.single()
                assertEquals(note, row.notes)
                assertFalse(row.chapters.single().bookmark)
                assertTrue(row.chapters.single().version > 0)
                assertTrue(remote.backupManga.single().chapters.single().bookmark)
            }
        }
        val second = retry("phone", "\"2\"")
        assertFalse(journal.complete(first.token))
        // Crash before PUT, then retry twice, once with unrelated cloud activity.
        val unsent = retry("phone", "\"2\"")
        assertFalse(journal.complete(second.token))
        val newer = retry("phone edit", "\"2b\"")
        assertFalse(journal.complete(unsent.token))
        journal.rejected(newer.token)
        assertTrue(journal.complete(retry("phone again", "\"3\"").token))
        assertFalse(journal.baseline(scope)!!.backupManga.single().chapters.single().bookmark)
    }

    @Test
    fun repeatedInterruptedUploadsUseLatestLocalBookmarkButKeepFirstRecovery() {
        fun marked(data: Backup) = data.backupManga.single().chapters.single().bookmark
        val original = bookmarkBook(false)
        // Exercise rotation with all baseline slots occupied and a retained ancestor.
        repeat(3) { assertTrue(journal.complete(journal.prepare("other-$it", empty, null, empty))) }
        assertTrue(journal.complete(journal.prepare(scope, original, null, original)))
        var attempt = journal.resolve(scope, original, original, "\"1\"") { original }
        // Each upload succeeds, but the process stops before restore/complete.
        // First bookmark locally. Then unbookmark while the phone edits the note.
        for (step in 1..16) {
            val local = bookmarkBook(step % 2 == 1)
            val note = if (step == 1) "" else "phone $step"
            val remote = if (step == 1) attempt.candidate else bookmarkBook(marked(attempt.candidate), note)
            val previousToken = attempt.token
            attempt = journal.resolve(scope, local, remote, "\"${step + 1}\"") { parent ->
                val captured = checkNotNull(priorLocal)
                assertEquals(!marked(local), marked(captured))
                assertEquals("", captured.backupManga.single().notes)
                DriveMerge.merge(parent, local, remote, empty, SyncSettings(), captured)
            }
            assertFalse(attempt.replay)
            assertFalse(journal.complete(previousToken))
            assertEquals(marked(local), marked(attempt.candidate))
            assertEquals(note, attempt.candidate.backupManga.single().notes)
            assertFalse(marked(checkNotNull(journal.recovery())))
            assertFalse(marked(checkNotNull(journal.baseline(scope))))
        }
        assertTrue(journal.complete(attempt.token))
        assertFalse(marked(checkNotNull(journal.baseline(scope))))
        assertEquals(6, folder.root.walkTopDown().count { it.name.endsWith(".pb.gz") })
    }

    @Test
    fun replayCapturesAppliedBookmarkBeforeTheNextLocalReversal() {
        val original = bookmarkBook(false)
        val accepted = bookmarkBook(true)
        assertTrue(journal.complete(journal.prepare(scope, original, null, original)))
        val first = journal.resolve(scope, original, accepted, "\"1\"") { accepted }
        val replay = journal.resolve(scope, accepted, accepted, "\"2\"") { error("expected replay") }
        assertTrue(replay.replay)
        assertEquals(first.token, replay.token)
        val phone = bookmarkBook(true, "phone")
        val next = journal.resolve(scope, original, phone, "\"3\"") { parent ->
            DriveMerge.merge(parent, original, phone, empty, SyncSettings(), priorLocal)
        }
        assertFalse(next.candidate.backupManga.single().chapters.single().bookmark)
        assertEquals("phone", next.candidate.backupManga.single().notes)
        assertFalse(checkNotNull(journal.recovery()).backupManga.single().chapters.single().bookmark)
        assertTrue(journal.complete(next.token))
    }

    @Test
    fun lostDeleteResponseWaitsForLookupBeforeAllowingRecreation() {
        val key = driveScope("account", "tablet", "file", SyncSettings())
        val owner = driveScope("account", "tablet", "", SyncSettings())
        val token = journal.prepare(key, backup("local"), backup("cloud"), backup("pending"))
        var current: String? = key
        val failure = runCatching {
            journal.deleteFile(key) {
                current = null
                throw IOException("lost response")
            }
        }.exceptionOrNull()
        assertEquals("lost response", failure?.message)
        assertConflict { journal.checkCanCreate() }
        journal.reconcileDeletion(owner, current)
        journal.checkCanCreate()
        assertFalse(journal.complete(token))
        assertNull(journal.baseline(key))
        assertEquals(backup("local"), journal.recovery())
        assertEquals(backup("cloud"), journal.remoteRecovery())
    }

    @Test
    fun failedDeleteWithOriginalStillPresentRetainsPendingAndConsumesIntent() {
        val key = driveScope("account", "tablet", "file", SyncSettings())
        val owner = driveScope("account", "tablet", "", SyncSettings())
        val pending = backup("pending")
        val token = journal.prepare(key, empty, null, pending)
        val failure = runCatching { journal.deleteFile(key) { throw IOException("offline") } }.exceptionOrNull()
        assertEquals("offline", failure?.message)
        journal.reconcileDeletion(owner, key)
        // An unrelated later absence cannot consume the same intent a second time.
        journal.reconcileDeletion(owner, null)
        assertConflict { journal.checkCanCreate() }
        val replay = journal.resolve(key, empty, pending, "\"1\"") { error("expected replay") }
        assertTrue(replay.replay)
        assertEquals(token, replay.token)
        assertTrue(journal.complete(token))
    }

    @Test
    fun explicitDeletionReleasesOnlyTheDeletedFileAndNeverPromotesPendingData() {
        val options = SyncSettings()
        val original = driveScope("account", "tablet", "file", options)
        val replacement = driveScope("account", "tablet", "new", options)
        val local = backup("tablet")
        val remote = backup("phone")
        assertTrue(journal.complete(journal.prepare(original, local, null, local)))
        val first = journal.resolve(original, local, remote, "\"1\"") { backup("pending") }
        assertTrue(runCatching { journal.deleteFile(original) { throw IOException("offline") } }.isFailure)
        assertConflict { journal.checkCanCreate() }
        val others = listOf(
            replacement,
            driveScope("other", "tablet", "file", options),
            driveScope("account", "phone", "file", options),
        )
        for (other in others) {
            journal.deleteFile(other) {}
            assertConflict { journal.checkCanCreate() }
        }
        assertConflict { journal.resolve(replacement, local, remote, "\"2\"") { empty } }
        assertEquals(local, journal.baseline(original))
        val changed = options.copy(chapters = !options.chapters)
        journal.deleteFile(driveScope("account", "tablet", "file", changed)) {}
        assertFalse(journal.complete(first.token))
        assertNull(journal.baseline(original))
        assertEquals(local, journal.recovery())
        assertEquals(remote, journal.remoteRecovery())
        journal.checkCanCreate()
        val next = journal.resolve(replacement, local, remote, "\"3\"") { parent ->
            assertNull(parent)
            assertNull(priorLocal)
            remote
        }
        assertTrue(journal.complete(next.token))
    }

    @Test
    fun interruptedDeletionRequiresMatchingIntentAndConfirmedAbsence() {
        fun key(file: String) = driveScope("account", "tablet", file, SyncSettings())
        val original = key("original")
        val owner = key("")
        val token = journal.prepare(original, empty, null, backup("pending"))
        journal.reconcileDeletion(owner, null)
        assertConflict { journal.checkCanCreate() }
        assertTrue(journal.beginDeletion(original))
        journal.reconcileDeletion(owner, original)
        journal.reconcileDeletion(owner, null)
        assertConflict { journal.checkCanCreate() }
        assertTrue(journal.beginDeletion(original))
        journal.reconcileDeletion(driveScope("other", "tablet", "", SyncSettings()), null)
        assertConflict { journal.checkCanCreate() }
        journal.reconcileDeletion(owner, key("replacement"))
        assertFalse(journal.complete(token))
        journal.checkCanCreate()
        journal.prepare(original, empty, null, backup("pending"))
        assertTrue(journal.beginDeletion(original))
        journal.reconcileDeletion(owner, null)
        journal.checkCanCreate()
    }

    @Test
    fun deletingInterruptedFirstFileAllowsFreshCreation() {
        val first = journal.prepare(scope, empty, null, backup("pending"))
        journal.deleteFile(scope) {}
        journal.checkCanCreate()
        val next = journal.prepare("new", empty, null, backup("new"))
        assertFalse(journal.complete(first))
        assertTrue(journal.complete(next))
        assertEquals(backup("new"), journal.baseline("new"))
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
        assertConflict { journal.resolve(scope, empty, backup("different"), "\"1\"") { empty } }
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
            assertEquals(backup("edited"), it)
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
    fun changingSettingsCannotDiscardPendingRecoveryBeforeConfirmedDeletion() {
        val other = "$scope-other"
        journal.resolve(scope, backup("local"), backup("cloud"), "\"1\"") { backup("candidate") }
        assertConflict { journal.resolve(other, backup("local"), backup("candidate"), "\"2\"") { empty } }
        assertConflict { journal.checkCanCreate() }
        journal.deleteFile(scope) {}
        journal.checkCanCreate()
        assertTrue(journal.complete(journal.prepare(other, backup("local"), null, backup("local"))))
    }

    @Test
    fun changedHeadAfterInterruptedUploadMergesBothDevicesOnlyAfterVerification() {
        val base = Backup(listOf(BackupManga(1, "/base", "Base")))
        val local = Backup(base.backupManga + BackupManga(1, "/local", "Local"))
        val remote = Backup(base.backupManga + BackupManga(1, "/remote", "Remote"))
        journal.complete(journal.prepare(scope, base, null, base))
        val first = journal.resolve(scope, local, base, "\"1\"") { local }
        val blocked = runCatching {
            journal.resolve(scope, local, remote, "\"2\"", verify = { throw DriveFailure(DriveIssue.REMOVALS) }) {
                remote
            }
        }
        assertEquals(DriveIssue.REMOVALS, (blocked.exceptionOrNull() as DriveFailure).issue)
        assertEquals("/base", journal.remoteRecovery()!!.backupManga.single().url)
        val retry = journal.resolve(scope, local, remote, "\"2\"") { parent ->
            assertEquals("/base", parent!!.backupManga.single().url)
            DriveMerge.merge(parent, local, remote, empty, SyncSettings())
        }
        assertFalse(retry.replay)
        assertEquals(setOf("/base", "/local", "/remote"), retry.candidate.backupManga.map { it.url }.toSet())
        assertFalse(journal.complete(first.token))
        assertTrue(journal.complete(retry.token))
    }

    @Test
    fun conflictingNotesOnNewHeadKeepTheInterruptedOperationIntact() {
        fun book(note: String) = Backup(listOf(BackupManga(1, "/a", "A").apply { notes = note }))
        val base = book("original")
        val local = book("tablet")
        val remote = book("phone")
        journal.complete(journal.prepare(scope, base, null, base))
        val first = journal.resolve(scope, local, base, "\"1\"") { local }
        val conflict = runCatching {
            journal.resolve(scope, local, remote, "\"2\"") {
                DriveMerge.merge(it, local, remote, empty, SyncSettings())
            }
        }
        assertEquals(DriveIssue.NOTES, (conflict.exceptionOrNull() as DriveFailure).issue)
        assertEquals("original", journal.remoteRecovery()!!.backupManga.single().notes)
        val replay = journal.resolve(scope, local, local, "\"3\"") { error("lost pending candidate") }
        assertEquals(first.token, replay.token)
        assertTrue(replay.replay)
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
    fun settingsChangeKeepsBothInterruptedAttemptsAndRejectsStaleCompletions() {
        val full = driveScope("account", "device", "file", SyncSettings())
        val reduced = driveScope("account", "device", "file", SyncSettings(history = false))
        val shared = backup("shared")
        val first = journal.resolve(full, backup("first"), shared, "\"1\"") { backup("candidate") }
        assertConflict {
            journal.resolve(driveScope("other", "device", "file", SyncSettings()), empty, shared, "\"2\"") { empty }
        }
        val second = journal.resolve(reduced, backup("second"), shared, "\"2\"") {
            assertNull(it)
            backup("second candidate")
        }
        assertFalse(journal.complete(first.token))
        assertEquals(backup("second"), journal.recovery())
        val retry = journal.resolve(full, backup("first"), shared, "\"3\"") { backup("third") }
        assertEquals(backup("first"), journal.recovery())
        assertFalse(journal.complete(second.token))
        assertTrue(journal.complete(retry.token))
        assertEquals(backup("second"), journal.recovery())
        val finish = journal.resolve(reduced, backup("second"), shared, "\"4\"") { backup("fourth") }
        assertTrue(journal.complete(finish.token))
        assertEquals(backup("third"), journal.baseline(full))
        assertEquals(backup("fourth"), journal.baseline(reduced))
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
