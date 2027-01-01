package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPageBookmark
import exh.util.FakePreferenceStore
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class SyncServiceMergeTest {

    private val preferences = SyncPreferences(FakePreferenceStore())
    private val service = object : SyncService(mockk(), Json, preferences) {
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
    fun `chapter marks from both devices survive either metadata winner`() = runTest {
        for ((localVersion, remoteVersion) in listOf(3L to 3L, 3L to 4L, 4L to 3L)) {
            val local = marked(localVersion, "/local", 2)
            val remote = marked(remoteVersion, "/remote", 7)

            val merged = mergedManga(local, remote)

            merged.hiddenChapters shouldContainExactly listOf("/local", "/remote")
            merged.bookmarkedPages shouldContainExactly listOf(BackupPageBookmark("/local", 2), BackupPageBookmark("/remote", 7))
            merged.savesChapterMarks shouldBe true
        }
    }

    @Test
    fun `an unchanged revision replays a missing mark without remerging other ordinary data`() = runTest {
        val remote = Backup(
            backupManga = listOf(
                marked(4, "/remote", 7).apply {
                    chapters = listOf(BackupChapter("/remote", "Marked"), BackupChapter("/unrelated", "Unmarked"))
                },
            ),
            backupCategories = categories,
        )
        val result = service.transfer(
            SyncData("device", Backup(listOf(manga(true, 3, 5)))),
            false,
            SyncRemoteSnapshot(remote, mergeOrdinary = false, revision = "same"),
        ) { upload, _ ->
            checkNotNull(upload.backup).backupManga.single().bookmarkedPages shouldBe listOf(BackupPageBookmark("/remote", 7))
        }
        result.restoreOrdinary shouldBe true
        result.backup.backupManga.single().version shouldBe 3L
        result.backup.backupManga.single().chapters.map { it.url } shouldBe listOf("/remote")
        result.backup.backupCategories shouldBe emptyList()
    }

    @Test
    fun `remote-only marks do not bring back a removed manga or unrelated settings on an unchanged revision`() = runTest {
        val remote = Backup(
            backupManga = listOf(marked(4, "/remote", 7)),
            backupCategories = categories,
        )
        for (chapters in listOf(true, false)) {
            preferences.setSyncSettings(preferences.getSyncSettings().copy(chapters = chapters))
            val local = Backup(listOf(BackupManga(source = 1, url = "/other", title = "Other", favorite = true)))
            val result = service.transfer(
                SyncData("device", local),
                false,
                SyncRemoteSnapshot(remote, mergeOrdinary = false, revision = "same"),
            ) { upload, _ ->
                checkNotNull(upload.backup).backupManga.map { it.url } shouldBe listOf("/other")
            }
            result.restoreOrdinary shouldBe false
            result.backup.backupCategories shouldBe emptyList()
        }
    }

    @Test
    fun `with chapter sync off the upload preserves remote marks and omits local marks`() = runTest {
        preferences.setSyncSettings(preferences.getSyncSettings().copy(chapters = false))
        val remote = Backup(listOf(marked(3, "/remote", 7)))
        for (mergeOrdinary in listOf(false, true)) {
            service.transfer(
                SyncData("device", Backup(listOf(marked(4, "/local", 2)))),
                false,
                SyncRemoteSnapshot(remote, mergeOrdinary, "revision"),
            ) { upload, _ ->
                val row = checkNotNull(upload.backup).backupManga.single()
                row.hiddenChapters shouldBe listOf("/remote")
                row.bookmarkedPages shouldBe listOf(BackupPageBookmark("/remote", 7))
                row.savesChapterMarks shouldBe true
            }.restoreOrdinary shouldBe mergeOrdinary
        }
        service.transfer(SyncData("device", Backup(listOf(marked(4, "/local", 2)))), false, null) { upload, _ ->
            val row = checkNotNull(upload.backup).backupManga.single()
            row.hiddenChapters shouldBe emptyList()
            row.bookmarkedPages shouldBe emptyList()
            row.savesChapterMarks shouldBe false
        }
    }

    @Test
    fun `missing marks in an older or empty snapshot do not clear saved marks`() = runTest {
        for (savesMarks in listOf(false, true)) {
            val local = manga(true, 4, 5).apply { savesChapterMarks = savesMarks }
            val merged = mergedManga(local, marked(3, "/remote", 7))

            merged.hiddenChapters shouldBe listOf("/remote")
            merged.bookmarkedPages shouldBe listOf(BackupPageBookmark("/remote", 7))
        }
    }

    private fun marked(version: Long, url: String, page: Int) = manga(true, version, 5).apply {
        hiddenChapters = listOf(url)
        bookmarkedPages = listOf(BackupPageBookmark(url, page))
        savesChapterMarks = true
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
