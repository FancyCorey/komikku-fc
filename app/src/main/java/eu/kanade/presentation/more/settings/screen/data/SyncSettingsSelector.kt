package eu.kanade.presentation.more.settings.screen.data

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import eu.kanade.tachiyomi.data.sync.SyncDataJob
import kotlinx.coroutines.flow.update
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.components.LabeledCheckbox
import tachiyomi.presentation.core.components.LazyColumnWithAction
import tachiyomi.presentation.core.components.SectionCard
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

private val tasteOptions = BackupOptions.libraryOptions.filter { it.label == KMR.strings.taste_backup_option }
private val cloudLibraryOptions = BackupOptions.libraryOptions.filterNot {
    it.label == KMR.strings.local_tracker_backup_option || it.label == KMR.strings.taste_backup_option
}

class SyncSettingsSelector : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val model = rememberScreenModel { SyncSettingsSelectorModel() }
        val state by model.state.collectAsState()
        val scope = rememberCoroutineScope()

        Scaffold(
            topBar = {
                AppBar(
                    title = stringResource(SYMR.strings.pref_choose_what_to_sync),
                    navigateUp = navigator::pop,
                    scrollBehavior = it,
                )
            },
        ) { contentPadding ->
            LazyColumnWithAction(
                contentPadding = contentPadding,
                actionLabel = stringResource(MR.strings.action_close),
                actionEnabled = true,
                onClickAction = {
                    navigator.pop()
                },
            ) {
                item {
                    Text(
                        text = stringResource(KMR.strings.sync_settings_apply_immediately),
                        modifier = Modifier.padding(
                            horizontal = MaterialTheme.padding.extraLarge,
                            vertical = MaterialTheme.padding.small,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = stringResource(KMR.strings.sync_optional_features_compatibility),
                        modifier = Modifier.padding(horizontal = MaterialTheme.padding.extraLarge),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                item {
                    SectionCard(KMR.strings.sync_reading_options) {
                        TrackingSyncReviewEntry(
                            trackedMangaEnabled = state.trackedManga,
                            syncNow = model::syncNow,
                            scope = scope,
                        )
                        LabeledCheckbox(
                            label = stringResource(KMR.strings.sync_tracked_manga),
                            checked = state.trackedManga,
                            onCheckedChange = model::setTrackedManga,
                        )
                        Text(
                            text = stringResource(KMR.strings.sync_tracked_manga_summary),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = stringResource(KMR.strings.sync_local_tracking_file_backup),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                item {
                    SectionCard(MR.strings.label_library) {
                        Options(cloudLibraryOptions, state, model)
                    }
                }

                item {
                    SectionCard(KMR.strings.sync_recommendation_options) {
                        Options(tasteOptions, state, model)
                        Text(
                            text = stringResource(KMR.strings.sync_taste_profile_explanation),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        LabeledCheckbox(
                            label = stringResource(KMR.strings.sync_saved_for_you_pages),
                            checked = state.savedPages,
                            onCheckedChange = model::setSavedPages,
                        )
                        Text(
                            text = stringResource(KMR.strings.sync_saved_for_you_pages_summary),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                item {
                    SectionCard(MR.strings.label_settings) {
                        Options(BackupOptions.settingsOptions, state, model)
                    }
                }
            }
        }
    }

    @Composable
    private fun Options(
        options: List<BackupOptions.Entry>,
        state: SyncSettingsSelectorModel.State,
        model: SyncSettingsSelectorModel,
    ) {
        options.forEach { option ->
            LabeledCheckbox(
                label = stringResource(option.label),
                checked = option.getter(state.options),
                onCheckedChange = {
                    model.toggle(option.setter, it)
                },
                enabled = option.enabled(state.options),
            )
        }
    }
}

internal class SyncSettingsSelectorModel(
    val syncPreferences: SyncPreferences = Injekt.get(),
) : StateScreenModel<SyncSettingsSelectorModel.State>(
    with(syncPreferences.getSyncSettings()) {
        State(
            options = syncOptionsToBackupOptions(this),
            trackedManga = trackedManga,
            savedPages = savedPages,
        )
    },
) {
    fun toggle(setter: (BackupOptions, Boolean) -> BackupOptions, enabled: Boolean) {
        val settings = syncPreferences.getSyncSettings()
        val updatedOptions = setter(syncOptionsToBackupOptions(settings), enabled)
        syncPreferences.setSyncSettings(settings.withBackupOptions(updatedOptions))
        mutableState.update { it.copy(options = updatedOptions) }
    }

    fun setTrackedManga(enabled: Boolean) {
        syncPreferences.trackedMangaSyncEnabled().set(enabled)
        mutableState.update { it.copy(trackedManga = enabled) }
    }

    fun setSavedPages(enabled: Boolean) {
        syncPreferences.savedPagesSyncEnabled().set(enabled)
        mutableState.update { it.copy(savedPages = enabled) }
    }

    fun syncNow(context: Context) {
        SyncDataJob.startNow(context, manual = true)
    }

    @Immutable
    data class State(
        val options: BackupOptions = BackupOptions(),
        val trackedManga: Boolean = false,
        val savedPages: Boolean = false,
    ) companion object {
        private fun syncOptionsToBackupOptions(syncSettings: SyncSettings): BackupOptions {
            return BackupOptions(
                libraryEntries = syncSettings.libraryEntries,
                categories = syncSettings.categories,
                chapters = syncSettings.chapters,
                tracking = syncSettings.tracking,
                history = syncSettings.history,
                appSettings = syncSettings.appSettings,
                extensionStores = syncSettings.extensionStores,
                sourceSettings = syncSettings.sourceSettings,
                privateSettings = syncSettings.privateSettings,

                // SY -->
                customInfo = syncSettings.customInfo,
                readEntries = syncSettings.readEntries,
                savedSearchesFeeds = syncSettings.savedSearchesFeeds,
                // SY <--
                tasteProfile = syncSettings.tasteProfile,
                localTracker = false,
            )
        }

        private fun SyncSettings.withBackupOptions(backupOptions: BackupOptions): SyncSettings {
            return copy(
                libraryEntries = backupOptions.libraryEntries,
                categories = backupOptions.categories,
                chapters = backupOptions.chapters,
                tracking = backupOptions.tracking,
                history = backupOptions.history,
                appSettings = backupOptions.appSettings,
                extensionStores = backupOptions.extensionStores,
                sourceSettings = backupOptions.sourceSettings,
                privateSettings = backupOptions.privateSettings,

                // SY -->
                customInfo = backupOptions.customInfo,
                readEntries = backupOptions.readEntries,
                savedSearchesFeeds = backupOptions.savedSearchesFeeds,
                // SY <--
                tasteProfile = backupOptions.tasteProfile,
            )
        }
    }
}
