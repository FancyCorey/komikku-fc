package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupTracking
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.alignCategories
import eu.kanade.tachiyomi.data.backup.models.matchBackupCategories
import eu.kanade.tachiyomi.data.backup.models.matchCategories
import eu.kanade.tachiyomi.data.sync.driveChanges
import eu.kanade.tachiyomi.data.sync.sameDriveState
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.library.service.LibraryPreferences

class DriveSubCategoryTest {
    private val settings = SyncSettings()

    @Test
    fun `a flat category cannot claim both subcategories during restore or sync`() {
        val rows = library("Manga", "Manhwa", "Manga/Reading", "Manhwa/Reading").backupCategories
        val flatRow = library("Reading").backupCategories.single()
        val existing = listOf(flatRow.toCategory(10))
        for (order in listOf(rows, rows.reversed())) {
            matchBackupCategories(order, listOf(flatRow)).isEmpty() shouldBe true
            for (sync in listOf(false, true)) {
                matchCategories(order, existing, sync).isEmpty() shouldBe true
                val restored = existing + rows.map { row ->
                    val parent = rows.find { it.name == row.parent }
                    row.toCategory(row.id).copy(parentId = parent?.id)
                }
                val matched = matchCategories(order, restored, sync)
                rows.map { matched[it]?.id } shouldBe listOf(1L, 2L, 3L, 4L)
                rows.takeLast(2).map { matched[it]?.parentId } shouldBe listOf(1L, 2L)
            }
        }
    }

    @Test
    fun `an exact path leaves the other unambiguous move available`() {
        val rows = library("Manga", "Manga/Reading", "Manhwa/Reading").backupCategories
        val saved = library("Manga", "Manga/Reading", "Reading").backupCategories
        val db = saved.map { it.toCategory(it.id).copy(parentId = if (it.parent == "Manga") 1L else null) }
        val matches = matchCategories(rows, db)
        rows.map { matches[it]?.id } shouldBe listOf(1L, 2L, 3L)
        val prefs = matchBackupCategories(rows, saved)
        rows.map { prefs[it]?.id } shouldBe listOf(1L, 2L, 3L)
    }

    /** Categories are "Main" or "Main/Sub". An older version doesn't say where one belongs. */
    private fun library(vararg paths: String, old: Boolean = false, firstId: Long = 1, manga: Map<Int, List<String>> = emptyMap()): Backup {
        val categories = paths.mapIndexed { index, path ->
            BackupCategory(
                name = path.substringAfterLast('/'),
                order = index.toLong(),
                id = firstId + index,
                parent = if (old) null else path.substringBefore('/', ""),
            )
        }
        val rows = manga.map { (id, inCategories) ->
            BackupManga(1L, "/$id", "Title $id", favorite = true, favoriteModifiedAt = 100L).apply {
                this.categories = inCategories.map { path ->
                    paths.indexOf(path).also { check(it >= 0) }.toLong()
                }
            }
        }
        return Backup(rows, backupCategories = categories)
    }

    private fun merge(base: Backup?, local: Backup, remote: Backup) = DriveMerge.merge(base, local, remote, Backup(emptyList()), settings)

    @Test
    fun `blank tracker dates on one device never erase dates from the other`() {
        fun device(read: Float, start: Long, finish: Long) = library("Manga", manga = mapOf(1 to listOf("Manga"))).also { backup ->
            backup.backupManga.first().tracking = listOf(
                BackupTracking(syncId = 2, libraryId = 3L, mediaId = 42L, lastChapterRead = read, startedReadingDate = start, finishedReadingDate = finish),
            )
        }
        val ahead = device(read = 9f, start = 0L, finish = 0L)
        val dated = device(read = 4f, start = 10L, finish = 20L)
        for ((local, remote) in listOf(ahead to dated, dated to ahead)) {
            val merged = merge(null, local, remote).backupManga.first().tracking.single()
            listOf(merged.lastChapterRead, merged.startedReadingDate, merged.finishedReadingDate) shouldBe listOf(9f, 10L, 20L)
        }
    }

    private fun Backup.path(category: BackupCategory) = listOfNotNull(category.parent?.ifEmpty { null }, category.name).joinToString("/")
    private fun Backup.tree() = backupCategories.mapTo(sortedSetOf()) { path(it) }.toList()
    private fun Backup.where(id: Int) = backupManga.single { it.url == "/$id" }.categories
        .mapTo(sortedSetOf()) { order -> path(backupCategories.single { it.order == order }) }.toList()

    private val flat = library("Manga", "Reading", manga = mapOf(1 to listOf("Reading"), 2 to listOf("Manga")))
    private val arranged = library("Manga", "Manga/Reading", manga = mapOf(1 to listOf("Manga/Reading"), 2 to listOf("Manga")))

    @Test
    fun `arranging on one device arranges the others and leaves nothing behind`() {
        for ((local, remote) in listOf(arranged to flat, flat to arranged)) {
            val merged = merge(flat, local, remote)
            merged.tree() shouldBe listOf("Manga", "Manga/Reading")
            merged.where(1) shouldBe listOf("Manga/Reading")
            merged.where(2) shouldBe listOf("Manga")
        }
    }

    @Test
    fun `the arrangement also arrives when the last sync was before the update`() {
        val before = library("Manga", "Reading", old = true, manga = mapOf(1 to listOf("Reading")))
        merge(before, arranged, flat).tree() shouldBe listOf("Manga", "Manga/Reading")
        merge(before, flat, arranged).tree() shouldBe listOf("Manga", "Manga/Reading")
        merge(before, arranged, before).tree() shouldBe listOf("Manga", "Manga/Reading")
    }

    @Test
    fun `taking a sub-category out reaches the other devices`() {
        merge(arranged, flat, arranged).tree() shouldBe listOf("Manga", "Reading")
        merge(arranged, arranged, flat).tree() shouldBe listOf("Manga", "Reading")
    }

    @Test
    fun `an older device can't flatten the arrangement or mix up the same name`() {
        val local = library(
            "Manga",
            "Manga/Reading",
            "Manhwa",
            "Manhwa/Reading",
            manga = mapOf(1 to listOf("Manga/Reading"), 2 to listOf("Manhwa/Reading"), 3 to listOf("Manga")),
        )
        // It merged both into one, added manga 4, and took manga 3 out of Manga
        val older = library(
            "Reading",
            "Manga",
            "Manhwa",
            old = true,
            firstId = 5,
            manga = mapOf(1 to listOf("Reading"), 2 to listOf("Reading"), 3 to emptyList(), 4 to listOf("Reading")),
        )
        val merged = merge(local, local, older)
        merged.tree() shouldBe listOf("Manga", "Manga/Reading", "Manhwa", "Manhwa/Reading")
        merged.where(1) shouldBe listOf("Manga/Reading")
        merged.where(2) shouldBe listOf("Manhwa/Reading")
        merged.where(3) shouldBe emptyList()
        merged.where(4) shouldBe listOf("Manga/Reading")
        merged.backupCategories.map { it.order }.toSet().size shouldBe 4
        merged.backupCategories.map { it.id }.toSet().size shouldBe 4
    }

    @Test
    fun `two devices never make three levels`() {
        val base = library("Manga", "Reading", "Comics")
        val merged = merge(base, library("Manga", "Manga/Reading", "Comics"), library("Comics/Manga", "Reading", "Comics"))
        merged.tree() shouldBe listOf("Comics", "Comics/Manga", "Reading")
    }

    @Test
    fun `flat libraries merge as before`() {
        val merged = merge(null, library("A", "B", manga = mapOf(1 to listOf("A"))), library("B", "C", manga = mapOf(1 to listOf("C"))))
        merged.tree() shouldBe listOf("A", "B", "C")
        merged.where(1) shouldBe listOf("A", "C")
    }

    @Test
    fun `the first sync of a device takes the arrangement`() {
        alignCategories(null, flat, arranged).local.tree() shouldBe listOf("Manga", "Manga/Reading")
        alignCategories(null, arranged, flat).remote.tree() shouldBe listOf("Manga", "Manga/Reading")
    }

    @Test
    fun `moving a category doesn't rewrite the manga in it`() {
        val (updates, removals) = driveChanges(flat, arranged, settings)
        updates.size + removals.size shouldBe 0
        sameDriveState(arranged, arranged, settings) shouldBe true
        sameDriveState(flat, arranged, settings) shouldBe false
    }

    @Test
    fun `choices per category follow a moved category`() {
        val key = LibraryPreferences.categoryPreferenceKeys.first { it.endsWith("exclude") }
        val chosen = BackupPreference(key, StringSetPreferenceValue(setOf("2")))
        val target = library("Manga", "Manga/Reading", firstId = 11)
        DrivePreferences.translate(listOf(chosen), flat.backupCategories, target.backupCategories).single().value shouldBe
            StringSetPreferenceValue(setOf("12"))
    }

    @Test
    fun `a deleted main category comes back only when another device put something new in it`() {
        val previous = setOf("Manga", "Reading")
        val local = library("Reading")
        DriveMerge.forDevice(library("Manga", "Reading"), previous, local).tree() shouldBe listOf("Reading")
        DriveMerge.forDevice(library("Manga", "Manga/New", "Reading"), previous, local).tree() shouldBe
            listOf("Manga", "Manga/New", "Reading")
    }
}
