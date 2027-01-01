package eu.kanade.tachiyomi.data.backup.create.creators

import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.models.BooleanPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.FloatPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.IntPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.LongPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import eu.kanade.tachiyomi.data.preference.DatabaseBackedPreferenceStore
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.preferenceKey
import eu.kanade.tachiyomi.source.sourcePreferences
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class PreferenceBackupCreator(
    private val sourceManager: SourceManager = Injekt.get(),
    private val preferenceStore: PreferenceStore = Injekt.get(),
) {

    fun createApp(includePrivatePreferences: Boolean): List<BackupPreference> {
        val snapshot = (preferenceStore as? DatabaseBackedPreferenceStore)?.checkBackupReadable() ?: preferenceStore.getAll()
        // KMK: keep tracker records portable without copying device-bound sessions.
        return snapshot.filterKeys { it != DatabaseBackedPreferenceStore.PREVIEW_KEY && !TrackPreferences.isDeviceSession(it) }
            .toBackupPreferences()
            .withPrivatePreferences(includePrivatePreferences, appPreferences = true)
    }

    fun createSource(includePrivatePreferences: Boolean): List<BackupSourcePreferences> {
        return sourceManager.getAll()
            .filterIsInstance<ConfigurableSource>()
            .map {
                BackupSourcePreferences(
                    it.preferenceKey(),
                    it.sourcePreferences().all.toBackupPreferences()
                        .withPrivatePreferences(includePrivatePreferences),
                )
            }
            .filter { it.prefs.isNotEmpty() }
    }

    @Suppress("UNCHECKED_CAST")
    private fun Map<String, *>.toBackupPreferences(): List<BackupPreference> {
        return this
            .filterKeys { !Preference.isAppState(it) && !exh.recs.matching.GroupJoinConfirmations.isOwnershipPreference(it) }
            .mapNotNull { (key, value) ->
                when (value) {
                    is Int -> BackupPreference(key, IntPreferenceValue(value))
                    is Long -> BackupPreference(key, LongPreferenceValue(value))
                    is Float -> BackupPreference(key, FloatPreferenceValue(value))
                    is String -> BackupPreference(key, StringPreferenceValue(value))
                    is Boolean -> BackupPreference(key, BooleanPreferenceValue(value))
                    is Set<*> -> (value as? Set<String>)?.let {
                        BackupPreference(key, StringSetPreferenceValue(it))
                    }
                    else -> null
                }
            }
    }
}

// KMK: older backups and sync files use these unprefixed app keys. A source can have unrelated
// preferences with the same names, so apply these exceptions only to the app settings.
private val legacyPrivateAppKeys = setOf("connection_sync_client_api_key", "connection_webdav_password", "discord_accounts")

internal fun List<BackupPreference>.withPrivatePreferences(include: Boolean, appPreferences: Boolean = false): List<BackupPreference> {
    if (include) return this
    return filterNot { Preference.isPrivate(it.key) || (appPreferences && it.key in legacyPrivateAppKeys) }
}
