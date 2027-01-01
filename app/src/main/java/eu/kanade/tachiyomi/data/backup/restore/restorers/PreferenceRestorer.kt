package eu.kanade.tachiyomi.data.backup.restore.restorers

import android.content.Context
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.data.backup.create.BackupCreateJob
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.models.BooleanPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.FloatPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.IntPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.LongPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.matchCategories
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.preference.DatabaseBackedPreferenceStore
import eu.kanade.tachiyomi.data.sync.service.DrivePreferences
import eu.kanade.tachiyomi.data.updater.AppUpdateJob
import eu.kanade.tachiyomi.source.sourcePreferences
import exh.EXHMigrations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tachiyomi.core.common.preference.AndroidPreferenceStore
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.plusAssign
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class PreferenceRestorer(
    private val context: Context,
    private val getCategories: GetCategories = Injekt.get(),
    private val preferenceStore: PreferenceStore = Injekt.get(),
) {
    suspend fun restoreApp(
        preferences: List<BackupPreference>,
        backupCategories: List<BackupCategory>?,
        exact: Boolean = false,
    ): Int {
        val failed = restorePreferences(
            preferences,
            preferenceStore,
            backupCategories,
            exact,
        )

        LibraryUpdateJob.setupTask(context)
        BackupCreateJob.setupTask(context)
        // KMK -->
        AppUpdateJob.setupTask(context)
        // KMK <--
        return failed
    }

    suspend fun restoreSource(preferences: List<BackupSourcePreferences>): Int =
        preferences.sumOf {
            val sourcePrefs = AndroidPreferenceStore(context, sourcePreferences(it.sourceKey))
            restorePreferences(it.prefs, sourcePrefs)
        }

    internal suspend fun restorePreferences(
        toRestore: List<BackupPreference>,
        preferenceStore: PreferenceStore,
        backupCategories: List<BackupCategory>? = null,
        // KMK: Drive sync already decided the result, so an empty list of pinned sources is a choice too.
        exact: Boolean = false,
    ): Int {
        val allCategories = if (backupCategories != null) getCategories.await() else emptyList()
        // KMK -->
        val matches = matchCategories(backupCategories.orEmpty(), allCategories)
        val categoriesByBackupId = matches.entries.associate { (backup, saved) -> backup.id.toString() to saved }
        val exactCategoryIds = if (exact) {
            val savedById = allCategories.associateBy { it.id }
            matches.entries.groupBy { it.key.id }.values.mapNotNull { entries ->
                val entry = entries.singleOrNull() ?: return@mapNotNull null
                val (backup, saved) = entry
                val parent = savedById[saved.parentId]?.name.orEmpty()
                // Legacy and fallback name matches do not authorize removing a setting.
                saved.id.toString().takeIf { backup.name == saved.name && backup.parent == parent }
            }.toSet()
        } else {
            emptySet()
        }
        // KMK <--
        val prefs = preferenceStore.getAll()
        var failed = 0
        toRestore.forEach { (key, value) ->
            // KMK: older backups could include a session encrypted on a different device.
            if (preferenceStore === this.preferenceStore && TrackPreferences.isDeviceSession(key)) return@forEach
            if (key == SyncPreferences.TASTE_PROFILE_SYNC_KEY ||
                SyncPreferences.isDriveAuthorizationPreference(key)
            ) {
                return@forEach
            }
            // Old backups included this device-local journal as an ordinary preference.
            if (exh.recs.matching.GroupJoinConfirmations.isOwnershipPreference(key)) return@forEach
            if (preferenceStore === this.preferenceStore && (Preference.isAppState(key) || key == DatabaseBackedPreferenceStore.PREVIEW_KEY)) return@forEach
            try {
                if (preferenceStore is DatabaseBackedPreferenceStore) {
                    when (DatabaseBackedPreferenceStore.MOVED_KEYS[key]) {
                        DatabaseBackedPreferenceStore.Kind.STRING -> require(value is StringPreferenceValue)
                        DatabaseBackedPreferenceStore.Kind.STRING_SET -> require(value is StringSetPreferenceValue)
                        null -> Unit
                    }
                }
                when (value) {
                    is IntPreferenceValue -> {
                        if (prefs[key] is Int?) {
                            val newValue = if (key == LibraryPreferences.DEFAULT_CATEGORY_PREF_KEY) {
                                /* KMK --> */ categoriesByBackupId[value.value.toString()]?.id?.toInt() /* KMK <-- */
                            } else {
                                value.value
                            }

                            newValue?.let { preferenceStore.getInt(key).set(it) }
                        }
                    }
                    is LongPreferenceValue -> {
                        if (prefs[key] is Long?) {
                            preferenceStore.getLong(key).set(value.value)
                        }
                    }
                    is FloatPreferenceValue -> {
                        if (prefs[key] is Float?) {
                            preferenceStore.getFloat(key).set(value.value)
                        }
                    }
                    is StringPreferenceValue -> {
                        if (prefs[key] is String?) {
                            preferenceStore.saveRestored(preferenceStore.getString(key), value.value)
                        }
                    }
                    is BooleanPreferenceValue -> {
                        if (prefs[key] is Boolean?) {
                            preferenceStore.getBoolean(key).set(value.value)
                        }
                    }
                    is StringSetPreferenceValue -> {
                        if (prefs[key] is Set<*>?) {
                            val restored = restoreCategoriesPreference(
                                key,
                                value.value,
                                preferenceStore,
                                categoriesByBackupId,
                                exactCategoryIds,
                            )
                            if (!restored) {
                                // KMK -->
                                when (key) {
                                    SourcePreferences.PINNED_SOURCES_PREF_KEY ->
                                        restorePinnedSourcesPreference(
                                            key,
                                            value.value,
                                            preferenceStore,
                                            exact,
                                        )
                                    SourcePreferences.SAME_NAME_GROUPS_KEPT_APART_PREF_KEY -> {
                                        val preference = preferenceStore.getStringSet(key)
                                        // An app settings import can add a separation, but must not erase a local one.
                                        val keptApart = if (preferenceStore === this.preferenceStore) {
                                            preference.get() + value.value
                                        } else {
                                            value.value
                                        }
                                        preferenceStore.saveRestored(preference, keptApart)
                                    }
                                    else ->
                                        // KMK <--
                                        preferenceStore.saveRestored(preferenceStore.getStringSet(key), value.value)
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // KMK -->
                failed++
                // KMK <--
            }
        }
        return failed
    }

    // KMK -->
    private suspend fun <T> PreferenceStore.saveRestored(preference: Preference<T>, value: T) {
        if (this is DatabaseBackedPreferenceStore && preference.key() in DatabaseBackedPreferenceStore.MOVED_KEYS) {
            check(isReadable(preference.key()))
            check(withContext(Dispatchers.IO) { preference.commit(value) })
        } else {
            preference.set(value)
        }
    }
    // KMK <--

    private fun restoreCategoriesPreference(
        key: String,
        value: Set<String>,
        preferenceStore: PreferenceStore,
        categoriesByBackupId: Map<String, Category>,
        exactCategoryIds: Set<String>,
    ): Boolean {
        val categoryPreferences = LibraryPreferences.categoryPreferenceKeys + DownloadPreferences.categoryPreferenceKeys
        if (key !in categoryPreferences) return false

        val ids = value.mapNotNull { categoriesByBackupId[it]?.id?.toString() }

        if (DrivePreferences.isCategoryRule(key) && exactCategoryIds.isNotEmpty() &&
            ids.size == value.size && exactCategoryIds.containsAll(ids)
        ) {
            val preference = preferenceStore.getStringSet(key)
            val current = preference.get()
            val updated = (current - exactCategoryIds) + ids
            if (updated != current) preference.set(updated)
        } else if (ids.isNotEmpty()) {
            preferenceStore.getStringSet(key) += ids
        }
        return true
    }

    private fun restorePinnedSourcesPreference(
        key: String,
        value: Set<String>,
        preferenceStore: PreferenceStore,
        exact: Boolean,
    ) {
        if (value.isEmpty() && !exact) return

        val valueToSet = EXHMigrations.migrateSourceIds(value)
        preferenceStore.getStringSet(key).set(valueToSet)
    }

    // KMK -->
    companion object {
        /** App settings that [restorePreferences] always leaves as they are on this device. */
        internal fun staysOnDevice(key: String): Boolean =
            TrackPreferences.isDeviceSession(key) ||
                SyncPreferences.isDriveAuthorizationPreference(key) ||
                exh.recs.matching.GroupJoinConfirmations.isOwnershipPreference(key) ||
                Preference.isAppState(key) ||
                key == DatabaseBackedPreferenceStore.PREVIEW_KEY
    }
    // KMK <--
}
