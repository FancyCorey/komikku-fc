package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPageBookmark
import eu.kanade.tachiyomi.data.sync.driveChanges
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class DriveHiddenChaptersTest {
    private val settings = SyncSettings()

    private fun library(vararg hidden: String, old: Boolean = false) = Backup(
        listOf(
            BackupManga(1L, "/1", "Title", favorite = true, favoriteModifiedAt = 100L).apply {
                chapters = listOf("/a", "/b", "/c").map { BackupChapter(it, it) }
                hiddenChapters = hidden.toList()
                savesChapterMarks = !old
            },
        ),
    )

    private fun merge(base: Backup?, local: Backup, remote: Backup) =
        DriveMerge.merge(base, local, remote, Backup(emptyList()), settings)

    private fun Backup.hidden() = backupManga.single().hiddenChapters.sorted()

    @Test
    fun `hiding and showing on one device reaches the other`() {
        merge(library(), library("/a"), library("/b")).hidden() shouldBe listOf("/a", "/b")
        merge(library("/a", "/b"), library("/b"), library("/a", "/b")).hidden() shouldBe listOf("/b")
        merge(library("/a", "/b"), library("/a", "/b"), library("/a")).hidden() shouldBe listOf("/a")
        merge(null, library("/a"), library()).hidden() shouldBe listOf("/a")
    }

    private fun marked(vararg pages: Int, old: Boolean = false) = library(old = old).apply {
        backupManga.single().bookmarkedPages = pages.map { BackupPageBookmark("/a", it) }
    }

    private fun Backup.pages() = backupManga.single().bookmarkedPages.map { it.page }.sorted()

    @Test
    fun `a page bookmarked or cleared on one device reaches the other`() {
        merge(marked(), marked(3), marked(7)).pages() shouldBe listOf(3, 7)
        merge(marked(3, 7), marked(7), marked(3, 7)).pages() shouldBe listOf(7)
        merge(marked(3), marked(3), marked(old = true)).pages() shouldBe listOf(3)
        val merged = merge(marked(3), marked(3), marked())
        merged.pages() shouldBe emptyList()
        driveChanges(marked(3), merged, settings).first.size shouldBe 1
        driveChanges(merged, merged, settings).first shouldBe emptyList()
    }

    @Test
    fun `an older version on the other device doesn't show them again`() {
        merge(library("/a"), library("/a"), library(old = true)).hidden() shouldBe listOf("/a")
        merge(library(old = true), library("/a"), library(old = true)).hidden() shouldBe listOf("/a")
        driveChanges(library("/a"), library(old = true), settings).first shouldBe emptyList()
    }

    @Test
    fun `a change in hidden chapters alone is saved on this device`() {
        val local = library("/a")
        val merged = merge(library("/a"), local, library())
        merged.hidden() shouldBe emptyList()
        driveChanges(local, merged, settings).first.size shouldBe 1
        driveChanges(merged, merged, settings).first shouldBe emptyList()
    }
}
