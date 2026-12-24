package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveRemovalGuardTest {
    private val guard = DriveRemovalGuard
    private val owner = guard.owner("account", "tablet", SyncSettings())
    private val local = library(2)
    private val removed = library(2, removed = 2)

    private fun library(size: Int, removed: Int = 0, time: Long = 1L) = Backup(
        backupManga = (1..size).map {
            BackupManga(source = 1, url = "/$it", favorite = it > removed, favoriteModifiedAt = time)
        },
    )

    private fun blocked(issue: DriveIssue = DriveIssue.REMOVALS, action: () -> Unit) {
        val result = runCatching(action).exceptionOrNull()
        assertTrue(result is DriveFailure)
        assertEquals(issue, (result as DriveFailure).issue)
    }

    private fun request(): DriveRemovalGuard.Review {
        val session = guard.beginSync(owner)
        blocked { session.check("file", local, removed, removed) }
        return checkNotNull(guard.pending(owner))
    }

    private fun approvedSession(): DriveRemovalGuard.Session {
        assertTrue(guard.approve(owner, request()))
        return guard.beginSync(owner)
    }

    @Test
    fun identicalRetriesAllowReorderingButNextSyncNeedsNewApproval() {
        val session = approvedSession()
        session.check("file", local, removed, removed)
        session.check("file", Backup(local.backupManga.reversed()), removed, removed)
        session.check("file", local, removed, removed)
        assertNull(guard.pending(owner))
        val next = guard.beginSync(owner)
        blocked { next.check("file", local, removed, removed) }
        blocked(DriveIssue.CONFLICT) { session.check("file", local, removed, removed) }
    }

    @Test
    fun approvalIsConsumedEvenIfTheReadFailsBeforeChecking() {
        approvedSession()
        val retry = guard.beginSync(owner)
        blocked { retry.check("file", local, removed, removed) }
    }

    @Test
    fun changedFileOrEventOrDirectionRequiresFreshReview() {
        val file = approvedSession()
        blocked { file.check("replacement", local, removed, removed) }
        val event = approvedSession()
        event.check("file", local, removed, removed)
        blocked { event.check("file", local, removed, library(2, removed = 2, time = 2)) }
        val direction = approvedSession()
        blocked { direction.check("file", removed, local, removed) }
        val review = checkNotNull(guard.pending(owner))
        assertEquals(0, review.here)
        assertEquals(2, review.cloud)
    }

    @Test
    fun staleDialogCannotApproveAnIdenticalReplacementOrApproveTwice() {
        val stale = request()
        val current = request()
        assertEquals(stale, current)
        assertFalse(guard.approve(owner, stale))
        assertTrue(guard.approve(owner, current))
        assertFalse(guard.approve(owner, current))
        assertNull(guard.pending(owner))
        guard.beginSync(owner)
    }

    @Test
    fun accountDeviceAndSettingsChangesCannotReuseTheDialogOrGrant() {
        for (other in listOf(
            guard.owner("other", "tablet", SyncSettings()),
            guard.owner("account", "phone", SyncSettings()),
            guard.owner("account", "tablet", SyncSettings(chapters = false)),
        )) {
            val item = request()
            assertNull(guard.pending(other))
            assertFalse(guard.approve(other, item))
            assertTrue(guard.approve(owner, item))
            val session = guard.beginSync(other)
            blocked { session.check("file", local, removed, removed) }
        }
    }

    @Test
    fun interveningSafeAttemptRetiresGrant() {
        val session = approvedSession()
        session.check("file", local, removed, removed)
        session.check("file", local, local, local)
        blocked { session.check("file", local, removed, removed) }
    }

    @Test
    fun reviewKeepsExistingThresholds() {
        fun review(size: Int, count: Int) =
            guard.review("file", library(size), Backup(emptyList()), library(size, removed = count))?.here
        assertNull(review(25, 4))
        assertEquals(5, review(25, 5))
        assertNull(review(1000, 49))
        assertEquals(50, review(1000, 50))
        assertEquals(1, review(1, 1))
    }
}
