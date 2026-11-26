package eu.kanade.tachiyomi.data.backup.restore

import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.data.backup.models.Backup
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR

data class RestoreOptions(
    val libraryEntries: Boolean = true,
    val categories: Boolean = true,
    val appSettings: Boolean = true,
    val extensionStores: Boolean = true,
    val sourceSettings: Boolean = true,
    // SY -->
    val savedSearchesFeeds: Boolean = true,
    // SY <--
    // KMK -->
    val tasteProfile: Boolean = true,
    val localTracker: Boolean = true,
    // KMK <--
) {

    fun asBooleanArray() = booleanArrayOf(
        libraryEntries,
        categories,
        appSettings,
        extensionStores,
        sourceSettings,
        // SY -->
        savedSearchesFeeds,
        // SY <--
        // KMK -->
        tasteProfile,
        localTracker,
        // KMK <--
    )

    fun canRestore() =
        libraryEntries ||
            categories ||
            appSettings ||
            extensionStores ||
            sourceSettings /* SY --> */ ||
            savedSearchesFeeds /* SY <-- */ /* KMK --> */ ||
            tasteProfile /* KMK <-- */ ||
            localTracker

    internal fun restrictTo(available: RestoreOptions): RestoreOptions =
        options.fold(this) { selection, option ->
            if (option.getter(available)) selection else option.setter(selection, false)
        }

    companion object {
        internal fun availableIn(backup: Backup) = RestoreOptions(
            libraryEntries = backup.backupManga.isNotEmpty(),
            categories = backup.backupCategories.isNotEmpty(),
            appSettings = backup.backupPreferences.isNotEmpty(),
            extensionStores = backup.backupExtensionStores.isNotEmpty(),
            sourceSettings = backup.backupSourcePreferences.any { it.prefs.isNotEmpty() },
            savedSearchesFeeds = backup.backupSavedSearches.isNotEmpty() || backup.backupFeeds.isNotEmpty(),
            tasteProfile = with(backup) {
                backupMangaTastes.isNotEmpty() ||
                    backupTagTastes.isNotEmpty() ||
                    backupTagAliases.isNotEmpty() ||
                    backupDisabledRecommendationSources.isNotEmpty() ||
                    backupCrossSourceMangaLinks.isNotEmpty() ||
                    backupMangaSourceQualitySignals.isNotEmpty() ||
                    backupSeenMangaKeys.isNotEmpty() ||
                    backupCrossSourceGroupPrimaries.isNotEmpty() ||
                    backupCrossSourceIdentityDecisions.isNotEmpty() ||
                    backupAlternateSourceBridges.isNotEmpty() ||
                    backupAlternateSourceBridgeMappings.isNotEmpty() ||
                    backupSavedFocusModes.isNotEmpty()
            },
            localTracker = backup.backupLocalTrackedWorks.isNotEmpty(),
        )

        val options = persistentListOf(
            Entry(
                label = MR.strings.label_library,
                getter = RestoreOptions::libraryEntries,
                setter = { options, enabled -> options.copy(libraryEntries = enabled) },
            ),
            Entry(
                label = MR.strings.categories,
                getter = RestoreOptions::categories,
                setter = { options, enabled -> options.copy(categories = enabled) },
            ),
            Entry(
                label = MR.strings.app_settings,
                getter = RestoreOptions::appSettings,
                setter = { options, enabled -> options.copy(appSettings = enabled) },
            ),
            Entry(
                label = MR.strings.extensionStores,
                getter = RestoreOptions::extensionStores,
                setter = { options, enabled -> options.copy(extensionStores = enabled) },
            ),
            Entry(
                label = MR.strings.source_settings,
                getter = RestoreOptions::sourceSettings,
                setter = { options, enabled -> options.copy(sourceSettings = enabled) },
            ),
            // SY -->
            Entry(
                // KMK-->
                label = KMR.strings.saved_searches_feeds,
                // KMK <--
                getter = RestoreOptions::savedSearchesFeeds,
                setter = { options, enabled -> options.copy(savedSearchesFeeds = enabled) },
            ),
            // SY <--
            // KMK -->
            Entry(
                label = KMR.strings.taste_backup_option,
                getter = RestoreOptions::tasteProfile,
                setter = { options, enabled -> options.copy(tasteProfile = enabled) },
            ),
            Entry(
                label = KMR.strings.local_tracker_backup_option,
                getter = RestoreOptions::localTracker,
                setter = { options, enabled -> options.copy(localTracker = enabled) },
            ),
            // KMK <--
        )

        fun fromBooleanArray(array: BooleanArray) = RestoreOptions(
            libraryEntries = array[0],
            categories = array[1],
            appSettings = array[2],
            extensionStores = array[3],
            sourceSettings = array[4],
            // SY -->
            savedSearchesFeeds = array[5],
            // SY <--
            // KMK -->
            tasteProfile = array.getOrElse(6) { true },
            localTracker = array.getOrElse(7) { true },
            // KMK <--
        )
    }

    data class Entry(
        val label: StringResource,
        val getter: (RestoreOptions) -> Boolean,
        val setter: (RestoreOptions, Boolean) -> RestoreOptions,
    )
}
