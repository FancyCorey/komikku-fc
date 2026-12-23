package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import exh.util.FakePreferenceStore
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class SyncServiceMergeTest {

    private val service = object : SyncService(mockk(), Json, SyncPreferences(FakePreferenceStore())) {
        override suspend fun doSync(syncData: SyncData, tasteProfile: Boolean): SyncResult? = error("Use the fake snapshot")
    }

    private val categories = listOf(BackupCategory(name = "Reading", order = 1))

    private fun manga(
        favorite: Boolean,
        version: Long,
        favoriteModifiedAt: Long?,
        categories: List<Long> = emptyList(),
        dateAdded: Long = 0,
    ) = BackupManga(source = 1, url = "/manga/1", title = "Manga").apply {
        this.favorite = favorite
        this.version = version
        this.favoriteModifiedAt = favoriteModifiedAt
        this.categories = categories
        this.dateAdded = dateAdded
    }

    private suspend fun mergedManga(local: BackupManga, remote: BackupManga): BackupManga {
        val localBackup = Backup(backupManga = listOf(local), backupCategories = categories)
        val remoteBackup = Backup(backupManga = listOf(remote), backupCategories = categories)
        val merged = service.transfer(
            syncData = SyncData(deviceId = "device", backup = localBackup),
            tasteProfile = false,
            remote = SyncRemoteSnapshot(remoteBackup, mergeOrdinary = true, revision = null),
        ) { _, _ -> }
        return merged.backup.backupManga.single()
    }

    @Test
    fun `repeated uploads preserve remote favorites before the first restore completes`() = runTest {
        val local = Backup(backupManga = listOf(manga(true, 1, 5)))
        var remote = Backup(backupManga = listOf(BackupManga(source = 2, url = "/other", title = "Other", favorite = true)))
        repeat(2) {
            service.transfer(
                syncData = SyncData(deviceId = "device", backup = local),
                tasteProfile = false,
                remote = SyncRemoteSnapshot(remote, mergeOrdinary = needsDriveMerge(it > 0, local, remote), revision = "same-file"),
            ) { upload, _ -> remote = checkNotNull(upload.backup) }
            remote.backupManga.map { it.url }.toSet() shouldBe setOf("/manga/1", "/other")
        }
    }

    @Test
    fun `same-device category deletions stay deleted after ordinary restore`() {
        val local = Backup(backupManga = listOf(manga(true, 1, 5)))
        val remote = local.copy(backupCategories = categories)
        needsDriveMerge(true, local, remote) shouldBe false
        needsDriveMerge(false, local, remote) shouldBe true
    }

    @Test
    fun `a removal survives a later library update on the other device`() = runTest {
        // The other device refreshed the entry after this one removed it, so its version is higher
        val local = manga(favorite = false, version = 3, favoriteModifiedAt = 200)
        val remote = manga(favorite = true, version = 5, favoriteModifiedAt = 100, categories = listOf(1))

        val merged = mergedManga(local, remote)

        merged.favorite shouldBe false
        merged.favoriteModifiedAt shouldBe 200
        merged.version shouldBe 5
    }

    @Test
    fun `a re-add on the other device wins over an older removal with a higher version`() = runTest {
        val local = manga(favorite = false, version = 5, favoriteModifiedAt = 100)
        val remote = manga(favorite = true, version = 3, favoriteModifiedAt = 200, categories = listOf(1), dateAdded = 42)

        val merged = mergedManga(local, remote)

        merged.favorite shouldBe true
        merged.favoriteModifiedAt shouldBe 200
        merged.dateAdded shouldBe 42
        merged.categories shouldContainExactly listOf(1L)
    }

    @Test
    fun `the newer version keeps its library state when it also changed it last`() = runTest {
        val local = manga(favorite = true, version = 5, favoriteModifiedAt = 200, categories = listOf(1))
        val remote = manga(favorite = false, version = 3, favoriteModifiedAt = 100)

        val merged = mergedManga(local, remote)

        merged.favorite shouldBe true
        merged.categories shouldContainExactly listOf(1L)
    }

    @Test
    fun `a missing library change time counts as the oldest`() = runTest {
        val local = manga(favorite = true, version = 5, favoriteModifiedAt = null)
        val remote = manga(favorite = false, version = 3, favoriteModifiedAt = 100)

        mergedManga(local, remote).favorite shouldBe false
    }
}
