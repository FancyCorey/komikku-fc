package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.IntPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.matchBackupCategories
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import exh.EXHMigrations
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences

// KMK: preference IDs are local database IDs. Manga membership uses category order instead.
internal object DrivePreferences {
    private val keys = LibraryPreferences.categoryPreferenceKeys + DownloadPreferences.categoryPreferenceKeys

    fun translate(
        rows: List<BackupPreference>,
        from: List<BackupCategory>,
        to: List<BackupCategory>,
    ): List<BackupPreference> {
        val categories = from.groupBy { it.id }.mapValues { it.value.singleOrNull() }
        val matches = matchBackupCategories(from, to)
        fun target(id: Long) = categories[id]?.let { matches[it]?.id }
        return rows.mapNotNull { row ->
            if (row.key !in keys) return@mapNotNull row
            when (val value = row.value) {
                is IntPreferenceValue -> target(value.value.toLong())?.let { row.copy(value = IntPreferenceValue(it.toInt())) }
                is StringSetPreferenceValue -> {
                    val mapped = value.value.mapNotNull { it.toLongOrNull()?.let(::target)?.toString() }.toSet()
                    if (mapped.isEmpty()) null else row.copy(value = StringSetPreferenceValue(mapped))
                }
                else -> null
            }
        }
    }

    /** Whether restoring [incoming] would write it. A setting this device keeps to itself is never waited for. */
    fun restorable(saved: BackupPreference?, incoming: BackupPreference): Boolean =
        !PreferenceRestorer.staysOnDevice(incoming.key) &&
            (saved == null || saved.value::class == incoming.value::class)

    fun applied(actual: BackupPreference?, expected: BackupPreference): Boolean {
        if (actual == expected) return true
        if (expected.key == SourcePreferences.PINNED_SOURCES_PREF_KEY) {
            // Restoring replaces the old numbers of a few built-in sources.
            val pinned = expected.value as? StringSetPreferenceValue ?: return false
            return (actual?.value as? StringSetPreferenceValue)?.value.orEmpty() == EXHMigrations.migrateSourceIds(pinned.value)
        }
        if (expected.key !in keys && expected.key != SourcePreferences.SAME_NAME_GROUPS_KEPT_APART_PREF_KEY) return false
        val saved = actual?.value as? StringSetPreferenceValue ?: return false
        val wanted = expected.value as? StringSetPreferenceValue ?: return false
        return saved.value.containsAll(wanted.value)
    }
}
