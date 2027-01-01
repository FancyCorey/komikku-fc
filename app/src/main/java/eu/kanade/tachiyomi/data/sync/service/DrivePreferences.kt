package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.IntPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.matchBackupCategories
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import exh.EXHMigrations
import tachiyomi.domain.category.model.CategoryReadingMode
import tachiyomi.domain.category.model.CategoryReadingStatus
import tachiyomi.domain.category.model.CategoryUpdateInterval
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences

// KMK: preference IDs are local database IDs. Manga membership uses category order instead.
internal object DrivePreferences {
    private val keys = LibraryPreferences.categoryPreferenceKeys + DownloadPreferences.categoryPreferenceKeys
    private val categoryRuleFamilies = listOf(
        CategoryReadingMode.entries.map { "categories_reading_mode_${it.key}" },
        CategoryReadingStatus.entries.map { "categories_filled_by_status_${it.key}" },
        CategoryUpdateInterval.entries.map { "library_update_categories_${it.key}" },
    )
    private val categoryRuleKeys = categoryRuleFamilies.flatten().toSet()

    fun isCategoryRule(key: String): Boolean = key in categoryRuleKeys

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
                    when {
                        isCategoryRule(row.key) && value.value.isEmpty() && to.isNotEmpty() -> row
                        mapped.isEmpty() -> null
                        isCategoryRule(row.key) && from == to && mapped.size != value.value.size -> null
                        else -> row.copy(value = StringSetPreferenceValue(mapped))
                    }
                }
                else -> null
            }
        }
    }

    /** Merge one choice per category and rule family. A replica can clear only a category it captured. */
    fun mergeCategoryRules(base: Backup?, local: Backup, remote: Backup, categories: List<BackupCategory>): List<BackupPreference> {
        fun Backup.rules() = translate(backupPreferences.filter { isCategoryRule(it.key) }, backupCategories, categories)
            .mapNotNull { row -> (row.value as? StringSetPreferenceValue)?.let { row.key to it.value } }.toMap()

        fun Backup.scope() = matchBackupCategories(backupCategories, categories).values.mapTo(hashSetOf()) { it.id.toString() }

        val previous = base?.rules().orEmpty()
        val here = local.rules()
        val there = remote.rules()
        val localIds = local.scope()
        val remoteIds = remote.scope()
        fun Backup.ruleSizes() = backupPreferences.mapNotNull { row ->
            (row.value as? StringSetPreferenceValue)?.let { row.key to it.value.size }
        }.toMap()
        val localSizes = local.ruleSizes()
        val remoteSizes = remote.ruleSizes()
        return categoryRuleFamilies.flatMap { family ->
            val membersByKey = family.associateWith { linkedSetOf<String>() }
            for (category in categories) {
                val id = category.id.toString()
                val before = family.firstOrNull { id in previous[it].orEmpty() }
                fun choice(rows: Map<String, Set<String>>, scope: Set<String>, sizes: Map<String, Int>): String? {
                    val selected = family.firstOrNull { id in rows[it].orEmpty() }
                    if (selected != null || before == null) return selected
                    // An omitted or partially mapped old option cannot prove a clear.
                    val oldOption = rows[before]
                    return if (id in scope && oldOption != null && oldOption.size == sizes[before]) null else before
                }
                val left = choice(here, localIds, localSizes)
                val right = choice(there, remoteIds, remoteSizes)
                // As with other Drive settings, the shared choice wins a concurrent edit.
                val winner = if (right == before) left else right
                if (winner != null) membersByKey.getValue(winner).add(id)
            }
            membersByKey.mapNotNull { (key, members) ->
                // Emit empty sets for losing options so a recipient can remove its old choice.
                if (members.isEmpty() && key !in here && key !in there) null else BackupPreference(key, StringSetPreferenceValue(members))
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
        if (isCategoryRule(expected.key)) {
            val wanted = expected.value as? StringSetPreferenceValue ?: return false
            return (actual?.value as? StringSetPreferenceValue)?.value.orEmpty() == wanted.value
        }
        if (expected.key !in keys && expected.key != SourcePreferences.SAME_NAME_GROUPS_KEPT_APART_PREF_KEY) return false
        val saved = actual?.value as? StringSetPreferenceValue ?: return false
        val wanted = expected.value as? StringSetPreferenceValue ?: return false
        return saved.value.containsAll(wanted.value)
    }
}
