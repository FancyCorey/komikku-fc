package eu.kanade.tachiyomi.data.preference

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.backup.create.creators.PreferenceBackupCreator
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import eu.kanade.tachiyomi.data.download.DownloadFolderOwnership
import exh.recs.matching.GroupJoinConfirmations
import exh.util.FakePreferenceStore
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class DatabaseBackedPreferenceStoreTest {

    private class FakeBackend(initial: Map<String, String> = emptyMap(), val failLoad: Boolean = false) :
        DatabaseBackedPreferenceStore.Backend {
        val rows = initial.toMutableMap()
        var writes = 0
        var failWrite = false
        var beforeWrite: () -> Unit = {}
        override fun loadAll(): Map<String, String> {
            check(!failLoad)
            return rows.toMap()
        }
        override fun write(values: Map<String, String>, removed: Set<String>) {
            beforeWrite()
            check(!failWrite)
            writes++
            rows += values
            removed.forEach(rows::remove)
        }
    }

    private val keys = mapOf(
        "snapshot" to DatabaseBackedPreferenceStore.Kind.STRING,
        "pins" to DatabaseBackedPreferenceStore.Kind.STRING_SET,
    )

    private fun settings(values: Map<String, Any>): Pair<PreferenceStore, MutableList<String>> {
        val deleted = mutableListOf<String>()
        val store = mockk<PreferenceStore>(relaxed = true)
        every { store.getAll() } answers { values - deleted.toSet() }
        every { store.getString(any(), any()) } answers {
            val key = firstArg<String>()
            mockk<Preference<String>>(relaxed = true).also { pref ->
                every { pref.delete() } answers { deleted += key }
                every { pref.get() } returns "from settings"
            }
        }
        return store to deleted
    }

    private fun store(settings: PreferenceStore, backend: FakeBackend) =
        DatabaseBackedPreferenceStore(settings, backend, keys, CoroutineScope(Dispatchers.Unconfined))

    @Test
    fun unreadableSeparationsBlockFoldsAndPrivatePreviewsStayOnDevice() = runBlocking {
        val key = DatabaseBackedPreferenceStore.PREVIEW_KEY
        val unavailable = DatabaseBackedPreferenceStore(FakePreferenceStore(), FakeBackend(failLoad = true))
        assertFalse(SourcePreferences(unavailable).groupSafeguardsReadable())
        val store = DatabaseBackedPreferenceStore(FakePreferenceStore(), FakeBackend())
        assertTrue(SourcePreferences(store).groupSafeguardsReadable())
        assertTrue(store.getString(key).commit("local"))
        val creator = PreferenceBackupCreator(mockk(), store)
        assertFalse(creator.createApp(false).any { it.key == key })
        assertFalse(creator.createApp(true).any { it.key == key })
        val old = listOf(BackupPreference(key, StringPreferenceValue("another device")))
        assertEquals(0, PreferenceRestorer(mockk(), mockk(), store).restorePreferences(old, store))
        assertEquals("local", store.getString(key).get())
    }

    @Test
    fun movesSavedValuesOutOfTheSettingsFileOnFirstRead() {
        val (settings, deleted) = settings(mapOf("snapshot" to "big", "pins" to setOf("2", "1"), "theme" to "dark"))
        val backend = FakeBackend()
        val store = store(settings, backend)

        assertEquals("big", store.getString("snapshot", "").get())
        assertEquals(setOf("1", "2"), store.getStringSet("pins", emptySet()).get())
        assertEquals(mapOf("snapshot" to "big", "pins" to "[\"1\",\"2\"]"), backend.rows)
        assertEquals(setOf("snapshot", "pins"), deleted.toSet())
        // Other settings stay where they are
        assertEquals("from settings", store.getString("theme", "").get())
    }

    @Test
    fun writesGoToTheDatabaseAndShowUpInBackups() = runBlocking {
        val (settings, _) = settings(mapOf("theme" to "dark"))
        val backend = FakeBackend(mapOf("pins" to "[\"1\"]"))
        val store = store(settings, backend)
        val pins = store.getStringSet("pins", emptySet())

        pins.set(setOf("1", "3"))
        store.getString("snapshot", "").commit("new")

        assertEquals("[\"1\",\"3\"]", backend.rows["pins"])
        assertEquals("new", backend.rows["snapshot"])
        assertEquals(setOf("1", "3"), pins.changes().first())
        val all = store.getAll()
        assertEquals(setOf("1", "3"), all["pins"])
        assertEquals("new", all["snapshot"])
        assertEquals("dark", all["theme"])

        pins.delete()
        assertFalse(pins.isSet())
        assertFalse("pins" in backend.rows)
    }

    @Test
    fun aDatabaseThatCannotBeReadLeavesTheValuesInTheSettingsFile() {
        val (settings, deleted) = settings(mapOf("snapshot" to "big"))
        val store = store(settings, FakeBackend(failLoad = true))

        assertEquals("big", store.getString("snapshot", "").get())
        assertTrue(deleted.isEmpty())
    }

    @Test
    fun aValueAlreadyInTheDatabaseWinsOverAStaleSettingsCopy() {
        val (settings, deleted) = settings(mapOf("snapshot" to "stale"))
        val backend = FakeBackend(mapOf("snapshot" to "current"))
        val store = store(settings, backend)

        assertEquals("current", store.getString("snapshot", "").get())
        assertEquals(listOf("snapshot"), deleted)
        assertEquals(0, backend.writes)
    }

    @Test
    fun outageEditsAndDeletionsSurviveDatabaseRecovery() {
        val settings = FakePreferenceStore()
        val old = mapOf("pins" to """["old"]""", "snapshot" to "stale")
        val offline = store(settings, FakeBackend(old, failLoad = true))
        assertTrue(offline.getStringSet("pins").commit(setOf("new")))
        offline.getString("snapshot").delete()
        assertEquals(setOf("pins"), offline.getAll().keys)

        val online = FakeBackend(old)
        val recovered = store(settings, online)
        assertEquals(setOf("old", "new"), recovered.getStringSet("pins").get())
        assertFalse(recovered.getString("snapshot").isSet())
        assertEquals(mapOf("pins" to """["new","old"]"""), online.rows)
        assertTrue(recovered.getStringSet("pins").commit(setOf("later")))
        assertEquals(setOf("later"), store(settings, online).getStringSet("pins").get())
    }

    @Test
    fun failedQueuedWriteBlocksBackupUntilRecovery() {
        val settings = FakePreferenceStore().apply { failWrites = true }
        val backend = FakeBackend(mapOf("snapshot" to "old")).apply { failWrite = true }
        val prefs = store(settings, backend)
        prefs.getString("snapshot").set("later")
        assertThrows(IllegalStateException::class.java) { prefs.checkBackupReadable() }
        assertEquals("old", store(settings, backend).getString("snapshot").get())
        settings.failWrites = false
        prefs.checkBackupReadable()
        backend.failWrite = false
        assertEquals("later", store(settings, backend).getString("snapshot").get())
    }

    @Test
    fun invalidGroupLogKeepsTheLegacyCopy() {
        val key = GroupJoinConfirmations.PREFERENCE_KEY
        val legacy = GroupJoinConfirmations.LEGACY_PREFERENCE_KEY
        val (settings, deleted) = settings(mapOf(legacy to "[]"))
        val prefs = DatabaseBackedPreferenceStore(settings, FakeBackend(mapOf(key to "invalid")))
        assertFalse(prefs.isReadable(key))
        assertTrue(deleted.isEmpty())
    }

    @Test
    fun backupFlushesTheExactSnapshotBeforeTheWorkerStarts() = runTest {
        val settings = FakePreferenceStore().apply { failWrites = true }
        val backend = FakeBackend().apply { failWrite = true }
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
        val prefs = DatabaseBackedPreferenceStore(settings, backend, keys, scope)
        prefs.getString("snapshot").set("new")
        assertThrows(IllegalStateException::class.java) { PreferenceBackupCreator(mockk(), prefs).createApp(false) }
        settings.failWrites = false
        assertEquals("new", prefs.checkBackupReadable()["snapshot"])
        testScheduler.advanceUntilIdle()
        assertEquals("new", store(settings, FakeBackend()).getString("snapshot").get())
    }

    @Test
    fun staleXmlCannotReplaceNewerPinsDuringAnOutage() {
        val settings = FakePreferenceStore()
        settings.getStringSet("pins").set(setOf("one"))
        val outage = store(settings, FakeBackend(failLoad = true))
        val pins = outage.getStringSet("pins")
        assertTrue(pins.commit(pins.get() + "three"))
        val online = FakeBackend(mapOf("pins" to """["one","two"]"""))
        assertEquals(setOf("one", "two", "three"), store(settings, online).getStringSet("pins").get())
    }

    @Test
    fun olderQueuedWritesCannotUndoACommit() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
        val backend = FakeBackend()
        val prefs = DatabaseBackedPreferenceStore(FakePreferenceStore(), backend, keys, scope)
        val pins = prefs.getStringSet("pins")
        pins.set(setOf("first"))
        pins.delete()
        assertTrue(pins.commit(setOf("last")))
        testScheduler.advanceUntilIdle()
        assertEquals("""["last"]""", backend.rows["pins"])
    }

    @Test
    fun editDuringCommitSurvivesWhenCommitFinishes() = runTest {
        val started = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val backend = FakeBackend().apply {
            beforeWrite = {
                started.countDown()
                check(resume.await(5, TimeUnit.SECONDS))
            }
        }
        val prefs = DatabaseBackedPreferenceStore(FakePreferenceStore(), backend, keys, CoroutineScope(StandardTestDispatcher(testScheduler)))
        val pins = prefs.getStringSet("pins")
        val writer = thread { pins.commit(setOf("old")) }
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            pins.set(setOf("new"))
        } finally {
            resume.countDown()
            writer.join(5_000)
        }
        testScheduler.advanceUntilIdle()
        assertEquals(setOf("new"), pins.get())
        assertEquals("""["new"]""", backend.rows["pins"])
    }

    @Test
    fun failedClaimDisablesCleanup() {
        val backend = FakeBackend().apply { failWrite = true }
        val prefs = DatabaseBackedPreferenceStore(FakePreferenceStore().apply { failWrites = true }, backend)
        val ownership = DownloadFolderOwnership(prefs)
        assertFalse(ownership.recordSources(listOf(DownloadFolderOwnership.SourceFolder(1, "source")), emptyList()))
        var deleted = false
        ownership.cleanUnclaimedTitle(1, "title") { deleted = true }
        assertFalse(deleted)
    }

    @Test
    fun malformedValuesKeepTheirOriginalCopyAndBlockIncompleteBackups() {
        val (settings, deleted) = settings(mapOf("pins" to "unexpected"))
        val prefs = store(settings, FakeBackend())
        assertTrue(prefs.getAll().isEmpty())
        assertTrue(deleted.isEmpty())
        assertThrows(IllegalStateException::class.java) { prefs.checkBackupReadable() }
    }

    @Test
    fun unknownFolderOwnershipPreventsDeletion() {
        val key = Preference.appStateKey("download_folder_ownership")
        for (backend in listOf(FakeBackend(failLoad = true), FakeBackend(mapOf(key to "corrupt")))) {
            val ownership = DownloadFolderOwnership(DatabaseBackedPreferenceStore(FakePreferenceStore(), backend))
            assertNull(ownership.snapshot())
            var deleted = false
            ownership.cleanUnclaimedTitle(1, "old") { deleted = true }
            assertFalse(deleted)
        }
    }

    @Test
    fun failedMigrationRetainsLegacyOwnershipAndRetriesOnStart() {
        val settings = FakePreferenceStore()
        val legacy = settings.getString(GroupJoinConfirmations.LEGACY_PREFERENCE_KEY)
        legacy.set("[]")
        val backend = FakeBackend().apply { failWrite = true }
        val key = GroupJoinConfirmations.PREFERENCE_KEY
        assertEquals("[]", DatabaseBackedPreferenceStore(settings, backend).getString(key).get())
        assertEquals("[]", legacy.get())
        backend.failWrite = false
        assertEquals("[]", DatabaseBackedPreferenceStore(settings, backend).getString(key).get())
        assertEquals("[]", backend.rows[key])
        assertEquals("", legacy.get())
    }

    @Test
    fun failedRestoreCountsAnErrorAndKeepsTheLastDurableValue() = runBlocking {
        val key = "recommendation_pinned_source_ids"
        val backend = FakeBackend(mapOf(key to """["old"]""")).apply { failWrite = true }
        val settings = FakePreferenceStore().apply { failWrites = true }
        val prefs = DatabaseBackedPreferenceStore(settings, backend)
        val restorer = PreferenceRestorer(mockk(), mockk(), prefs)
        val incoming = BackupPreference(key, StringSetPreferenceValue(setOf("new")))
        assertEquals(1, restorer.restorePreferences(listOf(incoming), prefs))
        assertEquals(setOf("old"), prefs.getStringSet(key).get())
        assertEquals("""["old"]""", backend.rows[key])
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @Test
    fun backupRoundTripKeepsBothPinKindsAndLocalSeparations() = runBlocking {
        val pins = "recommendation_pinned_source_ids"
        val catalogues = SourcePreferences.PINNED_SOURCES_PREF_KEY
        val apart = SourcePreferences.SAME_NAME_GROUPS_KEPT_APART_PREF_KEY
        val old = FakePreferenceStore()
        old.getStringSet(pins).set(setOf("101"))
        old.getStringSet(catalogues).set(setOf("202"))
        old.getStringSet(apart).set(setOf("imported"))
        val source = DatabaseBackedPreferenceStore(old, FakeBackend())
        val backup = PreferenceBackupCreator(mockk(), source).createApp(false)
        val bytes = ProtoBuf.encodeToByteArray(Backup.serializer(), Backup(emptyList(), backupPreferences = backup))
        val decoded = ProtoBuf.decodeFromByteArray(Backup.serializer(), bytes).backupPreferences
        val backend = FakeBackend(mapOf(apart to """["existing"]"""))
        val target = FakePreferenceStore()
        val prefs = DatabaseBackedPreferenceStore(target, backend)
        assertEquals(0, PreferenceRestorer(mockk(), mockk(), prefs).restorePreferences(decoded, prefs))
        val restarted = DatabaseBackedPreferenceStore(target, backend)
        assertEquals(setOf("101"), restarted.getStringSet(pins).get())
        assertEquals(setOf("202"), restarted.getStringSet(catalogues).get())
        assertEquals(setOf("existing", "imported"), restarted.getStringSet(apart).get())
    }
}
