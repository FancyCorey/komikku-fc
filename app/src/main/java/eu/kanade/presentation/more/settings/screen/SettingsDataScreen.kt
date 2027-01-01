package eu.kanade.presentation.more.settings.screen

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MultiChoiceSegmentedButtonRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import com.google.zxing.client.android.Intents
import com.hippo.unifile.UniFile
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.presentation.components.ClearDataConfirmationDialog
import eu.kanade.presentation.components.SafArtifactCleanupDialog
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.presentation.more.settings.screen.SettingsSecurityScreen.PasswordDialog
import eu.kanade.presentation.more.settings.screen.data.CreateBackupScreen
import eu.kanade.presentation.more.settings.screen.data.DownloadSpaceScreen
import eu.kanade.presentation.more.settings.screen.data.OutsideLibraryCleanupDialog
import eu.kanade.presentation.more.settings.screen.data.RestoreBackupScreen
import eu.kanade.presentation.more.settings.screen.data.StorageInfo
import eu.kanade.presentation.more.settings.screen.data.SyncSettingsSelector
import eu.kanade.presentation.more.settings.screen.data.SyncTriggerOptionsScreen
import eu.kanade.presentation.more.settings.widget.BasePreferenceWidget
import eu.kanade.presentation.more.settings.widget.EditTextPreferenceWidget
import eu.kanade.presentation.more.settings.widget.PrefsHorizontalPadding
import eu.kanade.presentation.more.settings.widget.TrailingWidgetBuffer
import eu.kanade.presentation.util.relativeTimeSpanString
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.backup.create.BackupCreateJob
import eu.kanade.tachiyomi.data.backup.restore.BackupRestoreJob
import eu.kanade.tachiyomi.data.cache.CacheClearResult
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.cache.PagePreviewCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.OutsideLibraryDownloads
import eu.kanade.tachiyomi.data.export.LibraryExporter
import eu.kanade.tachiyomi.data.export.LibraryExporter.ExportOptions
import eu.kanade.tachiyomi.data.sync.SyncDataJob
import eu.kanade.tachiyomi.data.sync.SyncManager
import eu.kanade.tachiyomi.data.sync.service.DriveRemovalGuard
import eu.kanade.tachiyomi.data.sync.service.GoogleDriveService
import eu.kanade.tachiyomi.data.sync.service.GoogleDriveSyncService
import eu.kanade.tachiyomi.ui.setting.track.GoogleDriveLoginActivity
import eu.kanade.tachiyomi.util.export.SafArtifactOutcome
import eu.kanade.tachiyomi.util.export.SafExportCoordinator
import eu.kanade.tachiyomi.util.system.DeviceUtil
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.backup.service.BackupPreferences
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.inTreeOrder
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.storage.service.StorageManager.Companion.allowAccessStorage
import tachiyomi.domain.storage.service.StorageManager.Companion.directoryAccessible
import tachiyomi.domain.storage.service.StoragePreferences
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.components.LabeledCheckbox
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

@Composable
internal fun rememberCacheReadableSize(refresh: Int, read: () -> String): String? {
    val result by produceState<Pair<Int, String?>?>(initialValue = null, key1 = refresh) {
        val size = try {
            withIOContext { read() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A size estimate is optional. Keep the clear action available.
            null
        }
        value = refresh to size
    }
    return result?.takeIf { it.first == refresh }?.second
}

object SettingsDataScreen : SearchableSettings {
    @Suppress("unused")
    private fun readResolve(): Any = SettingsDataScreen

    val restorePreferenceKeyString = MR.strings.label_backup
    const val HELP_URL = "https://komikku-app.github.io/docs/faq/storage"

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = MR.strings.label_data_storage

    @Composable
    override fun RowScope.AppBarAction() {
        val uriHandler = LocalUriHandler.current
        IconButton(onClick = { uriHandler.openUri(HELP_URL) }) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                contentDescription = stringResource(MR.strings.onboarding_storage_help_action), // KMK: storage FAQ
            )
        }
    }

    @Composable
    override fun getPreferences(): List<Preference> {
        val backupPreferences = Injekt.get<BackupPreferences>()
        val storagePreferences = Injekt.get<StoragePreferences>()

        val syncPreferences = remember { Injekt.get<SyncPreferences>() }
        val syncService by syncPreferences.syncService.collectAsState()

        return persistentListOf(
            getStorageLocationPref(storagePreferences = storagePreferences),
            Preference.PreferenceItem.InfoPreference(stringResource(MR.strings.pref_storage_location_info)),

            getBackupAndRestoreGroup(
                backupPreferences = backupPreferences,
                // KMK
                storageDirPref = storagePreferences.baseStorageDirectory,
            ),
            getDataGroup(),
            getExportGroup(),
        ) +
            // SY -->
            getSyncPreferences(syncPreferences = syncPreferences, syncService = syncService)
        // SY <--
    }

    @Composable
    fun storageLocationPicker(
        storageDirPref: tachiyomi.core.common.preference.Preference<String>,
    ): ManagedActivityResultLauncher<Uri?, Uri?> {
        val context = LocalContext.current

        return rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocumentTree(),
        ) { uri ->
            if (uri != null) {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION

                // For some reason InkBook devices do not implement the SAF properly. Persistable URI grants do not
                // work. However, simply retrieving the URI and using it works fine for these devices. Access is not
                // revoked after the app is closed or the device is restarted.
                // This also holds for some Samsung devices. Thus, we simply execute inside of a try-catch block and
                // ignore the exception if it is thrown.
                try {
                    context.contentResolver.takePersistableUriPermission(uri, flags)
                } catch (e: SecurityException) {
                    logcat(LogPriority.ERROR, e)
                    context.toast(MR.strings.file_picker_uri_permission_unsupported)
                }

                UniFile.fromUri(context, uri)?.let {
                    storageDirPref.set("") // Trigger recompose
                    storageDirPref.set(it.uri.toString())
                }
            }
        }
    }

    @Composable
    fun storageLocationText(
        storageDirPref: tachiyomi.core.common.preference.Preference<String>,
    ): String {
        val context = LocalContext.current
        val storageDir by storageDirPref.collectAsState()

        // KMK -->
        var locationValid by remember(storageDir) {
            mutableStateOf(directoryAccessible(context, storageDir))
        }

        LaunchedEffect(storageDir) {
            storageDirPref.changes()
                .collectLatest {
                    locationValid = directoryAccessible(context, storageDir)
                }
        }

        if (!locationValid) {
            // KMK <--
            return stringResource(MR.strings.no_location_set)
        }

        return stringResource(MR.strings.storage_location_configured)
    }

    @Composable
    private fun getStorageLocationPref(
        storagePreferences: StoragePreferences,
    ): Preference.PreferenceItem.TextPreference {
        val context = LocalContext.current
        val pickStorageLocation = storageLocationPicker(storagePreferences.baseStorageDirectory)

        // KMK -->
        val storagePref = storagePreferences.baseStorageDirectory
        // KMK <--

        return Preference.PreferenceItem.TextPreference(
            title = stringResource(MR.strings.pref_storage_location),
            subtitle = storageLocationText(/* KMK --> */storagePref/* KMK <-- */),
            onClick = {
                try {
                    // KMK -->
                    allowAccessStorage(context, storagePref) {
                        // KMK <--
                        pickStorageLocation.launch(null)
                    }
                } catch (_: Exception) {
                    context.toast(MR.strings.file_picker_error)
                }
            },
        )
    }

    @Composable
    private fun getBackupAndRestoreGroup(
        backupPreferences: BackupPreferences,
        // KMK
        storageDirPref: tachiyomi.core.common.preference.Preference<String>,
    ): Preference.PreferenceGroup {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow

        val lastAutoBackup by backupPreferences.lastAutoBackupTimestamp.collectAsState()
        // KMK --> automatic backups can't run without a storage location, so say so instead of showing only the schedule
        val backupInterval by backupPreferences.backupInterval.collectAsState()
        val storageDir by storageDirPref.collectAsState()
        val storageAccessible = remember(storageDir) { directoryAccessible(context, storageDir) }
        val automaticBackupsPaused = backupInterval > 0 && !storageAccessible
        // KMK <--

        val chooseBackup = rememberLauncherForActivityResult(
            object : ActivityResultContracts.OpenDocument() {
                override fun createIntent(context: Context, input: Array<String>): Intent {
                    val intent = super.createIntent(context, input)
                    return Intent.createChooser(intent, context.stringResource(MR.strings.file_select_backup))
                }
            },
        ) {
            if (it == null) {
                context.toast(MR.strings.file_null_uri_error)
                return@rememberLauncherForActivityResult
            }

            navigator.push(RestoreBackupScreen(it.toString()))
        }

        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.label_backup),
            preferenceItems = persistentListOf(
                // Manual actions
                Preference.PreferenceItem.CustomPreference(
                    title = stringResource(restorePreferenceKeyString),
                ) {
                    BasePreferenceWidget(
                        subcomponent = {
                            MultiChoiceSegmentedButtonRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(intrinsicSize = IntrinsicSize.Min)
                                    .padding(horizontal = PrefsHorizontalPadding),
                            ) {
                                SegmentedButton(
                                    modifier = Modifier.fillMaxHeight(),
                                    checked = false,
                                    onCheckedChange = { navigator.push(CreateBackupScreen()) },
                                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                                ) {
                                    Text(stringResource(MR.strings.pref_create_backup))
                                }
                                SegmentedButton(
                                    modifier = Modifier.fillMaxHeight(),
                                    checked = false,
                                    onCheckedChange = {
                                        if (!BackupRestoreJob.isRunning(context)) {
                                            if (DeviceUtil.isMiui && DeviceUtil.isMiuiOptimizationDisabled()) {
                                                context.toast(MR.strings.restore_miui_warning)
                                            }

                                            // no need to catch because it's wrapped with a chooser
                                            chooseBackup.launch(arrayOf("*/*"))
                                        } else {
                                            context.toast(MR.strings.restore_in_progress)
                                        }
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                                ) {
                                    Text(stringResource(MR.strings.pref_restore_backup))
                                }
                            }
                        },
                    )
                },

                // Automatic backups
                Preference.PreferenceItem.ListPreference(
                    preference = backupPreferences.backupInterval,
                    entries = persistentMapOf(
                        0 to stringResource(MR.strings.off),
                        1 to stringResource(MR.strings.update_1hour),
                        3 to stringResource(MR.strings.update_3hour),
                        6 to stringResource(MR.strings.update_6hour),
                        12 to stringResource(MR.strings.update_12hour),
                        24 to stringResource(MR.strings.update_24hour),
                        48 to stringResource(MR.strings.update_48hour),
                        168 to stringResource(MR.strings.update_weekly),
                    ),
                    title = stringResource(MR.strings.pref_backup_interval),
                    onValueChanged = {
                        BackupCreateJob.setupTask(context, it)
                        true
                    },
                ),
                Preference.PreferenceItem.InfoPreference(
                    // KMK -->
                    if (automaticBackupsPaused) {
                        stringResource(
                            KMR.strings.automatic_backup_paused_no_storage,
                            stringResource(MR.strings.last_auto_backup_info, relativeTimeSpanString(lastAutoBackup)),
                        )
                    } else {
                        // KMK <--
                        stringResource(MR.strings.last_auto_backup_info, relativeTimeSpanString(lastAutoBackup))
                    },
                ),
                Preference.PreferenceItem.InfoPreference(
                    stringResource(MR.strings.backup_info),
                ),
                // KMK -->
                Preference.PreferenceItem.SwitchPreference(
                    preference = backupPreferences.showRestoringProgressBanner,
                    title = stringResource(KMR.strings.pref_show_restoring_progress_banner),
                ),
                // KMK <--
            ),
        )
    }

    // A confirmed clear can finish after Settings has been closed and reopened.
    private val cacheCleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val chapterCacheRevision = mutableIntStateOf(0)
    private val pagePreviewCacheRevision = mutableIntStateOf(0)

    // KMK --> Kept here so turning the phone doesn't start the count again. Null when no cleanup is open.
    private class OutsideCleanup(val found: OutsideLibraryDownloads? = null)
    private val outsideCleanup = mutableStateOf<OutsideCleanup?>(null)

    private fun countOutsideLibrary(context: Context) {
        val cleanup = OutsideCleanup()
        val started = Injekt.get<DownloadManager>().countDownloadsOutsideLibrary { result ->
            // Closed meanwhile
            if (outsideCleanup.value !== cleanup) return@countDownloadsOutsideLibrary
            outsideCleanup.value = result.getOrNull()?.let(::OutsideCleanup)
            if (result.isFailure) context.toast(KMR.strings.outside_cleanup_failed)
        }
        if (started) outsideCleanup.value = cleanup else context.toast(R.string.kmk_download_cleanup_in_progress)
    }
    // KMK <--

    @Composable
    private fun getDataGroup(): Preference.PreferenceGroup {
        val navigator = LocalNavigator.currentOrThrow // KMK
        // KMK -->
        val context = LocalContext.current.applicationContext
        outsideCleanup.value?.let { cleanup ->
            OutsideLibraryCleanupDialog(
                found = cleanup.found,
                onConfirm = {
                    outsideCleanup.value = null
                    Injekt.get<DownloadManager>().startOutsideLibraryCleanup(it)
                },
                onDismiss = { outsideCleanup.value = null },
            )
        }
        // KMK <--
        return storageCleanupGroup(
            libraryPreferences = remember { Injekt.get<LibraryPreferences>() },
            chapterCache = remember { lazy { Injekt.get<ChapterCache>() } },
            pagePreviewCache = remember { lazy { Injekt.get<PagePreviewCache>() } },
            onDeleteOutsideLibrary = { countOutsideLibrary(context) },
            // KMK -->
            // Full width on tablets: manga open from it
            onOpenDownloadSpace = { (navigator.parent ?: navigator).push(DownloadSpaceScreen()) },
            // KMK <--
        )
    }

    @Composable
    internal fun storageCleanupGroup(
        libraryPreferences: LibraryPreferences,
        chapterCache: Lazy<ChapterCache>,
        pagePreviewCache: Lazy<PagePreviewCache>,
        onDeleteOutsideLibrary: () -> Unit,
        // KMK -->
        onOpenDownloadSpace: () -> Unit = {},
        // KMK <--
    ): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = androidx.compose.ui.res.stringResource(R.string.kmk_cleanup_storage),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.CustomPreference(
                    title = stringResource(MR.strings.pref_storage_usage),
                ) {
                    BasePreferenceWidget(
                        subcomponent = {
                            StorageInfo(
                                modifier = Modifier.padding(horizontal = PrefsHorizontalPadding),
                            )
                        },
                    )
                },

                // KMK -->
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(KMR.strings.download_space_title),
                    subtitle = stringResource(KMR.strings.download_space_summary),
                    onClick = onOpenDownloadSpace,
                ),
                // KMK <--
                Preference.PreferenceItem.TextPreference(
                    title = androidx.compose.ui.res.stringResource(R.string.kmk_cleanup_delete_outside),
                    subtitle = stringResource(KMR.strings.outside_cleanup_summary),
                    onClick = onDeleteOutsideLibrary,
                ),
                cachePreference(
                    title = stringResource(MR.strings.pref_clear_chapter_cache),
                    message = androidx.compose.ui.res.stringResource(R.string.kmk_cleanup_chapter_cache_message),
                    revision = chapterCacheRevision,
                    readSize = { chapterCache.value.readableSize },
                    clear = { chapterCache.value.clearWithResult() },
                ),
                // SY -->
                cachePreference(
                    title = stringResource(SYMR.strings.pref_clear_page_preview_cache),
                    message = androidx.compose.ui.res.stringResource(R.string.kmk_cleanup_page_preview_cache_message),
                    revision = pagePreviewCacheRevision,
                    readSize = { pagePreviewCache.value.readableSize },
                    clear = { pagePreviewCache.value.clearWithResult() },
                ),
                // SY <--
                Preference.PreferenceItem.SwitchPreference(
                    preference = libraryPreferences.autoClearChapterCache,
                    title = stringResource(MR.strings.pref_auto_clear_chapter_cache),
                ),
            ),
        )
    }

    @Composable
    private fun cachePreference(
        title: String,
        message: String,
        revision: MutableIntState,
        readSize: () -> String,
        clear: () -> CacheClearResult,
    ): Preference.PreferenceItem.TextPreference {
        val context = LocalContext.current.applicationContext
        val size = rememberCacheReadableSize(revision.intValue, readSize)
        var showConfirmation by rememberSaveable { mutableStateOf(false) }

        if (showConfirmation) {
            ClearDataConfirmationDialog(
                title = title,
                message = message,
                onDismissRequest = { showConfirmation = false },
                onClear = {
                    cacheCleanupScope.launch {
                        val result = try {
                            clear()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            logcat(LogPriority.ERROR, e)
                            CacheClearResult(deleted = 0, incomplete = true)
                        }
                        withUIContext {
                            revision.intValue++
                            when {
                                !result.incomplete ->
                                    context.toast(context.stringResource(MR.strings.cache_deleted, result.deleted))
                                result.deleted > 0 -> context.toast(R.string.kmk_cleanup_cache_partial)
                                else -> context.toast(MR.strings.cache_delete_error)
                            }
                        }
                    }
                },
            )
        }

        return Preference.PreferenceItem.TextPreference(
            title = title,
            subtitle = size?.let { stringResource(MR.strings.used_cache, it) },
            onClick = { showConfirmation = true },
        )
    }

    @Composable
    private fun getExportGroup(): Preference.PreferenceGroup {
        var showDialog by remember { mutableStateOf(false) }
        var exportOptions by remember {
            mutableStateOf(
                ExportOptions(
                    includeTitle = true,
                    includeAuthor = true,
                    includeArtist = true,
                ),
            )
        }

        val context = LocalContext.current
        // CSV export
        // lifecycle ownership moved off this Composable's `remember`/`rememberCoroutineScope()` and
        // onto `SettingsDataScreenModel` (screenModelScope-owned). `SettingsDataScreen` is itself a
        // Voyager `Screen` (`SearchableSettings : Screen`, pushed via the settings navigator) rather
        // than a bare stateless object rendered inline -- `rememberScreenModel` therefore correctly
        // scopes this model's lifetime to that Screen staying on the back stack, exactly like every
        // other CreateDocument writer in this app (TopPicksScreen, RatedMangaScreen,
        // BrowsePersonalRecommendationsTab, ExtensionDetailsScreen, ExtensionsTab, CreateBackupScreen).
        // There is no "stateless settings object" exception left: this route now has a real
        // lifecycle-safe owner like every other route.
        val screenModel = rememberScreenModel { SettingsDataScreenModel() }
        val exportCleanupOffer by screenModel.exportCoordinator.cleanupOffer.collectAsState()
        val getFavorites = remember { Injekt.get<GetFavorites>() }
        val getCategories = remember { Injekt.get<GetCategories>() }
        val getLibraryManga = remember { Injekt.get<GetLibraryManga>() }
        var favorites by remember { mutableStateOf<List<Manga>?>(null) }
        var categories by remember { mutableStateOf<List<Category>>(emptyList()) }
        var categoryIdsByManga by remember { mutableStateOf<Map<Long, Set<Long>>?>(null) }
        var loadAttempt by remember { mutableIntStateOf(0) }
        var loadFailed by remember { mutableStateOf(false) }
        LaunchedEffect(loadAttempt) {
            loadFailed = false
            try {
                val loadedFavorites = getFavorites.await()
                favorites = loadedFavorites
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                loadFailed = true
            }
        }
        LaunchedEffect(showDialog) {
            if (!showDialog) return@LaunchedEffect
            try {
                categories = getCategories.await().inTreeOrder().filterNot(Category::isSystemCategory)
                val library = getLibraryManga.await()
                favorites = library.map { it.manga }
                categoryIdsByManga = library.associate { item ->
                    item.id to item.categories.filterNot { it == Category.UNCATEGORIZED_ID }.toSet()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showDialog = false
                context.toast(KMR.strings.library_export_failed)
            }
        }

        // The favorite
        // list and export options are snapshotted into `screenModel.exportSnapshot` at the same
        // ColumnSelectionDialog confirm click that launches the picker (the last point before the
        // external CreateDocument boundary), not re-read from live `favorites`/`exportOptions` state
        // inside the launcher callback after the picker returns -- mirroring the Phase 1 bulk-export
        // selection-snapshot fix.
        // The operation is reserved
        // at the ColumnSelectionDialog confirm click, before the picker launches -- see onConfirm below.
        var exportPendingOperationId by rememberSaveable { mutableStateOf<String?>(null) }
        val saveFileLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("text/csv"),
        ) { uri ->
            val operationId = exportPendingOperationId
            exportPendingOperationId = null
            if (operationId == null || !screenModel.exportCoordinator.ownsReservation(operationId)) {
                if (uri != null) context.toast(eu.kanade.tachiyomi.R.string.kmk_export_picker_expired)
                return@rememberLauncherForActivityResult
            }
            val snapshot = screenModel.exportSnapshot
            screenModel.exportSnapshot = null
            if (uri == null) {
                screenModel.exportCoordinator.cancelReservation(operationId)
                return@rememberLauncherForActivityResult
            }
            if (!screenModel.exportLibraryCsv(
                    context = context,
                    operationId = operationId,
                    uri = uri,
                    favorites = snapshot?.first.orEmpty(),
                    options = snapshot?.second ?: exportOptions,
                )
            ) {
                context.toast(eu.kanade.tachiyomi.R.string.kmk_export_picker_expired)
            }
        }

        val memberships = categoryIdsByManga
        if (showDialog && memberships != null) {
            ColumnSelectionDialog(
                options = exportOptions,
                categories = categories,
                onConfirm = { options ->
                    val operationId = screenModel.exportCoordinator.beginOperation()
                    if (operationId == null) {
                        context.toast(KMR.strings.saf_export_operation_pending)
                    } else {
                        exportOptions = options
                        val filteredFavorites = LibraryExporter.filterFavorites(
                            favorites = favorites.orEmpty(),
                            scope = options.scope,
                            categoriesByManga = memberships,
                        )
                        screenModel.exportSnapshot = filteredFavorites to options.copy(scope = LibraryExporter.ExportScope.All)
                        exportPendingOperationId = operationId
                        val launched = screenModel.exportCoordinator.launchPicker(
                            operationId = operationId,
                            clearPending = {
                                exportPendingOperationId = null
                                screenModel.exportSnapshot = null
                            },
                        ) { saveFileLauncher.launch("komikku_library.csv") }
                        if (!launched) context.toast(eu.kanade.tachiyomi.R.string.kmk_export_picker_launch_failed)
                    }
                },
                onDismissRequest = { showDialog = false },
            )
        }

        // Keep incomplete files available for the exact-URI cleanup dialog.
        exportCleanupOffer?.let { offer ->
            SafArtifactCleanupDialog(
                context = context,
                offer = offer,
                successTitleRes = KMR.strings.extension_export_cleanup_title,
                successBodyRes = KMR.strings.generic_export_cleanup_success_body,
                incompleteTitleRes = KMR.strings.extension_export_cleanup_incomplete_title,
                incompleteBodyRes = KMR.strings.extension_export_cleanup_incomplete_body,
                removeRes = KMR.strings.extension_export_cleanup_remove,
                keepRes = KMR.strings.extension_export_cleanup_keep,
                removedRes = KMR.strings.extension_export_cleanup_removed,
                removeFailedRes = KMR.strings.extension_export_cleanup_failed,
                onRemoved = { screenModel.exportCoordinator.clear(offer.operationId) },
                onKept = { screenModel.exportCoordinator.clear(offer.operationId) },
                onDismissed = { screenModel.exportCoordinator.clear(offer.operationId) },
            )
        }

        // KMK --> v0.7.5: import recommendation bundle
        val navigator = LocalNavigator.currentOrThrow
        val importBundleLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetContent(),
        ) { uri ->
            if (uri != null) {
                navigator.push(exh.recs.share.RecommendationBundleImportScreen(uri.toString()))
            }
        }
        val importMangaBakaLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetContent(),
        ) { uri ->
            // Full width on tablets: manga open from it
            if (uri != null) {
                (navigator.parent ?: navigator).push(exh.mangabaka.MangaBakaImportScreen(uri.toString()))
            }
        }
        // KMK <--

        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.export),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.library_list),
                    enabled = !showDialog && (loadFailed || !favorites.isNullOrEmpty()),
                    subtitle = when {
                        loadFailed -> androidx.compose.ui.res.stringResource(R.string.kmk_csv_load_retry)
                        favorites == null || (showDialog && memberships == null) -> stringResource(MR.strings.loading)
                        favorites.isNullOrEmpty() -> androidx.compose.ui.res.stringResource(R.string.kmk_csv_empty_library)
                        else -> null
                    },
                    onClick = when {
                        loadFailed -> ({ loadAttempt++ })
                        favorites.isNullOrEmpty() -> null
                        else -> (
                            {
                                categoryIdsByManga = null
                                showDialog = true
                            }
                            )
                    },
                ),
                // KMK --> v0.7.5: import recommendation bundle
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(KMR.strings.rec_bundle_import_settings_title),
                    onClick = { importBundleLauncher.launch("application/json") },
                ),
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(KMR.strings.mangabaka_import_title),
                    subtitle = stringResource(KMR.strings.mangabaka_import_summary),
                    // Not every file app knows a .json file as one
                    onClick = { importMangaBakaLauncher.launch("*/*") },
                ),
                // KMK <--
            ),
        )
    }

    @Composable
    private fun ColumnSelectionDialog(
        options: ExportOptions,
        categories: List<Category>,
        onConfirm: (ExportOptions) -> Unit,
        onDismissRequest: () -> Unit,
    ) {
        var titleSelected by rememberSaveable { mutableStateOf(options.includeTitle) }
        var authorSelected by rememberSaveable { mutableStateOf(options.includeAuthor) }
        var artistSelected by rememberSaveable { mutableStateOf(options.includeArtist) }
        var scope by remember { mutableStateOf<LibraryExporter.ExportScope>(LibraryExporter.ExportScope.All) }

        @Composable
        fun ScopeChoice(label: String, selected: Boolean, prefix: String = "", onClick: () -> Unit) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(selected, role = Role.RadioButton, onClick = onClick),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(end = 12.dp))
                Text(text = "$prefix$label")
            }
        }

        AlertDialog(
            onDismissRequest = onDismissRequest,
            title = {
                Text(text = androidx.compose.ui.res.stringResource(R.string.kmk_csv_columns))
            },
            text = {
                Column(modifier = Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                    LabeledCheckbox(
                        label = stringResource(MR.strings.title),
                        checked = titleSelected,
                        onCheckedChange = { checked ->
                            titleSelected = checked
                            if (!checked) {
                                authorSelected = false
                                artistSelected = false
                            }
                        },
                    )
                    LabeledCheckbox(
                        label = stringResource(MR.strings.author),
                        checked = authorSelected,
                        onCheckedChange = { authorSelected = it },
                        enabled = titleSelected,
                    )
                    LabeledCheckbox(
                        label = stringResource(MR.strings.artist),
                        checked = artistSelected,
                        onCheckedChange = { artistSelected = it },
                        enabled = titleSelected,
                    )
                    Text(text = stringResource(KMR.strings.kmk_csv_category))
                    ScopeChoice(stringResource(MR.strings.all), scope == LibraryExporter.ExportScope.All) {
                        scope = LibraryExporter.ExportScope.All
                    }
                    ScopeChoice(stringResource(KMR.strings.kmk_csv_uncategorized), scope == LibraryExporter.ExportScope.Uncategorized) {
                        scope = LibraryExporter.ExportScope.Uncategorized
                    }
                    categories.forEach { category ->
                        val ids = buildSet {
                            add(category.id)
                            categories.filter { it.parentId == category.id }.forEach { add(it.id) }
                        }
                        val selected = scope is LibraryExporter.ExportScope.Category &&
                            (scope as LibraryExporter.ExportScope.Category).ids == ids
                        ScopeChoice(
                            label = category.name,
                            selected = selected,
                            prefix = if (category.parentId != null) "  " else "",
                        ) {
                            scope = LibraryExporter.ExportScope.Category(ids)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = titleSelected || authorSelected || artistSelected,
                    onClick = {
                        onConfirm(
                            ExportOptions(
                                includeTitle = titleSelected,
                                includeAuthor = authorSelected,
                                includeArtist = artistSelected,
                                scope = scope,
                            ),
                        )
                        onDismissRequest()
                    },
                ) {
                    Text(text = stringResource(MR.strings.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRequest) {
                    Text(text = stringResource(MR.strings.action_cancel))
                }
            },
        )
    }

    // SY -->
    @Composable
    private fun getSyncPreferences(syncPreferences: SyncPreferences, syncService: Int): List<Preference> {
        val context = LocalContext.current
        return listOf(
            Preference.PreferenceGroup(
                title = stringResource(SYMR.strings.pref_sync_service_category),
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.ListPreference(
                        preference = syncPreferences.syncService,
                        entries = persistentMapOf(
                            SyncManager.SyncService.NONE.value to stringResource(MR.strings.off),
                            SyncManager.SyncService.SYNCYOMI.value to stringResource(SYMR.strings.syncyomi),
                            SyncManager.SyncService.GOOGLE_DRIVE.value to stringResource(SYMR.strings.google_drive),
                            // KMK -->
                            SyncManager.SyncService.WEB_DAV.value to stringResource(KMR.strings.web_dav),
                            // KMK <--
                        ),
                        title = stringResource(SYMR.strings.pref_sync_service),
                        onValueChanged = {
                            // KMK -->
                            if (it != SyncManager.SyncService.NONE.value) {
                                SyncDataJob.setupTask(context)
                            } else {
                                SyncDataJob.setupTask(context, prefInterval = 0)
                            }
                            // KMK <--
                            true
                        },
                    ),
                ),
            ),
        ) + getSyncServicePreferences(syncPreferences, syncService)
    }

    @Composable
    private fun getSyncServicePreferences(syncPreferences: SyncPreferences, syncService: Int): List<Preference> {
        val syncServiceType = SyncManager.SyncService.fromInt(syncService)

        val basePreferences = getBasePreferences(syncServiceType, syncPreferences)

        return if (syncServiceType != SyncManager.SyncService.NONE) {
            basePreferences + getAdditionalPreferences(syncPreferences)
        } else {
            basePreferences
        }
    }

    @Composable
    private fun getBasePreferences(
        syncServiceType: SyncManager.SyncService,
        syncPreferences: SyncPreferences,
    ): List<Preference> {
        val navigator = LocalNavigator.currentOrThrow
        val preferences = when (syncServiceType) {
            SyncManager.SyncService.NONE -> emptyList()
            SyncManager.SyncService.SYNCYOMI -> getSelfHostPreferences(syncPreferences)
            SyncManager.SyncService.GOOGLE_DRIVE -> getGoogleDrivePreferences()
            // KMK -->
            SyncManager.SyncService.WEB_DAV -> getWebDavPreferences(syncPreferences)
            // KMK <--
        }

        if (BuildConfig.KMK_DRIVE_READ_ONLY && syncServiceType == SyncManager.SyncService.GOOGLE_DRIVE) {
            return preferences
        }
        return if (syncServiceType != SyncManager.SyncService.NONE) {
            preferences + Preference.PreferenceItem.TextPreference(
                title = stringResource(SYMR.strings.pref_choose_what_to_sync),
                onClick = {
                    navigator.push(SyncSettingsSelector())
                },
            )
        } else {
            preferences
        }
    }

    @Composable
    private fun getAdditionalPreferences(syncPreferences: SyncPreferences): List<Preference> {
        if (
            BuildConfig.KMK_DRIVE_READ_ONLY &&
            SyncManager.SyncService.fromInt(syncPreferences.syncService.get()) == SyncManager.SyncService.GOOGLE_DRIVE
        ) {
            val context = LocalContext.current
            return listOf(
                Preference.PreferenceItem.TextPreference(
                    title = androidx.compose.ui.res.stringResource(R.string.kmk_drive_check),
                    subtitle = androidx.compose.ui.res.stringResource(R.string.kmk_drive_check_summary),
                    onClick = {
                        if (!SyncDataJob.isRunning(context)) {
                            SyncDataJob.startNow(context, manual = true)
                        } else {
                            context.toast(SYMR.strings.sync_in_progress)
                        }
                    },
                ),
            )
        }
        return listOf(
            getSyncNowPref(syncPreferences),
            getAutomaticSyncGroup(syncPreferences),
            // KMK -->
            Preference.PreferenceItem.SwitchPreference(
                preference = syncPreferences.showSyncingProgressBanner,
                title = stringResource(KMR.strings.pref_show_syncing_progress_banner),
            ),
            // KMK <--
        )
    }

    @Composable
    private fun getGoogleDrivePreferences(): List<Preference> {
        val context = LocalContext.current
        val googleDriveSync = remember { Injekt.get<GoogleDriveService>() }
        val syncPreferences = remember { Injekt.get<SyncPreferences>() }
        val connectedAccount by syncPreferences.googleDriveAccount.collectAsState()
        val scope = rememberCoroutineScope()
        var showDisconnectDialog by rememberSaveable { mutableStateOf(false) }
        val busyMessage = androidx.compose.ui.res.stringResource(R.string.kmk_google_drive_disconnect_busy)
        if (showDisconnectDialog) {
            AlertDialog(
                onDismissRequest = { showDisconnectDialog = false },
                title = { Text(androidx.compose.ui.res.stringResource(R.string.kmk_google_drive_disconnect)) },
                text = { Text(androidx.compose.ui.res.stringResource(R.string.kmk_google_drive_disconnect_prompt)) },
                dismissButton = {
                    TextButton(onClick = { showDisconnectDialog = false }) { Text(stringResource(MR.strings.action_cancel)) }
                },
                confirmButton = {
                    TextButton(onClick = {
                        showDisconnectDialog = false
                        scope.launch {
                            if (!googleDriveSync.disconnect()) context.toast(busyMessage)
                        }
                    }) { Text(androidx.compose.ui.res.stringResource(R.string.kmk_google_drive_disconnect)) }
                },
            )
        }
        val signInAvailable = googleDriveSync.isSignInAvailable()
        val signInUnavailableMessage = androidx.compose.ui.res.stringResource(
            if (BuildConfig.GOOGLE_DRIVE_SYNC_ENABLED) {
                R.string.kmk_google_drive_play_services_required
            } else {
                R.string.kmk_google_drive_sign_in_unavailable
            },
        )
        return buildList {
            add(
                Preference.PreferenceItem.TextPreference(
                    title = if (connectedAccount.isBlank()) {
                        stringResource(SYMR.strings.pref_google_drive_sign_in)
                    } else {
                        androidx.compose.ui.res.stringResource(R.string.kmk_google_drive_reconnect_title)
                    },
                    subtitle = if (signInAvailable) connectedAccount.takeIf(String::isNotBlank) else signInUnavailableMessage,
                    onClick = if (signInAvailable) {
                        { context.startActivity(Intent(context, GoogleDriveLoginActivity::class.java)) }
                    } else {
                        null
                    },
                ),
            )
            if (connectedAccount.isNotBlank()) {
                add(
                    Preference.PreferenceItem.TextPreference(
                        title = androidx.compose.ui.res.stringResource(R.string.kmk_google_drive_disconnect),
                        onClick = { showDisconnectDialog = true },
                    ),
                )
            }
            if (!BuildConfig.KMK_DRIVE_READ_ONLY) add(getGoogleDrivePurge())
        }
    }

    @Composable
    private fun getGoogleDrivePurge(): Preference.PreferenceItem.TextPreference {
        val scope = rememberCoroutineScope()
        val context = LocalContext.current
        val googleDriveSync = remember { GoogleDriveSyncService(context) }
        var showPurgeDialog by remember { mutableStateOf(false) }

        if (showPurgeDialog) {
            PurgeConfirmationDialog(
                onConfirm = {
                    showPurgeDialog = false
                    scope.launch {
                        val result = googleDriveSync.deleteSyncDataFromGoogleDrive()
                        when (result) {
                            GoogleDriveSyncService.DeleteSyncDataStatus.NOT_INITIALIZED -> context.toast(
                                SYMR.strings.google_drive_not_signed_in,
                                duration = 5000,
                            )
                            GoogleDriveSyncService.DeleteSyncDataStatus.NO_FILES -> context.toast(
                                SYMR.strings.google_drive_sync_data_not_found,
                                duration = 5000,
                            )
                            GoogleDriveSyncService.DeleteSyncDataStatus.SUCCESS -> context.toast(
                                SYMR.strings.google_drive_sync_data_purged,
                                duration = 5000,
                            )
                            GoogleDriveSyncService.DeleteSyncDataStatus.ERROR -> context.toast(
                                SYMR.strings.google_drive_sync_data_purge_error,
                                duration = 10000,
                            )
                        }
                    }
                },
                onDismissRequest = { showPurgeDialog = false },
            )
        }

        return Preference.PreferenceItem.TextPreference(
            title = stringResource(SYMR.strings.pref_google_drive_purge_sync_data),
            onClick = { showPurgeDialog = true },
        )
    }

    @Composable
    private fun PurgeConfirmationDialog(
        onConfirm: () -> Unit,
        onDismissRequest: () -> Unit,
    ) {
        AlertDialog(
            onDismissRequest = onDismissRequest,
            title = { Text(text = stringResource(KMR.strings.wording_drive_delete_title)) },
            text = { Text(text = stringResource(KMR.strings.wording_drive_delete_message)) },
            dismissButton = {
                TextButton(onClick = onDismissRequest) {
                    Text(text = stringResource(MR.strings.action_cancel))
                }
            },
            confirmButton = {
                TextButton(onClick = onConfirm) {
                    Text(text = stringResource(KMR.strings.wording_drive_delete_confirm))
                }
            },
        )
    }

    @Composable
    private fun getSelfHostPreferences(syncPreferences: SyncPreferences): List<Preference> {
        val scope = rememberCoroutineScope()

        val qrScanLauncher = rememberLauncherForActivityResult(ScanContract()) {
            if (it.contents != null && it.contents.isNotEmpty()) {
                syncPreferences.clientAPIKey.set(it.contents)
            }
        }
        val context = LocalContext.current
        val scanOptions = remember {
            ScanOptions().apply {
                setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                setOrientationLocked(false)
                setPrompt(SYMR.strings.scan_qr_code.getString(context))
                addExtra(Intents.Scan.SCAN_TYPE, Intents.Scan.MIXED_SCAN)
            }
        }

        return listOf(
            Preference.PreferenceItem.EditTextPreference(
                preference = syncPreferences.clientHost,
                title = stringResource(SYMR.strings.pref_sync_host),
                subtitle = stringResource(SYMR.strings.pref_sync_host_summ),
                onValueChanged = { newValue ->
                    scope.launch {
                        // Trim spaces at the beginning and end, then remove trailing slash if present
                        val trimmedValue = newValue.trim()
                        val modifiedValue = trimmedValue.trimEnd { it == '/' }
                        syncPreferences.clientHost.set(modifiedValue)
                    }
                    true
                },
            ),
            Preference.PreferenceItem.CustomPreference(
                title = stringResource(SYMR.strings.pref_sync_api_key),
            ) {
                val values by syncPreferences.clientAPIKey.collectAsState()
                EditTextPreferenceWidget(
                    title = stringResource(SYMR.strings.pref_sync_api_key),
                    subtitle = stringResource(SYMR.strings.pref_sync_api_key_summ),
                    onConfirm = {
                        scope.launch {
                            syncPreferences.clientAPIKey.set(it)
                        }
                        true
                    },
                    icon = null,
                    value = values,
                    widget = {
                        IconButton(
                            onClick = { qrScanLauncher.launch(scanOptions) },
                            modifier = Modifier.padding(start = TrailingWidgetBuffer),
                        ) {
                            Icon(
                                Icons.Filled.QrCodeScanner,
                                contentDescription = stringResource(SYMR.strings.scan_qr_code),
                            )
                        }
                    },
                )
            },
        )
    }

    // KMK -->
    @Composable
    private fun getWebDavPreferences(syncPreferences: SyncPreferences): List<Preference> {
        val scope = rememberCoroutineScope()

        return listOf(
            Preference.PreferenceItem.EditTextPreference(
                preference = syncPreferences.webDavUrl,
                title = stringResource(KMR.strings.pref_webdav_url),
                subtitle = stringResource(KMR.strings.pref_webdav_url_summ),
                onValueChanged = { newValue ->
                    scope.launch {
                        syncPreferences.webDavUrl.set(newValue.trim())
                    }
                    true
                },
            ),
            Preference.PreferenceItem.EditTextPreference(
                preference = syncPreferences.webDavUsername,
                title = stringResource(KMR.strings.pref_webdav_username),
                subtitle = stringResource(KMR.strings.pref_webdav_username_summ),
                onValueChanged = { newValue ->
                    scope.launch {
                        syncPreferences.webDavUsername.set(newValue.trim())
                    }
                    true
                },
            ),
            run {
                var dialogOpen by remember { mutableStateOf(false) }
                if (dialogOpen) {
                    PasswordDialog(
                        onDismissRequest = { dialogOpen = false },
                        onReturnPassword = { password ->
                            dialogOpen = false
                            scope.launch {
                                syncPreferences.webDavPassword.set(password.replace("\n", ""))
                            }
                        },
                        title = KMR.strings.pref_webdav_password,
                    )
                }
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(KMR.strings.pref_webdav_password),
                    subtitle = stringResource(KMR.strings.pref_webdav_password_summ),
                    onClick = {
                        dialogOpen = true
                    },
                )
            },
            Preference.PreferenceItem.EditTextPreference(
                preference = syncPreferences.webDavFolder,
                title = stringResource(KMR.strings.pref_webdav_folder),
                subtitle = stringResource(KMR.strings.pref_webdav_folder_summ),
                onValueChanged = { newValue ->
                    scope.launch {
                        syncPreferences.webDavFolder.set(newValue.trim())
                    }
                    true
                },
            ),
        )
    }
    // KMK <--

    @Composable
    private fun getSyncNowPref(syncPreferences: SyncPreferences): Preference.PreferenceGroup {
        val context = LocalContext.current
        fun driveOwner(): String? {
            if (syncPreferences.syncService.get() != SyncManager.SyncService.GOOGLE_DRIVE.value) return null
            val account = syncPreferences.googleDriveAccount.get().takeIf { it.isNotBlank() } ?: return null
            return DriveRemovalGuard.owner(account, syncPreferences.uniqueDeviceID(), syncPreferences.getSyncSettings())
        }

        var review by remember { mutableStateOf<DriveRemovalGuard.Review?>(null) }
        review?.let { item ->
            AlertDialog(
                onDismissRequest = { review = null },
                title = { Text(androidx.compose.ui.res.stringResource(R.string.kmk_drive_review)) },
                text = { Text(androidx.compose.ui.res.stringResource(R.string.kmk_drive_removal_detail, item.here, item.cloud)) },
                dismissButton = {
                    TextButton(onClick = { review = null }) { Text(stringResource(MR.strings.action_cancel)) }
                },
                confirmButton = {
                    TextButton(onClick = {
                        review = null
                        val owner = driveOwner()
                        if (SyncDataJob.isRunning(context)) {
                            context.toast(SYMR.strings.sync_in_progress)
                        } else if (owner != null && DriveRemovalGuard.approve(owner, item)) {
                            SyncDataJob.startNow(context, manual = true)
                        } else {
                            review = owner?.let(DriveRemovalGuard::pending)
                        }
                    }) { Text(stringResource(SYMR.strings.pref_sync_now)) }
                },
            )
        }
        return Preference.PreferenceGroup(
            title = stringResource(SYMR.strings.pref_sync_now_group_title),
            preferenceItems = persistentListOf(
                getSyncOptionsPref(),
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(SYMR.strings.pref_sync_now),
                    subtitle = stringResource(SYMR.strings.pref_sync_now_subtitle),
                    onClick = {
                        if (!SyncDataJob.isRunning(context)) {
                            review = driveOwner()?.let(DriveRemovalGuard::pending)
                            if (review == null) SyncDataJob.startNow(context, manual = true)
                        } else {
                            context.toast(SYMR.strings.sync_in_progress)
                        }
                    },
                ),
            ),
        )
    }

    @Composable
    private fun getSyncOptionsPref(): Preference.PreferenceItem.TextPreference {
        val navigator = LocalNavigator.currentOrThrow
        return Preference.PreferenceItem.TextPreference(
            title = stringResource(SYMR.strings.pref_sync_options),
            subtitle = stringResource(SYMR.strings.pref_sync_options_summ),
            onClick = { navigator.push(SyncTriggerOptionsScreen()) },
        )
    }

    @Composable
    private fun getAutomaticSyncGroup(syncPreferences: SyncPreferences): Preference.PreferenceGroup {
        val context = LocalContext.current
        val syncIntervalPref = syncPreferences.syncInterval
        val lastSync by syncPreferences.lastSyncTimestamp.collectAsState()

        return Preference.PreferenceGroup(
            title = stringResource(SYMR.strings.pref_sync_automatic_category),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.ListPreference(
                    preference = syncIntervalPref,
                    entries = persistentMapOf(
                        0 to stringResource(MR.strings.off),
                        30 to stringResource(SYMR.strings.update_30min),
                        60 to stringResource(SYMR.strings.update_1hour),
                        180 to stringResource(SYMR.strings.update_3hour),
                        360 to stringResource(MR.strings.update_6hour),
                        720 to stringResource(MR.strings.update_12hour),
                        1440 to stringResource(MR.strings.update_24hour),
                        2880 to stringResource(MR.strings.update_48hour),
                        10080 to stringResource(MR.strings.update_weekly),
                    ),
                    title = stringResource(SYMR.strings.pref_sync_interval),
                    onValueChanged = {
                        SyncDataJob.setupTask(context, prefInterval = it)
                        true
                    },
                ),
                Preference.PreferenceItem.InfoPreference(
                    stringResource(SYMR.strings.last_synchronization, relativeTimeSpanString(lastSync)),
                ),
            ),
        )
    }
    // SY <--
}

// Real lifecycle owner
// for the library CSV export route -- screenModelScope-scoped, not Composable-`remember`-owned.
// `SettingsDataScreen` (the enclosing `object`) is itself the `Screen` this model is scoped to (see
// `SearchableSettings : Screen`), so this model's lifetime matches every other CreateDocument writer
// in the app: it survives recomposition and stays alive for as long as the Data & Storage settings
// screen remains on the navigation back stack, and is disposed only when that screen is popped --
// the same guarantee `CreateBackupScreenModel`/`ExtensionsScreenModel`/`ExtensionDetailsScreenModel`
// already have.
private class SettingsDataScreenModel : ScreenModel {
    internal var exportSnapshot: Pair<List<Manga>, ExportOptions>? = null
    val exportCoordinator = SafExportCoordinator()

    /**
     * [favorites] and [options] are captured by the caller (`getExportGroup`'s
     * `ColumnSelectionDialog` onConfirm) at the moment the export is confirmed, before the picker
     * opens -- never re-read from live Composable state here.
     */
    fun exportLibraryCsv(
        context: Context,
        operationId: String,
        uri: Uri,
        favorites: List<Manga>,
        options: ExportOptions,
    ): Boolean {
        if (!exportCoordinator.registerUri(operationId, uri)) return false
        screenModelScope.launch {
            val outcome = exportCoordinator.performWrite(operationId) {
                when (LibraryExporter.exportToCsv(context, uri, favorites, options)) {
                    LibraryExporter.ExportOutcome.Success -> SafArtifactOutcome.SUCCESS
                    LibraryExporter.ExportOutcome.Empty -> SafArtifactOutcome.PARTIAL_OR_EMPTY
                    LibraryExporter.ExportOutcome.WriteFailed -> SafArtifactOutcome.FAILED
                }
            }
            exportCoordinator.finishLibraryCsv(operationId, outcome)
            withUIContext {
                when (outcome) {
                    SafArtifactOutcome.SUCCESS -> context.toast(MR.strings.library_exported)
                    SafArtifactOutcome.FAILED -> context.toast(KMR.strings.library_export_failed)
                    SafArtifactOutcome.PARTIAL_OR_EMPTY, SafArtifactOutcome.CANCELLED, SafArtifactOutcome.IN_PROGRESS, SafArtifactOutcome.UNRESOLVED -> Unit
                }
            }
        }
        return true
    }
}

// KMK: successful library exports have no cleanup dialog to release the reservation.
internal fun SafExportCoordinator.finishLibraryCsv(id: String, outcome: SafArtifactOutcome) {
    if (outcome == SafArtifactOutcome.SUCCESS) clear(id)
}
