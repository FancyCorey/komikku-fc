package eu.kanade.tachiyomi.data.sync.service

import android.content.Context
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupHistory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.models.BackupTracking
import eu.kanade.tachiyomi.data.backup.models.IntPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import eu.kanade.tachiyomi.data.sync.driveChanges
import eu.kanade.tachiyomi.data.sync.sameDriveState
import exh.util.FakePreferenceStore
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tachiyomi.domain.library.service.LibraryPreferences

class DriveOfflineDevicesTest {
    @get:Rule val folder = TemporaryFolder()

    private val sync = object : SyncService(mockk<Context>(), Json, SyncPreferences(FakePreferenceStore())) {
        override suspend fun doSync(syncData: SyncData, tasteProfile: Boolean): SyncResult = error("No network")
    }

    private fun merge(base: Backup?, local: Backup, remote: Backup, config: SyncSettings = SyncSettings()): Backup =
        DriveMerge.merge(base, local, remote, sync.driveSections(local, remote, false), config)

    private fun wire(data: Backup): Backup =
        ProtoBuf.decodeFromByteArray(Backup.serializer(), ProtoBuf.encodeToByteArray(Backup.serializer(), data))

    private fun entry(n: Int, at: Long = 100L, favorite: Boolean = true) =
        BackupManga(1L, "/$n", "Title $n", favorite = favorite, favoriteModifiedAt = at)

    @Test
    fun sameBindingRestartWinsAgainstTheCompletedBaseline() {
        val completed = trackedManga(10F, 2)
        for (chapter in listOf(0F, 1F)) {
            val restarted = trackedManga(chapter, 3, startDate = 0)
            val newShared = mergeTracker(completed, restarted, wire(completed))
            val track = newShared.backupManga.single().tracking.single()

            assertEquals(chapter, track.lastChapterRead, 0F)
            assertEquals(3, track.status)
            assertEquals(100L, track.startedReadingDate)
            assertEquals(
                chapter,
                mergeTracker(completed, restarted, wire(newShared)).backupManga.single().tracking.single().lastChapterRead,
                0F,
            )
        }
    }

    @Test
    fun stalePeerCannotReplaceASharedRestartAndCanRetryAfterTrackerRefresh() {
        val stale = trackedManga(10F, 2)
        val restarted = trackedManga(0F, 3)
        for (baseline in listOf(null, stale, restarted)) {
            val conflict = assertThrows(DriveFailure::class.java) { mergeTracker(baseline, stale, restarted) }
            assertEquals(DriveIssue.TRACKER, conflict.issue)
        }
        val refreshed = trackedManga(2F, 3)
        val afterRefresh = mergeTracker(stale, refreshed, restarted)
        assertEquals(2F, afterRefresh.backupManga.single().tracking.single().lastChapterRead, 0F)
        assertEquals(emptyList<BackupManga>(), driveChanges(refreshed, afterRefresh, SyncSettings()).first)
    }

    @Test
    fun sameBindingAdvancesNormallyAndAnotherBindingConflicts() {
        val initial = trackedManga(0F, 3)
        val forward = trackedManga(4F, 3)
        val result = mergeTracker(initial, initial, forward)
        assertEquals(4F, result.backupManga.single().tracking.single().lastChapterRead, 0F)
        assertEquals(1, driveChanges(initial, result, SyncSettings()).first.size)

        val differentBinding = trackedManga(10F, 2, libraryId = 9)
        val conflict = assertThrows(DriveFailure::class.java) { mergeTracker(initial, initial, differentBinding) }
        assertEquals(DriveIssue.TRACKER, conflict.issue)
    }

    private fun mergeTracker(base: Backup?, local: Backup, remote: Backup): Backup =
        DriveMerge.merge(
            base,
            local,
            remote,
            sync.driveSections(local, remote, false),
            SyncSettings(),
            restartStatus = { trackerId, status, completed -> trackerId == 2L && status == 3L && completed == 2L },
        )

    private fun trackedManga(chapter: Float, status: Int, startDate: Long = 100, libraryId: Long = 5) =
        Backup(
            listOf(
                entry(1).apply {
                    tracking = listOf(
                        BackupTracking(
                            syncId = 2,
                            libraryId = libraryId,
                            mediaId = 4,
                            lastChapterRead = chapter,
                            status = status,
                            startedReadingDate = startDate,
                        ),
                    )
                },
            ),
        )

    @Test
    fun identicalNumbersReferToDifferentCategoryNames() {
        val key = LibraryPreferences.DEFAULT_CATEGORY_PREF_KEY
        val prefs = listOf(BackupPreference(key, IntPreferenceValue(1)))
        val local = Backup(emptyList(), backupCategories = listOf(BackupCategory("Later", 1, 1)), backupPreferences = prefs)
        val remote = Backup(emptyList(), backupCategories = listOf(BackupCategory("Now", 1, 1)))
        val both = merge(null, local, remote)
        val target = both.backupCategories.single { it.name == "Later" }
        assertTrue(target.id != 1L)
        assertEquals(IntPreferenceValue(target.id.toInt()), both.backupPreferences.single().value)
        assertEquals(prefs, DrivePreferences.translate(both.backupPreferences, both.backupCategories, local.backupCategories))
        val setKey = LibraryPreferences.categoryPreferenceKeys.first { it != key }
        val subset = BackupPreference(setKey, StringSetPreferenceValue(setOf("1")))
        assertTrue(DrivePreferences.applied(subset.copy(value = StringSetPreferenceValue(setOf("1", "2"))), subset))
        assertFalse(DrivePreferences.applied(null, subset))
    }

    @Test
    fun missingSourcePreferencesSurviveAndHistoryWaitsForLocalChapter() {
        val source = BackupSourcePreferences("source_456", listOf(BackupPreference("x", IntPreferenceValue(1))))
        val shared = Backup(listOf(entry(1).apply { history = listOf(BackupHistory("/1", 99L)) }), backupSourcePreferences = listOf(source))
        val local = Backup(listOf(entry(1)))
        val options = SyncSettings(chapters = false)
        val result = merge(shared, local, shared, options)
        assertEquals(listOf(source), result.backupSourcePreferences)
        assertEquals(99L, result.backupManga.single().history.single().lastRead)
        assertTrue(sameDriveState(local, result, options))
        local.backupManga.single().chapters = listOf(BackupChapter("/1", "Chapter"))
        assertFalse(sameDriveState(local, result, options))
    }

    @Test
    fun renamedCategoryStaysGoneOnThisDeviceAndPreservesOtherDeviceMembership() {
        val base = Backup(listOf(entry(1).apply { categories = listOf(1L) }), backupCategories = listOf(BackupCategory("Old", 1, 1)))
        val local = base.copy(backupCategories = listOf(BackupCategory("Renamed", 1, 1)))
        val shared = merge(base, local, wire(base))
        assertEquals(2, shared.backupManga.single().categories.size)
        val applied = DriveMerge.forDevice(shared, setOf("Old"), local)
        assertEquals("Renamed", applied.backupCategories.single().name)
        assertEquals(listOf(applied.backupCategories.single().order), applied.backupManga.single().categories)
        assertEquals(2, shared.backupManga.single().categories.size)
        val repeat = merge(shared, local, shared)
        assertEquals(2, repeat.backupManga.single().categories.size)
    }

    @Test
    fun tabletReturnsAfterNinetyDaysAndDoesNotResurrectRemovedBooks() {
        val then = 100L
        val now = then + 90 * 86400
        val base = Backup((1..500).map { entry(it) })
        val tablet = wire(base)
        tablet.backupManga.first().version = 999
        tablet.backupManga.last().chapters = listOf(BackupChapter("42", "42", read = true, bookmark = true))
        val phone = Backup((1..580).map { entry(it, if (it <= 120 || it > 500) now else then, it > 120) })
        phone.backupManga[499].chapters = (1..105).map { BackupChapter("$it", "$it", read = true) }
        val journal = DriveJournal(folder.root)
        journal.complete(journal.prepare("tablet", base, null, base))
        val updated = wire(merge(journal.baseline("tablet"), tablet, wire(phone)))
        assertEquals(460, updated.backupManga.count { it.favorite })
        assertEquals(120, driveChanges(tablet, updated, SyncSettings()).second.size)
        val chapters = updated.backupManga.single { it.url == "/500" }.chapters
        assertEquals(105, chapters.count { it.read })
        assertTrue(chapters.single { it.url == "42" }.bookmark)
        assertNotNull(DriveRemovalGuard.review("tablet", tablet, phone, updated))
        val pending = journal.prepare("tablet", tablet, phone, updated)
        assertEquals(500, journal.baseline("tablet")!!.backupManga.size)
        assertEquals(500, journal.recovery()!!.backupManga.size)
        journal.complete(pending)
        val next = merge(journal.baseline("tablet"), updated, wire(updated))
        assertEquals(460, next.backupManga.count { it.favorite })
        assertTrue(driveChanges(updated, next, SyncSettings()).first.isEmpty())
        assertEquals(500, tablet.backupManga.size)
        assertTrue(tablet.backupManga.first().favorite)
    }

    @Test
    fun populatedFirstSyncMergesBothDirectionsAndDisabledSectionsSurvive() {
        val left = Backup(listOf(entry(1)))
        val right = Backup(listOf(entry(2)))
        val both = merge(null, left, right)
        assertEquals(setOf("/1", "/2"), both.backupManga.map { it.url }.toSet())
        assertEquals("/2", driveChanges(left, both, SyncSettings()).first.single().url)
        val disabled = SyncSettings(libraryEntries = false)
        assertEquals("/2", merge(null, left, right, disabled).backupManga.single().url)
        assertTrue(driveChanges(left, right, disabled).first.isEmpty())
        assertNull(DriveRemovalGuard.review("tablet", left, right, both))
    }

    @Test
    fun settingsOnlyChangesAndIndependentCategoryMembership() {
        fun prefs(x: Int, y: Int) = listOf(BackupPreference("x", IntPreferenceValue(x)), BackupPreference("y", IntPreferenceValue(y)))
        val base = Backup(emptyList(), backupPreferences = prefs(1, 1))
        val result = merge(base, base.copy(backupPreferences = prefs(2, 1)), base.copy(backupPreferences = prefs(1, 3)))
        assertEquals(prefs(2, 3), result.backupPreferences)
        val old = Backup(listOf(entry(1).apply { categories = listOf(0L) }), backupCategories = listOf(BackupCategory("A")))
        val left = Backup(listOf(entry(1)), backupCategories = old.backupCategories)
        val right = Backup(
            listOf(entry(1).apply { categories = listOf(0L, 1L) }),
            backupCategories = listOf(BackupCategory("B"), BackupCategory("A", 1L)),
        )
        val merged = merge(old, left, right)
        assertEquals(listOf(0L), merged.backupManga.single().categories)
        assertEquals("B", merged.backupCategories.single { it.order == 0L }.name)
        assertEquals(1, driveChanges(left, merged, SyncSettings()).first.size)
    }

    @Test
    fun localNoteAndRemoteProgressSurviveTogetherAndPartialRestoreIsDetected() {
        val base = Backup(listOf(entry(1)))
        val local = wire(base).apply { backupManga.single().notes = "remember this" }
        val remote = wire(base).apply {
            backupManga.single().version = 5
            backupManga.single().chapters = listOf(BackupChapter("/c", "Chapter", lastPageRead = 8))
        }
        val accepted = merge(base, local, remote)
        assertEquals("remember this", accepted.backupManga.single().notes)
        assertEquals(8L, accepted.backupManga.single().chapters.single().lastPageRead)
        assertFalse(sameDriveState(local, accepted, SyncSettings()))
        assertFalse(sameDriveState(remote, accepted, SyncSettings()))
        assertTrue(sameDriveState(wire(accepted), accepted, SyncSettings()))
        assertEquals("", remote.backupManga.single().notes)
    }

    @Test
    fun firstSyncResolvesTiedDisplayFlagsAndVerifiesEachBeforeCompletion() {
        val settings = SyncSettings()
        val tablet = Backup(listOf(entry(1).apply { version = 7L }))
        val phone = wire(tablet).apply {
            backupManga.single().viewer_flags = 2
            backupManga.single().chapterFlags = 512
        }
        val accepted = wire(merge(null, tablet, phone))
        val row = accepted.backupManga.single()
        assertEquals(8L, row.version)
        assertEquals(2, row.viewer_flags)
        assertEquals(512, row.chapterFlags)
        assertEquals(1, driveChanges(tablet, accepted, settings).first.size)
        val staleMode = wire(accepted).apply { backupManga.single().viewer_flags = 1 }
        val staleSort = wire(accepted).apply { backupManga.single().chapterFlags = 256 }
        assertFalse(sameDriveState(staleMode, accepted, settings))
        assertFalse(sameDriveState(staleSort, accepted, settings))
        val legacy = wire(accepted).apply {
            backupManga.single().viewer_flags = null
            backupManga.single().viewer = 2
        }
        assertTrue(sameDriveState(legacy, accepted, settings))
        assertTrue(driveChanges(legacy, accepted, settings).first.isEmpty())
        assertEquals(8L, merge(null, legacy, accepted).backupManga.single().version)
    }

    @Test
    fun differentDisplayChoicesOnEachDeviceDoNotStopSync() {
        val base = Backup(listOf(entry(1)))
        val tablet = wire(base).apply {
            backupManga.single().viewer_flags = 1
            backupManga.single().chapterFlags = 256
        }
        val phone = wire(base).apply {
            backupManga.single().viewer_flags = 2
            backupManga.single().chapterFlags = 512
        }
        val accepted = wire(merge(base, tablet, phone))
        val row = accepted.backupManga.single()
        assertEquals(2, row.viewer_flags)
        assertEquals(512, row.chapterFlags)
        assertTrue(row.version > tablet.backupManga.single().version)
        assertEquals(1, driveChanges(tablet, accepted, SyncSettings()).first.size)
        val next = merge(accepted, wire(accepted), accepted)
        assertTrue(driveChanges(accepted, next, SyncSettings()).first.isEmpty())
        assertEquals(1, tablet.backupManga.single().viewer_flags)
    }

    @Test
    fun differentNotesEditedOnEachDevicePauseWithTheNotesMessage() {
        fun noted(text: String) = Backup(listOf(entry(1).apply { notes = text }))
        val failure = runCatching { merge(noted("old"), noted("tablet"), noted("phone")) }.exceptionOrNull()
        assertEquals(DriveIssue.NOTES, (failure as DriveFailure).issue)
        assertEquals("same", merge(noted("old"), noted("same"), noted("same")).backupManga.single().notes)
        assertEquals("", merge(noted("old"), noted(""), noted("old")).backupManga.single().notes)
    }

    @Test
    fun rejectedUploadCannotLeakIntoRetry() = runTest {
        val local = Backup(listOf(entry(1)))
        val cloud = listOf(Backup(listOf(entry(2))), Backup(listOf(entry(3))))
        var reads = 0
        var writes = 0
        val result = sync.transferDriveSnapshot(
            SyncData("tablet", local),
            false,
            read = { DriveSnapshot("same", SyncRemoteSnapshot(cloud[reads++], false, null)) },
            resolve = { merge(null, local, it.remote.backup) },
            write = { _, _ ->
                if (writes++ == 0) {
                    throw com.google.api.client.http.HttpResponseException.Builder(
                        412,
                        "stale",
                        com.google.api.client.http.HttpHeaders(),
                    ).build()
                }
            },
        )
        assertEquals(2, reads)
        assertEquals(2, writes)
        assertEquals(setOf("/1", "/3"), result.backup.backupManga.map { it.url }.toSet())
        assertFalse(result.backup.backupManga.any { it.url == "/2" })
        assertTrue(result.restoreOrdinary)
    }

    @Test
    fun unchangedLegacyRemoteCannotUndoLocalReadingMode() {
        val base = Backup(
            listOf(
                entry(1).apply {
                    viewer_flags = 1
                    version = 7L
                },
            ),
        )
        val local = wire(base).apply {
            backupManga.single().viewer_flags = 2
        }
        val legacy = wire(base).apply {
            backupManga.single().viewer_flags = null
            backupManga.single().viewer = 1
        }

        val accepted = wire(merge(base, local, legacy))
        val row = accepted.backupManga.single()
        assertEquals(2, row.viewer_flags)
        assertEquals(8L, row.version)

        val replay = merge(accepted, wire(accepted), accepted)
        assertEquals(8L, replay.backupManga.single().version)
        assertTrue(sameDriveState(accepted, replay, SyncSettings()))
    }
}
