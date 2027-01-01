package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.create.creators.PreferenceBackupCreator
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.IntPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.LongPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import exh.util.FakePreferenceStore
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.Category

class DriveSettingsAppliedTest {
    private val pinned = SourcePreferences.PINNED_SOURCES_PREF_KEY
    private val store = FakePreferenceStore()
    private val restorer = PreferenceRestorer(mockk(relaxed = true), mockk(relaxed = true), store)

    private fun pins(vararg ids: String) = BackupPreference(pinned, StringSetPreferenceValue(ids.toSet()))
    private fun saved() = PreferenceBackupCreator(mockk(relaxed = true), store).createApp(true).associateBy { it.key }

    @Test
    fun `unpinning the last source on one device reaches the others`() = runTest {
        store.getStringSet(pinned).set(setOf("1"))
        DrivePreferences.applied(saved()[pinned], pins()) shouldBe false
        restorer.restorePreferences(listOf(pins()), store, exact = true)
        store.getStringSet(pinned).get() shouldBe emptySet()
        DrivePreferences.applied(saved()[pinned], pins()) shouldBe true
    }

    @Test
    fun `a device that never pinned anything already matches an empty list`() {
        DrivePreferences.applied(null, pins()) shouldBe true
        DrivePreferences.applied(null, pins("1")) shouldBe false
    }

    @Test
    fun `restoring a backup file with no pinned sources still keeps the ones here`() = runTest {
        store.getStringSet(pinned).set(setOf("1"))
        restorer.restorePreferences(listOf(pins()), store)
        store.getStringSet(pinned).get() shouldBe setOf("1")
    }

    @Test
    fun `sync does not wait for settings the restore leaves alone`() = runTest {
        val kept = BackupPreference(SyncPreferences.TASTE_PROFILE_SYNC_KEY, StringPreferenceValue("x"))
        DrivePreferences.restorable(null, kept) shouldBe false

        store.getLong("size").set(5L)
        val otherType = BackupPreference("size", IntPreferenceValue(7))
        restorer.restorePreferences(listOf(otherType), store, exact = true)
        saved().getValue("size").value shouldBe LongPreferenceValue(5L)
        DrivePreferences.restorable(saved()["size"], otherType) shouldBe false
        DrivePreferences.restorable(null, otherType) shouldBe true
    }

    @Test
    fun `Drive replaces mapped rule membership and preserves unrelated categories`() = runTest {
        val getCategories = mockk<GetCategories>()
        coEvery { getCategories.await() } returns listOf(
            Category(41, "Reading", 1, 0, false),
            Category(42, "Waiting", 2, 0, false),
            Category(43, "Device only", 3, 0, false),
        )
        val categories = listOf(category(1, "Reading"), category(2, "Waiting"))
        val appRestorer = PreferenceRestorer(mockk(relaxed = true), getCategories, store)
        val rule = store.getStringSet(READING_RULE)
        rule.set(setOf("41", "43"))
        val incoming = readingRule("2")

        DrivePreferences.applied(readingRule("1", "2"), incoming) shouldBe false
        appRestorer.restorePreferences(listOf(incoming), store, categories, exact = true) shouldBe 0
        rule.get() shouldBe setOf("42", "43")

        val clear = readingRule()
        appRestorer.restorePreferences(listOf(clear), store, categories, exact = true) shouldBe 0
        rule.get() shouldBe setOf("43")
        DrivePreferences.applied(null, clear) shouldBe true
    }

    @Test
    fun `missing or legacy category identity cannot clear a rule and file restore stays additive`() = runTest {
        val getCategories = mockk<GetCategories>()
        coEvery { getCategories.await() } returns listOf(Category(41, "Reading", 1, 0, false))
        val appRestorer = PreferenceRestorer(mockk(relaxed = true), getCategories, store)
        val rule = store.getStringSet(READING_RULE)
        rule.set(setOf("41"))
        val categories = listOf(category(1, "Reading"))
        val invalid = readingRule("999")
        val partial = readingRule("1", "999")
        DrivePreferences.translate(listOf(invalid, partial), categories, categories) shouldBe emptyList()

        appRestorer.restorePreferences(listOf(invalid), store, categories, exact = true)
        appRestorer.restorePreferences(listOf(readingRule()), store, categories, exact = false)
        appRestorer.restorePreferences(listOf(readingRule()), store, listOf(BackupCategory("Reading", 1, 1)), exact = true)
        rule.get() shouldBe setOf("41")
    }

    @Test
    fun `Drive preserves a category clear and independent additions after ID translation`() {
        val localCategory = category(11, "Reading")
        val remoteCategory = category(1, "Reading")
        val newCategory = category(12, "Waiting")
        val before = rules(listOf(remoteCategory), readingRule("1"))
        val local = rules(listOf(localCategory, newCategory), readingRule("12"))
        val unchangedPeer = rules(listOf(remoteCategory), readingRule("1"))
        val merged = DriveMerge.merge(before, local, unchangedPeer, rules(emptyList()), SyncSettings())
        val newId = merged.backupCategories.single { it.name == "Waiting" }.id.toString()
        merged.backupPreferences shouldBe listOf(readingRule(newId))

        val localClear = rules(listOf(localCategory), readingRule())
        DriveMerge.merge(before, localClear, unchangedPeer, rules(emptyList()), SyncSettings())
            .backupPreferences shouldBe listOf(readingRule())
        DriveMerge.merge(before, localClear, unchangedPeer, rules(emptyList()), SyncSettings(categories = false))
            .backupPreferences shouldBe listOf(readingRule("1"))
    }

    @Test
    fun `a category absent from a peer scope is not an instruction to clear it`() {
        val owned = category(1, "Reading")
        val peerOnly = category(2, "Waiting")
        val before = rules(listOf(owned), readingRule("1"))
        val peer = rules(listOf(peerOnly), readingRule())
        val merged = DriveMerge.merge(before, before, peer, rules(emptyList()), SyncSettings())
        val keptId = merged.backupCategories.single { it.name == "Reading" }.id.toString()
        merged.backupPreferences shouldBe listOf(readingRule(keptId))
    }

    @Test
    fun `an incomplete peer rule can add a mapped category but cannot clear one`() {
        val categories = listOf(category(1, "Reading"), category(2, "Waiting"))
        val before = rules(categories, readingRule("2"))
        val peer = rules(categories, readingRule("1", "999"))
        val merged = DriveMerge.merge(before, before, peer, rules(emptyList()), SyncSettings())
        merged.backupPreferences shouldBe listOf(readingRule("1", "2"))
    }

    @Test
    fun `concurrent interval choices keep the shared value and preserve unrelated edits`() {
        val categories = listOf(category(1, "Reading"), category(2, "Waiting"), category(3, "Finished"))
        val before = rules(categories, interval("daily", "1", "2", "3"))
        val local = rules(categories, interval("daily", "3"), interval("weekly", "1", "2"), readingRule("1"))
        val remote = rules(categories, interval("daily", "2"), interval("monthly", "1", "3"))

        val merged = DriveMerge.merge(before, local, remote, rules(emptyList()), SyncSettings())

        merged.backupPreferences.toSet() shouldBe setOf(
            interval("daily"),
            interval("weekly", "2"),
            interval("monthly", "1", "3"),
            readingRule("1"),
        )
    }

    @Test
    fun `an explicit shared clear wins a concurrent choice and a local clear beats an unchanged peer`() {
        val categories = listOf(category(1, "Reading"))
        val before = rules(categories, interval("daily", "1"))
        val changed = rules(categories, interval("daily"), interval("weekly", "1"))
        val cleared = rules(categories, interval("daily"))

        DriveMerge.merge(before, changed, cleared, rules(emptyList()), SyncSettings()).backupPreferences.toSet() shouldBe
            setOf(interval("daily"), interval("weekly"))
        DriveMerge.merge(before, cleared, before, rules(emptyList()), SyncSettings()).backupPreferences shouldBe
            listOf(interval("daily"))
    }

    private fun interval(name: String, vararg ids: String) =
        BackupPreference("library_update_categories_$name", StringSetPreferenceValue(ids.toSet()))

    private fun category(id: Long, name: String) = BackupCategory(name, id, id, parent = "")

    private fun readingRule(vararg ids: String) = BackupPreference(READING_RULE, StringSetPreferenceValue(ids.toSet()))

    private fun rules(categories: List<BackupCategory>, vararg rows: BackupPreference) =
        Backup(emptyList(), backupCategories = categories, backupPreferences = rows.toList())

    private companion object {
        const val READING_RULE = "categories_filled_by_status_reading"
    }

    @Test
    fun `debug builds never use the file of the regular app`() {
        driveFileName("Komikku FC", debug = false) shouldBe "Komikku FC_sync.proto.gz"
        driveFileName("Komikku FC", debug = true) shouldBe "Komikku FC_debug_sync.proto.gz"
    }
}
