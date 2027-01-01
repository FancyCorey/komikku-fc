package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPageBookmark
import eu.kanade.tachiyomi.data.sync.driveChanges
import eu.kanade.tachiyomi.data.sync.dropPartsNotSynced
import eu.kanade.tachiyomi.data.sync.hasNewChapterMarks
import eu.kanade.tachiyomi.data.sync.sameDriveState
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

    @Test
    fun `retry respects local reversals and keeps unrelated phone marks`() {
        val capture = marked(3).apply { backupManga.single().hiddenChapters = listOf("/a") }
        val phone = marked(3, 7).apply { backupManga.single().hiddenChapters = listOf("/a", "/b") }
        val result = DriveMerge.merge(library(), library(), phone, Backup(emptyList()), settings, capture)
        result.hidden() shouldBe listOf("/b")
        result.pages() shouldBe listOf(7)
        sameDriveState(result, result, settings) shouldBe true
        sameDriveState(marked(7), result, settings) shouldBe false
        sameDriveState(library("/b"), result, settings) shouldBe false
        sameDriveState(library(), result, settings.copy(chapters = false)) shouldBe true
    }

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

    @Test
    fun `a chapter sync opt out drops both mark lists and the authoritative presence flag`() {
        val inbound = marked(7).apply { backupManga.single().hiddenChapters = listOf("/b") }.backupManga.single()

        inbound.dropPartsNotSynced(settings)
        inbound.hiddenChapters shouldBe listOf("/b")
        inbound.bookmarkedPages shouldBe listOf(BackupPageBookmark("/a", 7))
        inbound.savesChapterMarks shouldBe true

        inbound.dropPartsNotSynced(settings.copy(chapters = false))
        inbound.chapters shouldBe emptyList()
        inbound.hiddenChapters shouldBe emptyList()
        inbound.bookmarkedPages shouldBe emptyList()
        inbound.savesChapterMarks shouldBe false
    }

    @Test
    fun `additive restore detects one missing mark and leaves extra local marks alone`() {
        val inbound = marked(7).apply { backupManga.single().hiddenChapters = listOf("/b") }.backupManga.single()
        val pages = listOf(BackupPageBookmark("/a", 7), BackupPageBookmark("/a", 8))

        inbound.hasNewChapterMarks(emptyList(), pages) shouldBe true
        inbound.hasNewChapterMarks(listOf("/b"), emptyList()) shouldBe true
        inbound.hasNewChapterMarks(listOf("/b", "/c"), pages) shouldBe false
    }

    @Test
    fun `staged mark removals survive another interruption before upload`(
        @org.junit.jupiter.api.io.TempDir dir: java.io.File,
    ) {
        val journal = DriveJournal(dir)
        val scope = "marks"
        val base = library()
        val first = marked(3).apply {
            backupManga.single().hiddenChapters = listOf("/a")
        }
        val phone = marked(3, 7).apply {
            backupManga.single().hiddenChapters = listOf("/a", "/b")
        }
        val local = library()

        journal.complete(journal.prepare(scope, base, null, base)) shouldBe true
        journal.resolve(scope, first, base, "\"1\"") { first }

        fun retry() = journal.resolve(scope, local, phone, "\"2\"") { parent ->
            DriveMerge.merge(
                parent,
                local,
                phone,
                Backup(emptyList()),
                settings,
                priorLocal,
                pendingBookmarks,
                pendingMarks,
            )
        }

        val staged = retry()
        staged.candidate.hidden() shouldBe listOf("/b")
        staged.candidate.pages() shouldBe listOf(7)

        // Process stops before PUT. Drive still contains the old marks.
        val next = retry()
        next.candidate.hidden() shouldBe listOf("/b")
        next.candidate.pages() shouldBe listOf(7)
        journal.complete(staged.token) shouldBe false
        journal.complete(next.token) shouldBe true
    }
}
