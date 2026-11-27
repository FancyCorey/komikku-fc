package eu.kanade.tachiyomi.data.sync.service

import android.content.Context
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.create.creators.PreferenceBackupCreator
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceGroupPrimary
import eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceMangaLink
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWork
import eu.kanade.tachiyomi.data.backup.models.BackupMangaTaste
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSavedFocusMode
import eu.kanade.tachiyomi.data.backup.models.BackupSeenMangaKey
import eu.kanade.tachiyomi.data.backup.models.BooleanPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.restore.restorers.AlternateSourceBridgeBackupPolicy
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import eu.kanade.tachiyomi.data.sync.SyncBackupPolicy
import exh.util.FakePreferenceStore
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tachiyomi.domain.taste.model.bridge
import tachiyomi.domain.taste.model.bridgeMapping

class SyncConsentTransferTest {
    @Test
    fun `consent defaults off persists locally and is excluded from app backup and restore`() = runTest {
        val store = FakePreferenceStore()
        val preferences = SyncPreferences(store)
        assertFalse(preferences.getSyncSettings().tasteProfile)
        assertTrue(preferences.getSyncSettings().tracking)
        preferences.setSyncSettings(preferences.getSyncSettings().copy(tasteProfile = true))
        assertTrue(SyncPreferences(store).getSyncSettings().tasteProfile)
        val key = SyncPreferences.TASTE_PROFILE_SYNC_KEY
        val appBackup = PreferenceBackupCreator(mockk(), store).createApp(includePrivatePreferences = true)
        assertTrue(appBackup.none { it.key == key })
        val restorer = PreferenceRestorer(mockk(), mockk(), store)
        restorer.restorePreferences(listOf(BackupPreference(key, BooleanPreferenceValue(false))), store)
        assertTrue(preferences.getSyncSettings().tasteProfile)
        preferences.setSyncSettings(preferences.getSyncSettings().copy(tasteProfile = false))
        restorer.restorePreferences(listOf(BackupPreference(key, BooleanPreferenceValue(true))), store)
        assertFalse(SyncPreferences(store).getSyncSettings().tasteProfile)
    }

    @Test
    fun `off preserves remote sections across merge and Drive same device replacement without applying them`() = runTest {
        val preferences = SyncPreferences(FakePreferenceStore())
        val local = sentinel("local")
        val remote = sentinel("remote")
        val service = service(preferences)
        for (mergeOrdinary in listOf(true, false)) {
            val result = service.transfer(
                SyncData("device", local),
                tasteProfile = false,
                SyncRemoteSnapshot(remote, mergeOrdinary, "revision"),
            ) { upload, revision ->
                assertEquals("revision", revision)
                val pushed = SyncBackupPolicy.decodeRemote(ProtoBuf, encode(checkNotNull(upload.backup)))
                assertEquals(remote.backupMangaTastes, pushed.backupMangaTastes)
                assertEquals(remote.backupAlternateSourceBridges, pushed.backupAlternateSourceBridges)
                assertEquals(remote.backupAlternateSourceBridgeMappings, pushed.backupAlternateSourceBridgeMappings)
                assertEquals(remote.backupLocalTrackedWorks, pushed.backupLocalTrackedWorks)
                assertEquals(remote.backupSeenMangaKeys, pushed.backupSeenMangaKeys)
                assertEquals(remote.backupSavedFocusModes, pushed.backupSavedFocusModes)
                assertTrue(pushed.backupPreferences.containsAll(remote.backupPreferences))
                assertTrue(pushed.backupPreferences.intersect(local.backupPreferences.toSet()).isEmpty())
            }
            assertEquals(mergeOrdinary, result.restoreOrdinary)
            val restore = SyncBackupPolicy.forRestore(result.backup, tasteProfile = false)
            assertTrue(restore.backupMangaTastes.isEmpty())
            assertTrue(restore.backupAlternateSourceBridges.isEmpty())
            assertTrue(restore.backupAlternateSourceBridgeMappings.isEmpty())
            assertTrue(restore.backupLocalTrackedWorks.isEmpty())
            assertTrue(restore.backupPreferences.isEmpty())
        }
    }

    @Test
    fun `opted in rating and bridge merge works without a library diff and carries only remote local tracking`() = runTest {
        val preferences = SyncPreferences(FakePreferenceStore())
        preferences.tasteProfileSyncEnabled().set(true)
        val local = sentinel("local")
        val remoteOnly = sentinel("remote")
        val newerSameRating = local.backupMangaTastes.single().copy(mangaId = 999, rating = -1, updatedAt = 99)
        val remote = remoteOnly.copy(backupMangaTastes = remoteOnly.backupMangaTastes + newerSameRating)
        val result = service(preferences).transfer(
            SyncData("device", local),
            tasteProfile = true,
            SyncRemoteSnapshot(remote, mergeOrdinary = false, revision = "drive-file"),
        ) { upload, revision ->
            assertEquals("drive-file", revision)
            val backup = checkNotNull(upload.backup)
            assertEquals(remote.backupLocalTrackedWorks, backup.backupLocalTrackedWorks)
            assertEquals(remote.backupSavedFocusModes, backup.backupSavedFocusModes)
            assertEquals(remote.backupSeenMangaKeys, backup.backupSeenMangaKeys)
        }
        val restore = SyncBackupPolicy.forRestore(result.backup, tasteProfile = true, restoreOrdinary = false)
        assertEquals(setOf(newerSameRating, remoteOnly.backupMangaTastes.single()), restore.backupMangaTastes.toSet())
        assertEquals((local.backupAlternateSourceBridges + remote.backupAlternateSourceBridges).toSet(), restore.backupAlternateSourceBridges.toSet())
        assertEquals((local.backupAlternateSourceBridgeMappings + remote.backupAlternateSourceBridgeMappings).toSet(), restore.backupAlternateSourceBridgeMappings.toSet())
        assertTrue(restore.backupLocalTrackedWorks.isEmpty())
        assertTrue(restore.backupSavedFocusModes.isEmpty())
        assertTrue(restore.backupSeenMangaKeys.isEmpty())
        assertTrue(restore.backupPreferences.none { it.key == "saved_focus_modes" || it.key == "seen_recommendation_manga_keys" })
        assertTrue(SyncBackupPolicy.tasteChanged(local, restore))
    }

    @Test
    fun `an overlap inside either snapshot survives the transfer and reaches the restore payload`() = runTest {
        val preferences = SyncPreferences(FakePreferenceStore()).apply { tasteProfileSyncEnabled().set(true) }
        val a = BackupCrossSourceMangaLink(11, "/a", "ab", updatedAt = 10)
        val b = BackupCrossSourceMangaLink(12, "/b", "ab", updatedAt = 20)
        val c = BackupCrossSourceMangaLink(13, "/c", "bc", updatedAt = 40)
        val overlapping = Backup(
            backupManga = emptyList(),
            backupCrossSourceMangaLinks = listOf(a, b, b.copy(groupId = "bc", updatedAt = 30), c),
            backupCrossSourceGroupPrimaries = listOf(BackupCrossSourceGroupPrimary("bc", c.source, c.url, 45)),
        )
        val unrelated = BackupCrossSourceMangaLink(14, "/d", "unrelated", updatedAt = 50)
        val other = Backup(backupManga = emptyList(), backupCrossSourceMangaLinks = listOf(unrelated))
        val expected = (overlapping.backupCrossSourceMangaLinks + unrelated).toSet()
        for ((local, remote) in listOf(overlapping to other, other to overlapping)) {
            val decodedRemote = SyncBackupPolicy.decodeRemote(ProtoBuf, encode(remote))
            val result = service(preferences).transfer(
                SyncData("device", local),
                tasteProfile = true,
                SyncRemoteSnapshot(decodedRemote, mergeOrdinary = false, revision = "revision"),
            ) { upload, _ ->
                val snapshot = SyncBackupPolicy.decodeRemote(ProtoBuf, encode(checkNotNull(upload.backup)))
                assertEquals(expected, snapshot.backupCrossSourceMangaLinks.toSet())
                assertEquals(expected.size, snapshot.backupCrossSourceMangaLinks.size)
            }
            val restore = SyncBackupPolicy.forRestore(result.backup, tasteProfile = true, restoreOrdinary = false)
            assertEquals(expected, restore.backupCrossSourceMangaLinks.toSet())
            assertEquals(expected.size, restore.backupCrossSourceMangaLinks.size)
            assertEquals(overlapping.backupCrossSourceGroupPrimaries, restore.backupCrossSourceGroupPrimaries)
        }
    }

    @Test
    fun `newer local move wins and a cross-snapshot move alone cannot supply an overlap`() = runTest {
        val preferences = SyncPreferences(FakePreferenceStore()).apply { tasteProfileSyncEnabled().set(true) }
        val a = BackupCrossSourceMangaLink(11, "/a", "ab", updatedAt = 10)
        val oldB = BackupCrossSourceMangaLink(12, "/b", "ab", updatedAt = 20)
        val bInBc = oldB.copy(groupId = "bc", updatedAt = 30)
        val c = BackupCrossSourceMangaLink(13, "/c", "bc", updatedAt = 40)
        val liveB = oldB.copy(groupId = "local-move", updatedAt = 100)
        val local = Backup(
            backupManga = emptyList(),
            backupCrossSourceMangaLinks = listOf(liveB),
            backupCrossSourceGroupPrimaries = listOf(BackupCrossSourceGroupPrimary("local-move", liveB.source, liveB.url, 101)),
        )

        for (remoteRows in listOf(listOf(a, oldB, c), listOf(a, bInBc, oldB, c))) {
            val remote = Backup(backupManga = emptyList(), backupCrossSourceMangaLinks = remoteRows)
            val result = service(preferences).transfer(
                SyncData("device", local),
                tasteProfile = true,
                SyncRemoteSnapshot(remote, mergeOrdinary = true, revision = null),
            ) { _, _ -> }
            val restore = SyncBackupPolicy.forRestore(result.backup, tasteProfile = true, restoreOrdinary = false)
            assertEquals(setOf(liveB, a, c), restore.backupCrossSourceMangaLinks.toSet())
            assertEquals(3, restore.backupCrossSourceMangaLinks.size)
            assertEquals(local.backupCrossSourceGroupPrimaries, restore.backupCrossSourceGroupPrimaries)
        }

        // The right snapshot's newest membership is first in its payload, so last-row precedence
        // would incorrectly keep the local move and lose the two original affiliations.
        val remoteRows = listOf(a, bInBc.copy(updatedAt = 120), oldB, c)
        val newerRemote = Backup(backupManga = emptyList(), backupCrossSourceMangaLinks = remoteRows)
        val result = service(preferences).transfer(
            SyncData("device", local),
            tasteProfile = true,
            SyncRemoteSnapshot(newerRemote, mergeOrdinary = false, revision = null),
        ) { _, _ -> }
        val restore = SyncBackupPolicy.forRestore(result.backup, tasteProfile = true, restoreOrdinary = false)
        assertEquals(remoteRows.toSet(), restore.backupCrossSourceMangaLinks.toSet())
        assertEquals(4, restore.backupCrossSourceMangaLinks.size)
    }

    @Test
    fun `HTTP 304 reads the existing body before push and the fresh validator is used`() = runTest {
        val preferences = SyncPreferences(FakePreferenceStore())
        val expectedEtag = "\"123\""
        val remote = sentinel("remote")
        val requests = mutableListOf<String?>()
        var pushed = false
        val snapshot = readHttpSyncSnapshot(
            lastEtag = expectedEtag,
            fetch = { etag ->
                requests += etag
                if (etag != null) response(304) else response(200, encode(remote), expectedEtag)
            },
            decode = { SyncBackupPolicy.decodeRemote(ProtoBuf, it) },
        )
        service(preferences).transfer(SyncData("local", sentinel("local")), false, snapshot) { upload, revision ->
            pushed = true
            assertEquals(expectedEtag, revision)
            assertEquals(remote.backupMangaTastes, upload.backup?.backupMangaTastes)
            assertEquals(remote.backupLocalTrackedWorks, upload.backup?.backupLocalTrackedWorks)
        }
        assertEquals(listOf(expectedEtag, null), requests)
        assertTrue(pushed)
    }

    @Test
    fun `unreadable existing bodies and unsupported remote sections prevent writes`() = runTest {
        val preferences = SyncPreferences(FakePreferenceStore())
        var pushed = false
        for (unreadable in listOf(byteArrayOf(0x0a, 0x02, 0x00), byteArrayOf(0x1a, 0x00))) {
            val attempt = runCatching {
                val remote = readHttpSyncSnapshot(
                    lastEtag = "\"123\"",
                    fetch = { etag -> if (etag != null) response(304) else response(200, unreadable) },
                    decode = { SyncBackupPolicy.decodeRemote(ProtoBuf, it) },
                )
                service(preferences).transfer(SyncData("device", sentinel("local")), false, remote) { _, _ -> pushed = true }
            }
            assertTrue(attempt.isFailure)
        }
        assertFalse(pushed)
    }

    @Test
    fun `turning consent off before transfer prevents the pending opted in push`() = runTest {
        val preferences = SyncPreferences(FakePreferenceStore())
        val local = sentinel("local")
        val remote = SyncRemoteSnapshot(sentinel("remote"), mergeOrdinary = true, revision = "remote")
        var pushed = false
        val attempt = runCatching {
            service(preferences).transfer(SyncData("device", local), tasteProfile = true, remote) { _, _ -> pushed = true }
        }
        assertTrue(attempt.isFailure)
        assertFalse(pushed)
    }

    private fun service(preferences: SyncPreferences): SyncService = object : SyncService(mockk<Context>(), Json, preferences) {
        override suspend fun doSync(syncData: SyncData, tasteProfile: Boolean): SyncResult? = error("Use the fake snapshot")
    }

    private fun sentinel(label: String) = Backup(
        backupManga = emptyList(),
        backupMangaTastes = listOf(BackupMangaTaste(mangaId = 1, source = 19, url = "/$label", title = label, rating = 2)),
        backupAlternateSourceBridges = listOf(AlternateSourceBridgeBackupPolicy.encode(bridge()).copy(primaryUrl = "/$label")),
        backupAlternateSourceBridgeMappings = listOf(AlternateSourceBridgeBackupPolicy.encode(bridgeMapping()).copy(primaryUrl = "/$label")),
        backupLocalTrackedWorks = listOf(BackupLocalTrackedWork(id = label, title = label)),
        backupSeenMangaKeys = listOf(BackupSeenMangaKey(key = "19|/$label")),
        backupSavedFocusModes = listOf(BackupSavedFocusMode(id = label, name = label)),
        backupPreferences = listOf(
            BackupPreference("saved_focus_modes", StringPreferenceValue(label)),
            BackupPreference("seen_recommendation_manga_keys", StringPreferenceValue(label)),
            BackupPreference("liked_source_quality_keys", StringPreferenceValue(label)),
        ),
    )

    private fun encode(backup: Backup) = ProtoBuf.encodeToByteArray(Backup.serializer(), backup)

    private fun response(code: Int, body: ByteArray = byteArrayOf(), etag: String? = null): Response =
        Response.Builder()
            .request(Request.Builder().url("https://sync.invalid/backup.proto").build())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Fake")
            .body(body.toResponseBody())
            .apply { etag?.let { header("ETag", it) } }
            .build()
}
