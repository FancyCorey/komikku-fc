package eu.kanade.tachiyomi.data.sync.optional

import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWork
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkSource
import eu.kanade.tachiyomi.data.sync.SyncBackupPolicy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.UUID

@OptIn(ExperimentalSerializationApi::class)
class OptionalPayloadTest {
    private val example = SavedPick(55, "/title/11", "Example", "Sample", "source")
    private fun page() = SavedPage(UUID.randomUUID().toString(), 1L, listOf(example))

    @Test
    fun concurrentOfflineSavesAndDeletionConvergeEvenOnRetry() {
        val shared = page()
        val a = page()
        val b = page()
        val one = SavedShelf(listOf(shared, a), version = 1)
        val two = SavedShelf(listOf(b), removed = listOf(shared.id), version = 1)
        val merged = one.merge(two)
        assertEquals(merged, two.merge(one))
        assertEquals(merged, SavedShelf.decode(merged.encode()).merge(one))
        assertEquals(setOf(a, b), merged.pages.toSet())
        assertEquals(listOf(shared.id), merged.removed)
        assertThrows<IllegalArgumentException> {
            one.merge(SavedShelf(listOf(a.copy(savedAt = 2)), version = 1))
        }
    }

    @Test
    fun rejectsPrivatePathsLocalFilesAndUnsafeOrOversizeData() {
        assertTrue(SavedPages.valid(example))
        listOf(
            "//evil.invalid", "/x?auth=y", "/%2e%2e/file", "/users/11", "/account/token", "/thing#private",
            "content://item", "file:///app", "https://a.invalid", "/auth/ABC", "/f%2Fsecret", "/x%3fy", "/x;key",
        ).forEach {
            assertFalse(SavedPages.valid(example.copy(url = it)), it)
        }
        assertFalse(SavedPages.valid(example.copy(source = 0)))
        assertThrows<IllegalArgumentException> { SavedShelf(version = 2).merge(SavedShelf(version = 1)) }
        assertThrows<IllegalArgumentException> { SavedShelf.decode("x".repeat(SavedShelf.LIMIT + 1)) }
        assertThrows<IllegalArgumentException> {
            SavedShelf(listOf(page().copy(picks = List(101) { example })), version = 1).encode()
        }
    }

    @Test
    fun disabledTransportRetainsIncomingDataButOrdinaryRestoreNeverUsesIt() {
        val blank = Backup(emptyList())
        val remote = blank.copy(
            savedForYou = SavedShelf(listOf(page()), version = 1).encode(),
            syncedTracking = Json.encodeToString(TrackingWire(UUID.randomUUID().toString(), TrackingSnapshot(), 1)),
        )
        val bytes = ProtoBuf.encodeToByteArray(Backup.serializer(), remote)
        assertEquals(remote, SyncBackupPolicy.decodeRemote(ProtoBuf, bytes))
        assertThrows<IllegalArgumentException> { SyncBackupPolicy.decodeRemote(ProtoBuf, bytes + bytes) }
        val preserved = SyncBackupPolicy.withRemoteSections(blank, remote, null, false)
        assertEquals(remote, preserved)
        assertNull(SyncBackupPolicy.forRestore(preserved, true).syncedTracking)
        assertNull(SyncBackupPolicy.outgoing(preserved, false).savedForYou)
    }

    @Test
    fun privateChapterChangeKeepsBothVersionsWithoutDisclosingTheNewAddress() {
        val work = BackupLocalTrackedWork(
            id = "a",
            sources = listOf(BackupLocalTrackedWorkSource(source = 1, url = "/demo")),
            lastChapterUrl = "/c/1",
        )
        val remote = TrackingSnapshot(works = listOf(work))
        val local = remote.copy(works = listOf(work.copy(lastChapterUrl = "/c/2?auth=private")))
        val scope = LocalOnly(local)
        val filtered = scope.visible(remote)
        assertEquals(TrackingSnapshot(), filtered)
        assertEquals(remote, scope.preserve(filtered, remote))
        assertEquals(local, filtered.withLocalOnly(local))
        assertEquals(TrackingSnapshot(), local.portableOnly())
        assertFalse(portableAddress("/user/key"))
        assertFalse(portableAddress("/%61uth/secret"))
    }

    @Test
    fun rollbackAndDestinationChangeInvalidateApproval() {
        val old = TrackingWire(UUID.randomUUID().toString(), TrackingSnapshot(), 1)
        val base = Json.encodeToString(old)
        val current = old.copy(ancestors = listOf(base.revision()))
        val head = Json.encodeToString(current)
        assertTrue(current.descendsFrom(base, head))
        assertFalse(old.descendsFrom(head, base))
        val approved = OptionalSync.approvalToken("account", base, "one", head)
        assertFalse(approved == OptionalSync.approvalToken("other", base, "one", head))
        assertFalse(approved == OptionalSync.approvalToken("account", base, "two", head))
        assertFalse(approved == OptionalSync.approvalToken("account", base, "one", base))
    }
}
