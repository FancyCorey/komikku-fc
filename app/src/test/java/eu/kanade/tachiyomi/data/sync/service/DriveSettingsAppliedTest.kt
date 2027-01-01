package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.create.creators.PreferenceBackupCreator
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.IntPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.LongPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import exh.util.FakePreferenceStore
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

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
    fun `debug builds never use the file of the regular app`() {
        driveFileName("Komikku FC", debug = false) shouldBe "Komikku FC_sync.proto.gz"
        driveFileName("Komikku FC", debug = true) shouldBe "Komikku FC_debug_sync.proto.gz"
    }
}
