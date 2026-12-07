package eu.kanade.tachiyomi.data.backup.create.creators

import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import exh.util.FakePreferenceStore
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

class BackupSensitivePreferencesTest {
    @Test
    fun `manual and sync app preference serialization gate legacy secrets on the sensitivity option`() = runTest {
        val store = FakePreferenceStore()
        val sync = SyncPreferences(store)
        sync.clientAPIKey.set("dummy-sync-key")
        sync.webDavPassword.set("dummy-webdav-password")
        sync.googleDriveAccount.set("example@example.invalid")
        sync.googleDriveAccessToken.set("dummy-drive-access")
        sync.googleDriveRefreshToken.set("dummy-drive-refresh")
        val tracker = Preference.privateKey("dummy_tracker_token")
        store.getString(tracker).set("dummy-tracker-token")
        store.getString("ordinary_setting").set("ordinary")
        val creator = PreferenceBackupCreator(mockk(relaxed = true), store)

        fun decoded(includePrivate: Boolean) = ProtoBuf.decodeFromByteArray(
            Backup.serializer(),
            ProtoBuf.encodeToByteArray(
                Backup.serializer(),
                Backup(backupManga = emptyList(), backupPreferences = creator.createApp(includePrivate)),
            ),
        ).backupPreferences

        assertEquals(setOf("ordinary_setting"), decoded(false).map { it.key }.toSet())
        val optedIn = decoded(true)
        assertEquals(
            mapOf(
                "connection_sync_client_api_key" to "dummy-sync-key",
                "connection_webdav_password" to "dummy-webdav-password",
                tracker to "dummy-tracker-token",
                "ordinary_setting" to "ordinary",
            ),
            optedIn.associate { it.key to (it.value as StringPreferenceValue).value },
        )

        val restored = FakePreferenceStore()
        val restorer = PreferenceRestorer(mockk(relaxed = true), mockk(relaxed = true), restored)
        assertEquals(0, restorer.restorePreferences(optedIn, restored))
        assertEquals("dummy-sync-key", SyncPreferences(restored).clientAPIKey.get())
        assertEquals("dummy-webdav-password", SyncPreferences(restored).webDavPassword.get())
        assertEquals("dummy-tracker-token", restored.getString(tracker).get())
        assertEquals("ordinary", restored.getString("ordinary_setting").get())
        assertEquals("", SyncPreferences(restored).googleDriveAccount.get())
        assertEquals("", SyncPreferences(restored).googleDriveAccessToken.get())
        assertEquals("", SyncPreferences(restored).googleDriveRefreshToken.get())
    }

    @Test
    fun `restore cannot change the connected Drive account or legacy tokens`() = runTest {
        val store = FakePreferenceStore()
        val sync = SyncPreferences(store)
        sync.googleDriveAccount.set("original@example.invalid")
        sync.googleDriveAccessToken.set("old-token")
        sync.googleDriveRefreshToken.set("old-refresh")
        val restorer = PreferenceRestorer(mockk(relaxed = true), mockk(relaxed = true), store)
        val injected = listOf(
            "connection_google_drive_account",
            "connection_google_drive_access_token",
            "connection_google_drive_refresh_token",
        ).map { BackupPreference(Preference.appStateKey(it), StringPreferenceValue("unexpected")) }

        assertEquals(0, restorer.restorePreferences(injected, store))
        assertEquals("original@example.invalid", sync.googleDriveAccount.get())
        assertEquals("old-token", sync.googleDriveAccessToken.get())
        assertEquals("old-refresh", sync.googleDriveRefreshToken.get())
    }

    @Test
    fun `an isolated write failure is counted while another preference still restores`() = runTest {
        val target = FakePreferenceStore()
        val store = withFailingWrite(target, IllegalStateException("dummy failure"))
        val restorer = PreferenceRestorer(mockk(relaxed = true), mockk(relaxed = true), store)
        val failed = restorer.restorePreferences(
            listOf(
                BackupPreference("failed", StringPreferenceValue("dummy discarded value")),
                BackupPreference("kept", StringPreferenceValue("restored")),
            ),
            store,
        )

        assertEquals(1, failed)
        assertEquals("", target.getString("failed").get())
        assertEquals("restored", target.getString("kept").get())
    }

    @Test
    fun `a cancelled preference write propagates and skips later writes`() = runTest {
        val target = FakePreferenceStore()
        val cancellation = CancellationException("dummy cancellation")
        val store = withFailingWrite(target, cancellation)
        val restorer = PreferenceRestorer(mockk(relaxed = true), mockk(relaxed = true), store)
        val failure = runCatching {
            restorer.restorePreferences(
                listOf(
                    BackupPreference("failed", StringPreferenceValue("dummy discarded value")),
                    BackupPreference("kept", StringPreferenceValue("unexpected")),
                ),
                store,
            )
        }.exceptionOrNull()

        assertSame(cancellation, failure)
        assertEquals("", target.getString("kept").get())
    }

    private fun withFailingWrite(target: PreferenceStore, failure: Exception): PreferenceStore =
        object : PreferenceStore by target {
            override fun getString(key: String, defaultValue: String): Preference<String> {
                val preference = target.getString(key, defaultValue)
                if (key != "failed") return preference
                return object : Preference<String> by preference {
                    override fun set(value: String) {
                        throw failure
                    }
                }
            }
        }
}
