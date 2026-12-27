package eu.kanade.presentation.more.settings.screen

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.text.HtmlCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.extension.interactor.TrustExtension
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.source.service.SourcePreferences.DataSaver
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.components.ClearDataConfirmationDialog
import eu.kanade.presentation.crash.rememberCrashLogShareAction
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.presentation.more.settings.screen.advanced.ClearDatabaseScreen
import eu.kanade.presentation.more.settings.screen.debug.DebugInfoScreen
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.core.security.SecurityPreferences
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.library.MetadataUpdateJob
import eu.kanade.tachiyomi.data.updater.AppUpdateDownloadJob
import eu.kanade.tachiyomi.data.updater.AppUpdateJob
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.util.SilentExtensionUpdates
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.NetworkPreferences
import eu.kanade.tachiyomi.network.PREF_DOH_360
import eu.kanade.tachiyomi.network.PREF_DOH_ADGUARD
import eu.kanade.tachiyomi.network.PREF_DOH_ALIDNS
import eu.kanade.tachiyomi.network.PREF_DOH_CLOUDFLARE
import eu.kanade.tachiyomi.network.PREF_DOH_CONTROLD
import eu.kanade.tachiyomi.network.PREF_DOH_DNSPOD
import eu.kanade.tachiyomi.network.PREF_DOH_GOOGLE
import eu.kanade.tachiyomi.network.PREF_DOH_MULLVAD
import eu.kanade.tachiyomi.network.PREF_DOH_NJALLA
import eu.kanade.tachiyomi.network.PREF_DOH_QUAD101
import eu.kanade.tachiyomi.network.PREF_DOH_QUAD9
import eu.kanade.tachiyomi.network.PREF_DOH_SHECAN
import eu.kanade.tachiyomi.source.AndroidSourceManager
import eu.kanade.tachiyomi.ui.more.OnboardingScreen
import eu.kanade.tachiyomi.util.storage.DiskUtil
import eu.kanade.tachiyomi.util.system.GLUtil
import eu.kanade.tachiyomi.util.system.isDebugBuildType
import eu.kanade.tachiyomi.util.system.isReleaseBuildType
import eu.kanade.tachiyomi.util.system.isShizukuInstalled
import eu.kanade.tachiyomi.util.system.powerManager
import eu.kanade.tachiyomi.util.system.setDefaultSettings
import eu.kanade.tachiyomi.util.system.toast
import exh.debug.SettingsDebugScreen
import exh.log.EHLogLevel
import exh.pref.DelegateSourcePreferences
import exh.recs.bestversion.fixture.BestVersionPairedFixtureCommandState
import exh.recs.bestversion.fixture.BestVersionPairedFixtureMode
import exh.recs.bestversion.fixture.BestVersionPairedFixtureRuntime
import exh.recs.bridge.fixture.AlternateSourceReaderFixtureCommandState
import exh.recs.bridge.fixture.AlternateSourceReaderFixtureRuntime
import exh.recs.bridge.fixture.AlternateSourceReaderFixtureScenario
import exh.source.ExhPreferences
import exh.util.toAnnotatedString
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import logcat.LogPriority
import okhttp3.Headers
import tachiyomi.core.common.i18n.pluralStringResource
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withNonCancellableContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetAllManga
import tachiyomi.domain.manga.interactor.ResetViewerFlags
import tachiyomi.domain.release.service.AppUpdatePolicy
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.components.LabeledCheckbox
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

/** The manual cleanup may remove unmatched folders only after a successful chapter read. */
internal class AdvancedDownloadCleanup(private val chapters: GetChaptersByMangaId) {
    var foldersCleared = 0
    var lookupFailed = false
        private set

    suspend fun cleanKnownTitle(mangaId: Long, clean: suspend (List<Chapter>) -> Int) {
        val rows = chapters.awaitOrNull(mangaId)
        if (rows == null) {
            lookupFailed = true
            return
        }
        foldersCleared += clean(rows)
    }
}

/** WebView APIs run on the caller's UI thread. Only the filesystem work moves to IO. */
internal suspend fun clearWebViewStorage(
    dataDir: String?,
    delete: (File) -> Boolean = File::deleteRecursively,
    clearBrowserData: () -> Unit,
): Boolean {
    if (dataDir.isNullOrBlank()) return false
    clearBrowserData()
    return withIOContext {
        val parent = File(dataDir)
        val directory = File(parent, "app_webview")
        parent.isDirectory && parent.canRead() &&
            (!directory.exists() || (delete(directory) && !directory.exists()))
    }
}

object SettingsAdvancedScreen : SearchableSettings {
    private enum class BrowserDataToClear { COOKIES, WEBVIEW }

    private val webViewCleanupRunning = MutableStateFlow(false)

    @Suppress("unused")
    private fun readResolve(): Any = SettingsAdvancedScreen

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = MR.strings.pref_category_advanced

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow

        val basePreferences = remember { Injekt.get<BasePreferences>() }
        val networkPreferences = remember { Injekt.get<NetworkPreferences>() }
        val libraryPreferences = remember { Injekt.get<LibraryPreferences>() }
        // SY -->
        val downloadPreferences = remember { Injekt.get<DownloadPreferences>() }
        val exhPreferences = remember { Injekt.get<ExhPreferences>() }
        // SY <--

        return listOf(
            crashLogSharePreference(),
            /* SY --> Preference.PreferenceItem.SwitchPreference(
                preference = networkPreferences.verboseLogging,
                title = stringResource(MR.strings.pref_verbose_logging),
                subtitle = stringResource(MR.strings.pref_verbose_logging_summary),
                onValueChanged = {
                    context.toast(MR.strings.requires_app_restart)
                    true
                },
            ), SY <-- */
            Preference.PreferenceItem.TextPreference(
                title = stringResource(MR.strings.pref_debug_info),
                onClick = { navigator.push(DebugInfoScreen()) },
            ),
            Preference.PreferenceItem.TextPreference(
                title = stringResource(MR.strings.pref_onboarding_guide),
                onClick = { navigator.push(OnboardingScreen()) },
            ),
            Preference.PreferenceItem.TextPreference(
                title = stringResource(MR.strings.pref_manage_notifications),
                onClick = {
                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    }
                    context.startActivity(intent)
                },
            ),
            // KMK -->
            Preference.PreferenceItem.MultiSelectListPreference(
                preference = exhPreferences.appShouldAutoUpdate,
                entries = persistentMapOf(
                    AppUpdatePolicy.DEVICE_ONLY_ON_WIFI to stringResource(MR.strings.connected_to_wifi),
                    AppUpdatePolicy.DEVICE_NETWORK_NOT_METERED to stringResource(MR.strings.network_not_metered),
                    AppUpdatePolicy.DEVICE_CHARGING to stringResource(MR.strings.charging),
                    AppUpdatePolicy.DISABLE_AUTO_DOWNLOAD to stringResource(KMR.strings.auto_update_app_disable_auto_download),
                ),
                title = stringResource(KMR.strings.auto_update_app),
                subtitle = stringResource(MR.strings.restrictions),
                onValueChanged = {
                    // Post to event looper to allow the preference to be updated.
                    ContextCompat.getMainExecutor(context).execute { AppUpdateJob.setupTask(context) }
                    AppUpdateDownloadJob.cancelScheduled(context)
                    true
                },
            ),
            // KMK <--
            getBackgroundActivityGroup(),
            getDataGroup(),
            getNetworkGroup(networkPreferences = networkPreferences),
            getLibraryGroup(libraryPreferences = libraryPreferences),
            // SY -->
            getDownloadsGroup(downloadPreferences = downloadPreferences),
            // SY <--
            getReaderGroup(basePreferences = basePreferences),
            getExtensionsGroup(basePreferences = basePreferences),
            // SY -->
            // getDownloaderGroup(),
            getDataSaverGroup(),
            getDeveloperToolsGroup(),
            // SY <--
        )
    }

    @Composable
    internal fun crashLogSharePreference(
        exportCrashLogs: (suspend (Throwable?) -> Unit)? = null,
    ): Preference.PreferenceItem.TextPreference = Preference.PreferenceItem.TextPreference(
        title = stringResource(MR.strings.pref_dump_crash_logs),
        subtitle = stringResource(MR.strings.pref_dump_crash_logs_summary),
        onClick = rememberCrashLogShareAction(exportCrashLogs = exportCrashLogs),
    )

    @Composable
    private fun getBackgroundActivityGroup(): Preference.PreferenceGroup {
        val context = LocalContext.current
        val uriHandler = LocalUriHandler.current

        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.label_background_activity),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.pref_disable_battery_optimization),
                    subtitle = stringResource(MR.strings.pref_disable_battery_optimization_summary),
                    onClick = {
                        val packageName: String = context.packageName
                        if (!context.powerManager.isIgnoringBatteryOptimizations(packageName)) {
                            try {
                                @SuppressLint("BatteryLife")
                                val intent = Intent().apply {
                                    action = Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                                    data = "package:$packageName".toUri()
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(intent)
                            } catch (_: ActivityNotFoundException) {
                                context.toast(MR.strings.battery_optimization_setting_activity_not_found)
                            }
                        } else {
                            context.toast(MR.strings.battery_optimization_disabled)
                        }
                    },
                ),
                Preference.PreferenceItem.TextPreference(
                    title = "Don't kill my app!",
                    subtitle = stringResource(MR.strings.about_dont_kill_my_app),
                    onClick = { uriHandler.openUri("https://dontkillmyapp.com/") },
                ),
            ),
        )
    }

    @Composable
    private fun getDataGroup(): Preference.PreferenceGroup {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow

        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.label_data),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.pref_invalidate_download_cache),
                    subtitle = stringResource(MR.strings.pref_invalidate_download_cache_summary),
                    onClick = {
                        Injekt.get<DownloadCache>().invalidateCache()
                        context.toast(MR.strings.download_cache_invalidated)
                    },
                ),
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.pref_clear_database),
                    subtitle = stringResource(MR.strings.pref_clear_database_summary),
                    onClick = { navigator.push(ClearDatabaseScreen()) },
                ),
            ),
        )
    }

    private suspend fun clearWebViewData(context: Context) {
        val app = context.applicationContext
        val cleared = try {
            clearWebViewStorage(app.applicationInfo?.dataDir) {
                val webView = WebView(context)
                try {
                    webView.setDefaultSettings()
                    webView.clearCache(true)
                    webView.clearFormData()
                    webView.clearHistory()
                    webView.clearSslPreferences()
                } finally {
                    webView.destroy()
                }
                WebStorage.getInstance().deleteAllData()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR) { "WebView cleanup failed: " + e.javaClass.simpleName }
            false
        }
        app.toast(if (cleared) MR.strings.webview_data_deleted else MR.strings.cache_delete_error)
    }

    @Composable
    private fun getNetworkGroup(
        networkPreferences: NetworkPreferences,
    ): Preference.PreferenceGroup {
        val context = LocalContext.current
        val networkHelper = remember { Injekt.get<NetworkHelper>() }

        val scope = rememberCoroutineScope()
        val clearingWebView by webViewCleanupRunning.collectAsStateWithLifecycle()
        var pendingClear by rememberSaveable { mutableStateOf<BrowserDataToClear?>(null) }

        // KMK -->
        when (pendingClear) {
            BrowserDataToClear.COOKIES -> ClearDataConfirmationDialog(
                title = stringResource(MR.strings.pref_clear_cookies),
                message = stringResource(KMR.strings.clear_all_browser_cookies_message),
                onDismissRequest = { pendingClear = null },
                onClear = {
                    networkHelper.cookieJar.removeAll()
                    context.toast(MR.strings.cookies_cleared)
                },
            )
            BrowserDataToClear.WEBVIEW -> ClearDataConfirmationDialog(
                title = stringResource(MR.strings.pref_clear_webview_data),
                message = stringResource(KMR.strings.clear_webview_storage_message),
                onDismissRequest = { pendingClear = null },
                onClear = {
                    scope.launch {
                        if (!webViewCleanupRunning.compareAndSet(expect = false, update = true)) return@launch
                        try {
                            withNonCancellableContext { clearWebViewData(context) }
                        } finally {
                            webViewCleanupRunning.value = false
                        }
                    }
                },
            )
            null -> Unit
        }
        // KMK <--

        val userAgentPref = networkPreferences.defaultUserAgent
        val userAgent by userAgentPref.collectAsState()

        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.label_network),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.pref_clear_cookies),
                    onClick = { pendingClear = BrowserDataToClear.COOKIES },
                ),
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.pref_clear_webview_data),
                    enabled = !clearingWebView,
                    onClick = { pendingClear = BrowserDataToClear.WEBVIEW },
                ),
                Preference.PreferenceItem.ListPreference(
                    preference = networkPreferences.dohProvider,
                    entries = persistentMapOf(
                        -1 to stringResource(MR.strings.disabled),
                        PREF_DOH_CLOUDFLARE to "Cloudflare",
                        PREF_DOH_GOOGLE to "Google",
                        PREF_DOH_ADGUARD to "AdGuard",
                        PREF_DOH_QUAD9 to "Quad9",
                        PREF_DOH_ALIDNS to "AliDNS",
                        PREF_DOH_DNSPOD to "DNSPod",
                        PREF_DOH_360 to "360",
                        PREF_DOH_QUAD101 to "Quad 101",
                        PREF_DOH_MULLVAD to "Mullvad",
                        PREF_DOH_CONTROLD to "Control D",
                        PREF_DOH_NJALLA to "Njalla",
                        PREF_DOH_SHECAN to "Shecan",
                    ),
                    title = stringResource(MR.strings.pref_dns_over_https),
                    onValueChanged = {
                        context.toast(MR.strings.requires_app_restart)
                        true
                    },
                ),
                Preference.PreferenceItem.EditTextPreference(
                    preference = userAgentPref,
                    title = stringResource(MR.strings.pref_user_agent_string),
                    onValueChanged = {
                        try {
                            // OkHttp checks for valid values internally
                            Headers.Builder().add("User-Agent", it)
                            context.toast(MR.strings.requires_app_restart)
                        } catch (_: IllegalArgumentException) {
                            context.toast(MR.strings.error_user_agent_string_invalid)
                            return@EditTextPreference false
                        }
                        true
                    },
                ),
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.pref_reset_user_agent_string),
                    enabled = remember(userAgent) { userAgent != userAgentPref.defaultValue() },
                    onClick = {
                        userAgentPref.delete()
                        context.toast(MR.strings.requires_app_restart)
                    },
                ),
            ),
        )
    }

    @Composable
    private fun getLibraryGroup(
        libraryPreferences: LibraryPreferences,
    ): Preference.PreferenceGroup {
        val scope = rememberCoroutineScope()
        val context = LocalContext.current
        // KMK -->
        val uiPreferences = remember { Injekt.get<UiPreferences>() }
        var confirmResetReaderSettings by rememberSaveable { mutableStateOf(false) }
        if (confirmResetReaderSettings) {
            ClearDataConfirmationDialog(
                title = stringResource(MR.strings.pref_reset_viewer_flags),
                message = stringResource(KMR.strings.reset_series_reader_settings_confirmation),
                onDismissRequest = { confirmResetReaderSettings = false },
                confirmLabel = stringResource(MR.strings.action_reset),
                onClear = {
                    scope.launchNonCancellable {
                        val success = Injekt.get<ResetViewerFlags>().await()
                        withUIContext {
                            val message = if (success) {
                                MR.strings.pref_reset_viewer_flags_success
                            } else {
                                MR.strings.pref_reset_viewer_flags_error
                            }
                            context.toast(message)
                        }
                    }
                },
            )
        }
        // KMK <--

        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.label_library),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.pref_refresh_library_covers),
                    onClick = { MetadataUpdateJob.startNow(context) },
                ),
                // KMK -->
                Preference.PreferenceItem.SwitchPreference(
                    preference = uiPreferences.preloadLibraryColor,
                    title = stringResource(KMR.strings.preload_library_cover_color),
                ),
                // KMK <--
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.pref_reset_viewer_flags),
                    subtitle = stringResource(MR.strings.pref_reset_viewer_flags_summary),
                    onClick = { confirmResetReaderSettings = true },
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = libraryPreferences.updateMangaTitles,
                    title = stringResource(MR.strings.pref_update_library_manga_titles),
                    subtitle = stringResource(MR.strings.pref_update_library_manga_titles_summary),
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = libraryPreferences.disallowNonAsciiFilenames,
                    title = stringResource(MR.strings.pref_disallow_non_ascii_filenames),
                    subtitle = stringResource(MR.strings.pref_disallow_non_ascii_filenames_details),
                ),
            ),
        )
    }

    // SY ->
    @Composable
    private fun getDownloadsGroup(
        downloadPreferences: DownloadPreferences,
    ): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.pref_category_downloads),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.SwitchPreference(
                    preference = downloadPreferences.includeChapterUrlHash,
                    title = stringResource(SYMR.strings.pref_include_chapter_url_hash),
                    subtitle = stringResource(SYMR.strings.pref_include_chapter_url_hash_desc),
                ),
            ),
        )
    }
    // <- SY

    @Composable
    private fun getReaderGroup(
        basePreferences: BasePreferences,
    ): Preference.PreferenceGroup {
        val context = LocalContext.current
        val chooseColorProfile = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            uri?.let {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(uri, flags)
                basePreferences.displayProfile.set(uri.toString())
            }
        }
        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.pref_category_reader),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.ListPreference(
                    preference = basePreferences.hardwareBitmapThreshold,
                    entries = GLUtil.CUSTOM_TEXTURE_LIMIT_OPTIONS
                        .mapIndexed { index, option ->
                            val display = if (index == 0) {
                                stringResource(MR.strings.pref_hardware_bitmap_threshold_default, option)
                            } else {
                                option.toString()
                            }
                            option to display
                        }
                        .toMap()
                        .toImmutableMap(),
                    title = stringResource(MR.strings.pref_hardware_bitmap_threshold),
                    subtitleProvider = { value, options ->
                        stringResource(MR.strings.pref_hardware_bitmap_threshold_summary, options[value].orEmpty())
                    },
                    enabled = !ImageUtil.HARDWARE_BITMAP_UNSUPPORTED &&
                        GLUtil.DEVICE_TEXTURE_LIMIT > GLUtil.SAFE_TEXTURE_LIMIT,
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = basePreferences.alwaysDecodeLongStripWithSSIV,
                    title = stringResource(MR.strings.pref_always_decode_long_strip_with_ssiv_2),
                    subtitle = stringResource(MR.strings.pref_always_decode_long_strip_with_ssiv_summary),
                ),
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.pref_display_profile),
                    subtitle = basePreferences.displayProfile.get(),
                    onClick = {
                        chooseColorProfile.launch(arrayOf("*/*"))
                    },
                ),
            ),
        )
    }

    @Composable
    private fun getExtensionsGroup(
        basePreferences: BasePreferences,
    ): Preference.PreferenceGroup {
        val context = LocalContext.current
        val uriHandler = LocalUriHandler.current
        val extensionInstallerPref = basePreferences.extensionInstaller
        var shizukuMissing by rememberSaveable { mutableStateOf(false) }
        // KMK -->
        val installer by extensionInstallerPref.collectAsState()
        val canUpdateSilently = remember(installer) { SilentExtensionUpdates(context).isPossibleWith(installer) }
        // KMK <--
        val trustExtension = remember { Injekt.get<TrustExtension>() }

        if (shizukuMissing) {
            val dismiss = { shizukuMissing = false }
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text(text = stringResource(MR.strings.ext_installer_shizuku)) },
                text = { Text(text = stringResource(MR.strings.ext_installer_shizuku_unavailable_dialog)) },
                dismissButton = {
                    TextButton(onClick = dismiss) {
                        Text(text = stringResource(MR.strings.action_cancel))
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            dismiss()
                            uriHandler.openUri("https://shizuku.rikka.app/download")
                        },
                    ) {
                        Text(text = stringResource(MR.strings.action_ok))
                    }
                },
            )
        }
        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.label_extensions),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.ListPreference(
                    preference = extensionInstallerPref,
                    entries = extensionInstallerPref.entries
                        .filter {
                            // TODO: allow private option in stable versions once URL handling is more fleshed out
                            if (isReleaseBuildType) {
                                it != BasePreferences.ExtensionInstaller.PRIVATE
                            } else {
                                true
                            }
                        }
                        .associateWith { stringResource(it.titleRes) }
                        .toImmutableMap(),
                    title = stringResource(MR.strings.ext_installer_pref),
                    onValueChanged = {
                        if (it == BasePreferences.ExtensionInstaller.SHIZUKU &&
                            !context.isShizukuInstalled
                        ) {
                            shizukuMissing = true
                            false
                        } else {
                            true
                        }
                    },
                ),
                // KMK -->
                Preference.PreferenceItem.SwitchPreference(
                    preference = basePreferences.updateExtensionsAutomatically,
                    enabled = canUpdateSilently,
                    title = stringResource(KMR.strings.pref_update_extensions_automatically),
                    subtitle = if (canUpdateSilently) {
                        stringResource(KMR.strings.pref_update_extensions_automatically_summary)
                    } else {
                        stringResource(KMR.strings.pref_update_extensions_automatically_unavailable, stringResource(installer.titleRes))
                    },
                ),
                Preference.PreferenceItem.InfoPreference(stringResource(KMR.strings.pref_private_installer_warning)),
                // KMK <--
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.ext_revoke_trust),
                    onClick = {
                        trustExtension.revokeAll()
                        context.toast(MR.strings.requires_app_restart)
                    },
                ),
            ),
        )
    }

    // SY -->
    @Composable
    fun CleanupDownloadsDialog(
        onDismissRequest: () -> Unit,
        onCleanupDownloads: (removeRead: Boolean, removeNonFavorite: Boolean) -> Unit,
    ) {
        val resources = LocalResources.current
        val options = remember(resources) { resources.getStringArray(R.array.clean_up_downloads).toList() }
        val selection = remember {
            options.toMutableStateList()
        }
        AlertDialog(
            onDismissRequest = onDismissRequest,
            title = { Text(text = stringResource(SYMR.strings.clean_up_downloaded_chapters)) },
            text = {
                LazyColumn {
                    options.forEachIndexed { index, option ->
                        item {
                            LabeledCheckbox(
                                label = option,
                                checked = index == 0 || selection.contains(option),
                                onCheckedChange = {
                                    when (it) {
                                        true -> selection.add(option)
                                        false -> selection.remove(option)
                                    }
                                },
                            )
                        }
                    }
                }
            },
            properties = DialogProperties(
                usePlatformDefaultWidth = true,
            ),
            confirmButton = {
                TextButton(
                    onClick = {
                        val removeRead = options[1] in selection
                        val removeNonFavorite = options[2] in selection
                        onCleanupDownloads(removeRead, removeNonFavorite)
                    },
                ) {
                    Text(text = stringResource(MR.strings.action_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRequest) {
                    Text(text = stringResource(MR.strings.action_cancel))
                }
            },
        )
    }

    @Composable
    private fun getDownloaderGroup(): Preference.PreferenceGroup {
        val context = LocalContext.current.applicationContext
        var dialogOpen by remember { mutableStateOf(false) }
        if (dialogOpen) {
            CleanupDownloadsDialog(
                onDismissRequest = { dialogOpen = false },
                onCleanupDownloads = { removeRead, removeNonFavorite ->
                    dialogOpen = false
                    val downloadManager = Injekt.get<DownloadManager>()
                    val started = downloadManager.startCleanup(
                        cleanup = {
                            val mangaList = Injekt.get<GetAllManga>().await()
                            val progress = AdvancedDownloadCleanup(Injekt.get<GetChaptersByMangaId>())
                            Injekt.get<SourceManager>().getOnlineSources().forEach { source ->
                                val mangaFolders = downloadManager.getMangaFolders(source)
                                val sourceManga = mangaList
                                    .asSequence()
                                    .filter { it.source == source.id }
                                    .map { it to DiskUtil.buildValidFilename(it.ogTitle) }
                                    .toList()

                                mangaFolders.forEach mangaFolder@{ mangaFolder ->
                                    val manga =
                                        sourceManga.find { (_, folderName) ->
                                            folderName == mangaFolder.name
                                        }?.first
                                    if (manga == null) {
                                        progress.foldersCleared += downloadManager.cleanUnclaimedMangaFolder(
                                            source,
                                            mangaFolder,
                                        )
                                    } else {
                                        progress.cleanKnownTitle(manga.id) { chapterList ->
                                            downloadManager.cleanupChapters(
                                                chapterList,
                                                manga,
                                                source,
                                                removeRead,
                                                removeNonFavorite,
                                            )
                                        }
                                    }
                                }
                            }
                            progress
                        },
                        onComplete = { result ->
                            val message = result.fold(
                                onSuccess = { progress ->
                                    val count = progress.foldersCleared
                                    when {
                                        progress.lookupFailed -> context.getString(R.string.kmk_download_cleanup_failed)
                                        count == 0 -> context.stringResource(SYMR.strings.no_folders_to_cleanup)
                                        else -> context.pluralStringResource(SYMR.plurals.cleanup_done, count, count)
                                    }
                                },
                                onFailure = { context.getString(R.string.kmk_download_cleanup_failed) },
                            )
                            context.toast(message, Toast.LENGTH_LONG)
                        },
                    )
                    if (started) {
                        context.toast(SYMR.strings.starting_cleanup)
                    } else {
                        context.toast(context.getString(R.string.kmk_download_cleanup_in_progress))
                    }
                },
            )
        }
        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.download_notifier_downloader_title),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(SYMR.strings.clean_up_downloaded_chapters),
                    subtitle = stringResource(SYMR.strings.delete_unused_chapters),
                    onClick = { dialogOpen = true },
                ),
            ),
        )
    }

    @Composable
    private fun getDataSaverGroup(): Preference.PreferenceGroup {
        val sourcePreferences = remember { Injekt.get<SourcePreferences>() }
        val dataSaver by sourcePreferences.dataSaver.collectAsState()
        return Preference.PreferenceGroup(
            title = stringResource(SYMR.strings.data_saver),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.ListPreference(
                    preference = sourcePreferences.dataSaver,
                    entries = persistentMapOf(
                        DataSaver.NONE to stringResource(MR.strings.disabled),
                        DataSaver.BANDWIDTH_HERO to stringResource(SYMR.strings.bandwidth_hero),
                        DataSaver.WSRV_NL to stringResource(SYMR.strings.wsrv),
                    ),
                    title = stringResource(SYMR.strings.data_saver),
                    subtitle = stringResource(SYMR.strings.data_saver_summary),
                ),
                Preference.PreferenceItem.EditTextPreference(
                    preference = sourcePreferences.dataSaverServer,
                    title = stringResource(SYMR.strings.bandwidth_data_saver_server),
                    subtitle = stringResource(SYMR.strings.data_saver_server_summary),
                    enabled = dataSaver == DataSaver.BANDWIDTH_HERO,
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = sourcePreferences.dataSaverDownloader,
                    title = stringResource(SYMR.strings.data_saver_downloader),
                    enabled = dataSaver != DataSaver.NONE,
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = sourcePreferences.dataSaverIgnoreJpeg,
                    title = stringResource(SYMR.strings.data_saver_ignore_jpeg),
                    enabled = dataSaver != DataSaver.NONE,
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = sourcePreferences.dataSaverIgnoreGif,
                    title = stringResource(SYMR.strings.data_saver_ignore_gif),
                    enabled = dataSaver != DataSaver.NONE,
                ),
                Preference.PreferenceItem.ListPreference(
                    preference = sourcePreferences.dataSaverImageQuality,
                    entries = listOf(
                        "10%",
                        "20%",
                        "40%",
                        "50%",
                        "70%",
                        "80%",
                        "90%",
                        "95%",
                    ).associateBy { it.trimEnd('%').toInt() }.toImmutableMap(),
                    title = stringResource(SYMR.strings.data_saver_image_quality),
                    subtitle = stringResource(SYMR.strings.data_saver_image_quality_summary),
                    enabled = dataSaver != DataSaver.NONE,
                ),
                run {
                    val dataSaverImageFormatJpeg by sourcePreferences.dataSaverImageFormatJpeg
                        .collectAsState()
                    Preference.PreferenceItem.SwitchPreference(
                        preference = sourcePreferences.dataSaverImageFormatJpeg,
                        title = stringResource(SYMR.strings.data_saver_image_format),
                        subtitle = if (dataSaverImageFormatJpeg) {
                            stringResource(SYMR.strings.data_saver_image_format_summary_on)
                        } else {
                            stringResource(SYMR.strings.data_saver_image_format_summary_off)
                        },
                        enabled = dataSaver != DataSaver.NONE,
                    )
                },
                Preference.PreferenceItem.SwitchPreference(
                    preference = sourcePreferences.dataSaverColorBW,
                    title = stringResource(SYMR.strings.data_saver_color_bw),
                    enabled = dataSaver == DataSaver.BANDWIDTH_HERO,
                ),
            ),
        )
    }

    @Composable
    private fun getDeveloperToolsGroup(): Preference.PreferenceGroup {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val sourcePreferences = remember { Injekt.get<SourcePreferences>() }
        val exhPreferences = remember { Injekt.get<ExhPreferences>() }
        val delegateSourcePreferences = remember { Injekt.get<DelegateSourcePreferences>() }
        val securityPreferences = remember { Injekt.get<SecurityPreferences>() }
        val alternateSourceReaderFixtureRuntime = remember { Injekt.get<AlternateSourceReaderFixtureRuntime>() }
        val bestVersionPairedFixtureRuntime = remember { Injekt.get<BestVersionPairedFixtureRuntime>() }
        val extensionManager = remember { Injekt.get<ExtensionManager>() }
        val installedExtensions by extensionManager.installedExtensionsFlow.collectAsStateWithLifecycle()
        val alternateSourceReaderFixtureState by
            alternateSourceReaderFixtureRuntime.commandController.state.collectAsStateWithLifecycle()
        val alternateSourceReaderFixtureScenario by remember {
            sourcePreferences.alternateSourceReaderFixtureScenario()
        }.collectAsState()
        val bestVersionPairedFixtureMode by remember {
            sourcePreferences.bestVersionPairedFixtureMode()
        }.collectAsState()
        val scope = rememberCoroutineScope()
        val developerOptionsPreference = remember { sourcePreferences.developerOptionsEnabled() }
        val developerOptionsEnabled by developerOptionsPreference.collectAsState()
        var showDeveloperOptionsWarning by rememberSaveable { mutableStateOf(false) }
        // Keep this read for the delegated-source summary's display redaction. It no longer gates
        // the normal Action History destination below.
        val evaluationModeEnabled = exh.util.rememberEvaluationModeEnabled()
        val alternateSourceReaderFixtureAvailable = BuildConfig.DEBUG &&
            developerOptionsEnabled &&
            evaluationModeEnabled &&
            alternateSourceReaderFixtureRuntime.controlsAvailable(installedExtensions)
        val alternateSourceReaderFixtureRunning =
            alternateSourceReaderFixtureState is AlternateSourceReaderFixtureCommandState.Running
        val bestVersionFixtureAvailable = BuildConfig.DEBUG &&
            developerOptionsEnabled &&
            evaluationModeEnabled &&
            bestVersionPairedFixtureRuntime.controlsAvailable(installedExtensions)
        val bestVersionFixtureState by
            bestVersionPairedFixtureRuntime.commandController.state.collectAsStateWithLifecycle()
        val bestVersionFixtureRunning = bestVersionFixtureState is BestVersionPairedFixtureCommandState.Running
        val anyFixtureRunning = bestVersionFixtureRunning || alternateSourceReaderFixtureRunning
        val alternateSourceReaderFixtureStatus = stringResource(
            when (alternateSourceReaderFixtureState) {
                AlternateSourceReaderFixtureCommandState.Idle ->
                    KMR.strings.alternate_source_reader_fixture_status_ready
                is AlternateSourceReaderFixtureCommandState.Running ->
                    KMR.strings.alternate_source_reader_fixture_status_running
                is AlternateSourceReaderFixtureCommandState.Succeeded ->
                    KMR.strings.alternate_source_reader_fixture_status_success
                is AlternateSourceReaderFixtureCommandState.Partial ->
                    KMR.strings.alternate_source_reader_fixture_status_partial
                is AlternateSourceReaderFixtureCommandState.Failed ->
                    KMR.strings.alternate_source_reader_fixture_status_failed
            },
        )
        val bestVersionFixtureStatus = stringResource(
            when (bestVersionFixtureState) {
                BestVersionPairedFixtureCommandState.Idle ->
                    KMR.strings.best_version_paired_fixture_status_ready
                BestVersionPairedFixtureCommandState.Running ->
                    KMR.strings.best_version_paired_fixture_status_running
                BestVersionPairedFixtureCommandState.Opened ->
                    KMR.strings.best_version_paired_fixture_status_opened
                BestVersionPairedFixtureCommandState.NotAuthorized ->
                    KMR.strings.best_version_paired_fixture_status_not_authorized
                BestVersionPairedFixtureCommandState.Collision ->
                    KMR.strings.best_version_paired_fixture_status_collision
                BestVersionPairedFixtureCommandState.RecoveryRequired ->
                    KMR.strings.best_version_paired_fixture_status_recovery_required
                BestVersionPairedFixtureCommandState.Failed ->
                    KMR.strings.best_version_paired_fixture_status_failed
            },
        )
        if (showDeveloperOptionsWarning) {
            AlertDialog(
                onDismissRequest = { showDeveloperOptionsWarning = false },
                title = { Text(text = stringResource(KMR.strings.developer_options_warning_title)) },
                text = {
                    Text(
                        text = stringResource(KMR.strings.developer_options_warning_message),
                        color = MaterialTheme.colorScheme.error,
                    )
                },
                dismissButton = {
                    TextButton(onClick = { showDeveloperOptionsWarning = false }) {
                        Text(text = stringResource(MR.strings.action_cancel))
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            developerOptionsPreference.set(true)
                            showDeveloperOptionsWarning = false
                        },
                    ) {
                        Text(text = stringResource(KMR.strings.developer_options_warning_confirm))
                    }
                },
            )
        }
        return Preference.PreferenceGroup(
            title = stringResource(SYMR.strings.developer_tools),
            preferenceItems = listOfNotNull(
                // KMK -->
                Preference.PreferenceItem.SwitchPreference(
                    preference = developerOptionsPreference,
                    title = stringResource(KMR.strings.developer_options_title),
                    subtitle = stringResource(KMR.strings.developer_options_summary),
                    onValueChanged = { requestedEnabled ->
                        when (
                            exh.util.DeveloperOptionsGatePolicy.request(
                                currentEnabled = developerOptionsPreference.get(),
                                requestedEnabled = requestedEnabled,
                            )
                        ) {
                            exh.util.DeveloperOptionsGatePolicy.RequestResult.PERSIST -> true
                            exh.util.DeveloperOptionsGatePolicy.RequestResult.REQUIRE_CONFIRMATION -> {
                                showDeveloperOptionsWarning = true
                                false
                            }
                        }
                    },
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = sourcePreferences.evaluationMode(),
                    title = stringResource(KMR.strings.evaluation_mode_title),
                    subtitle = stringResource(KMR.strings.evaluation_mode_summary),
                ),
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(KMR.strings.eval_undo_history_nav_title),
                    subtitle = stringResource(KMR.strings.eval_undo_history_nav_summary),
                    onClick = { navigator.push(exh.util.ActionHistoryScreen()) },
                ),
                // KMK <--
                // debug-build-only deterministic Source Evaluation fixture selector. BuildConfig.DEBUG
                // is a compile-time-per-variant constant that is `false` for every non-debug build
                // type, so this row (and the preference-read branch that consumes it in
                // SourceEvaluationJob.selectSourceEvaluationRunner) is unreachable outside a debug
                // build; the preference value alone cannot activate the fixture path.
                if (BuildConfig.DEBUG) {
                    Preference.PreferenceItem.ListPreference(
                        preference = sourcePreferences.evaluationFixtureFailureMode(),
                        title = stringResource(KMR.strings.source_evaluation_debug_fixture_mode_title),
                        subtitle = stringResource(KMR.strings.source_evaluation_debug_fixture_mode_summary),
                        entries = persistentMapOf(
                            exh.recs.evaluation.SourceEvaluationDebugFixtureMode.OFF.prefValue to
                                stringResource(KMR.strings.source_evaluation_debug_fixture_mode_off),
                            exh.recs.evaluation.SourceEvaluationDebugFixtureMode.CANDIDATE_LOAD_ERROR.prefValue to
                                stringResource(KMR.strings.source_evaluation_debug_fixture_mode_candidate_load_error),
                            exh.recs.evaluation.SourceEvaluationDebugFixtureMode.CONNECTIVITY_LOST.prefValue to
                                stringResource(KMR.strings.source_evaluation_debug_fixture_mode_connectivity_lost),
                            exh.recs.evaluation.SourceEvaluationDebugFixtureMode.PER_SOURCE_ERROR.prefValue to
                                stringResource(KMR.strings.source_evaluation_debug_fixture_mode_per_source_error),
                        ),
                    )
                } else {
                    null
                },
                // KMK Corrective pass 2026-08-03: separate debug-build-only fixture selector for the
                // Browse paging source. Deliberately its own preference/row (not a reuse of the
                // Source Evaluation fixture above) -- see SourcePreferences.browseFixtureFailureMode
                // and BrowseSourceScreenModel.createSourcePagingSource for why the two must stay
                // decoupled.
                if (BuildConfig.DEBUG) {
                    Preference.PreferenceItem.ListPreference(
                        preference = sourcePreferences.browseFixtureFailureMode(),
                        title = stringResource(KMR.strings.browse_debug_fixture_mode_title),
                        subtitle = stringResource(KMR.strings.browse_debug_fixture_mode_summary),
                        entries = persistentMapOf(
                            eu.kanade.tachiyomi.ui.browse.source.browse.BrowseDebugFixtureMode.OFF.prefValue to
                                stringResource(KMR.strings.browse_debug_fixture_mode_off),
                            eu.kanade.tachiyomi.ui.browse.source.browse.BrowseDebugFixtureMode.SOURCE_UNAVAILABLE.prefValue to
                                stringResource(KMR.strings.browse_debug_fixture_mode_source_unavailable),
                        ),
                    )
                } else {
                    null
                },
                if (BuildConfig.DEBUG) {
                    Preference.PreferenceItem.ListPreference(
                        preference = sourcePreferences.sourcesToTryFixtureMode(),
                        title = stringResource(KMR.strings.sources_to_try_debug_fixture_mode_title),
                        subtitle = stringResource(KMR.strings.sources_to_try_debug_fixture_mode_summary),
                        entries = persistentMapOf(
                            exh.recs.discovery.SourcesToTryDebugFixtureMode.OFF.prefValue to
                                stringResource(KMR.strings.sources_to_try_debug_fixture_mode_off),
                            exh.recs.discovery.SourcesToTryDebugFixtureMode.SUGGESTION_VISIBLE.prefValue to
                                stringResource(KMR.strings.sources_to_try_debug_fixture_mode_suggestion_visible),
                            exh.recs.discovery.SourcesToTryDebugFixtureMode.EMPTY.prefValue to
                                stringResource(KMR.strings.sources_to_try_debug_fixture_mode_empty),
                        ),
                    )
                } else {
                    null
                },
                if (BuildConfig.DEBUG) {
                    Preference.PreferenceItem.ListPreference(
                        preference = sourcePreferences.forYouFixtureMode(),
                        title = stringResource(KMR.strings.for_you_debug_fixture_mode_title),
                        subtitle = stringResource(KMR.strings.for_you_debug_fixture_mode_summary),
                        entries = persistentMapOf(
                            exh.recs.ForYouDebugFixtureMode.OFF.prefValue to
                                stringResource(KMR.strings.for_you_debug_fixture_mode_off),
                            exh.recs.ForYouDebugFixtureMode.TOP_PICKS.prefValue to
                                stringResource(KMR.strings.for_you_debug_fixture_mode_top_picks),
                            exh.recs.ForYouDebugFixtureMode.TOP_PICKS_PARTIAL_FAILURE.prefValue to
                                stringResource(KMR.strings.for_you_debug_fixture_mode_top_picks_partial_failure),
                            exh.recs.ForYouDebugFixtureMode.TOP_PICKS_SHARED_TITLES.prefValue to
                                stringResource(KMR.strings.for_you_debug_fixture_mode_top_picks_shared_titles),
                            exh.recs.ForYouDebugFixtureMode.TOP_PICKS_TRANSIENT_FAILURE.prefValue to
                                stringResource(KMR.strings.for_you_debug_fixture_mode_top_picks_transient_failure),
                            exh.recs.ForYouDebugFixtureMode.INSTALLED_CORPUS.prefValue to
                                stringResource(KMR.strings.for_you_debug_fixture_mode_installed_corpus),
                            exh.recs.ForYouDebugFixtureMode.INSTALLED_CORPUS_SLOW_SOURCE.prefValue to
                                stringResource(KMR.strings.for_you_debug_fixture_mode_installed_corpus_slow_source),
                        ),
                    )
                } else {
                    null
                },
                if (alternateSourceReaderFixtureAvailable) {
                    Preference.PreferenceItem.ListPreference(
                        preference = sourcePreferences.alternateSourceReaderFixtureScenario(),
                        title = stringResource(KMR.strings.alternate_source_reader_fixture_scenario_title),
                        subtitle = stringResource(KMR.strings.alternate_source_reader_fixture_scenario_summary),
                        entries = persistentMapOf(
                            AlternateSourceReaderFixtureScenario.OFF.prefValue to
                                stringResource(KMR.strings.alternate_source_reader_fixture_scenario_off),
                            AlternateSourceReaderFixtureScenario.EXACT_GAP.prefValue to
                                stringResource(KMR.strings.alternate_source_reader_fixture_scenario_exact),
                            AlternateSourceReaderFixtureScenario.OFFSET_PROVISIONAL.prefValue to
                                stringResource(KMR.strings.alternate_source_reader_fixture_scenario_offset),
                            AlternateSourceReaderFixtureScenario.MISSING.prefValue to
                                stringResource(KMR.strings.alternate_source_reader_fixture_scenario_missing),
                            AlternateSourceReaderFixtureScenario.DUPLICATE_CONFLICT.prefValue to
                                stringResource(KMR.strings.alternate_source_reader_fixture_scenario_duplicate),
                            AlternateSourceReaderFixtureScenario.STALE.prefValue to
                                stringResource(KMR.strings.alternate_source_reader_fixture_scenario_stale),
                            AlternateSourceReaderFixtureScenario.PROCESS_RECREATED.prefValue to
                                stringResource(KMR.strings.alternate_source_reader_fixture_scenario_recreated),
                        ),
                        onValueChanged = { !anyFixtureRunning },
                    )
                } else {
                    null
                },
                if (bestVersionFixtureAvailable) {
                    Preference.PreferenceItem.ListPreference(
                        preference = sourcePreferences.bestVersionPairedFixtureMode(),
                        title = stringResource(KMR.strings.best_version_paired_fixture_mode_title),
                        subtitle = stringResource(KMR.strings.best_version_paired_fixture_mode_summary),
                        entries = persistentMapOf(
                            BestVersionPairedFixtureMode.OFF.prefValue to
                                stringResource(KMR.strings.best_version_paired_fixture_mode_off),
                            BestVersionPairedFixtureMode.PAIRED_RECORDS.prefValue to
                                stringResource(KMR.strings.best_version_paired_fixture_mode_paired),
                        ),
                        onValueChanged = { !anyFixtureRunning },
                    )
                } else {
                    null
                },
                if (
                    bestVersionFixtureAvailable &&
                    BestVersionPairedFixtureMode.fromPrefValue(bestVersionPairedFixtureMode) ==
                    BestVersionPairedFixtureMode.PAIRED_RECORDS
                ) {
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(KMR.strings.best_version_paired_fixture_open),
                        subtitle = bestVersionFixtureStatus,
                        onClick = {
                            if (!anyFixtureRunning) {
                                scope.launch {
                                    bestVersionPairedFixtureRuntime.commandController.prepareAndOpen {
                                        navigator.push(it)
                                    }
                                }
                            }
                        },
                    )
                } else {
                    null
                },
                if (bestVersionFixtureAvailable) {
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(KMR.strings.best_version_paired_fixture_cleanup),
                        subtitle = bestVersionFixtureStatus,
                        onClick = {
                            if (!anyFixtureRunning) {
                                scope.launch {
                                    bestVersionPairedFixtureRuntime.commandController.cleanup()
                                }
                            }
                        },
                    )
                } else {
                    null
                },
                if (alternateSourceReaderFixtureAvailable) {
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(KMR.strings.alternate_source_reader_fixture_open_manga),
                        subtitle = alternateSourceReaderFixtureStatus,
                        enabled = AlternateSourceReaderFixtureScenario.fromPrefValue(alternateSourceReaderFixtureScenario) !=
                            AlternateSourceReaderFixtureScenario.OFF,
                        onClick = {
                            if (!anyFixtureRunning) {
                                alternateSourceReaderFixtureRuntime.commandController.prepareAndOpenManga()
                            }
                        },
                    )
                } else {
                    null
                },
                if (alternateSourceReaderFixtureAvailable) {
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(KMR.strings.alternate_source_reader_fixture_open_reader),
                        subtitle = alternateSourceReaderFixtureStatus,
                        enabled = AlternateSourceReaderFixtureScenario.fromPrefValue(alternateSourceReaderFixtureScenario) !=
                            AlternateSourceReaderFixtureScenario.OFF,
                        onClick = {
                            if (!anyFixtureRunning) {
                                alternateSourceReaderFixtureRuntime.commandController.prepareAndOpenReader()
                            }
                        },
                    )
                } else {
                    null
                },
                if (alternateSourceReaderFixtureAvailable) {
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(KMR.strings.alternate_source_reader_fixture_cleanup),
                        subtitle = alternateSourceReaderFixtureStatus,
                        onClick = {
                            if (!anyFixtureRunning) {
                                alternateSourceReaderFixtureRuntime.commandController.cleanup()
                            }
                        },
                    )
                } else {
                    null
                },
                Preference.PreferenceItem.SwitchPreference(
                    preference = exhPreferences.isHentaiEnabled,
                    title = stringResource(SYMR.strings.toggle_hentai_features),
                    subtitle = stringResource(SYMR.strings.toggle_hentai_features_summary),
                    onValueChanged = {
                        true
                    },
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = sourcePreferences.enableSourceBlacklist,
                    title = stringResource(SYMR.strings.enable_source_blacklist),
                    subtitle = stringResource(
                        SYMR.strings.enable_source_blacklist_summary,
                        stringResource(MR.strings.app_name),
                    ),
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = delegateSourcePreferences.delegateSources,
                    title = stringResource(SYMR.strings.toggle_delegated_sources),
                    subtitle = stringResource(
                        SYMR.strings.toggle_delegated_sources_summary,
                        stringResource(MR.strings.app_name),
                        exh.util.EvaluationModeDelegatedSourceSummaryPolicy.displayNames(
                            sourceNames = AndroidSourceManager.DELEGATED_SOURCES.map { it.sourceName },
                            evaluationModeEnabled = evaluationModeEnabled,
                        ),
                    ),
                ),
                Preference.PreferenceItem.ListPreference(
                    preference = exhPreferences.logLevel(isDebugBuildType),
                    entries = EHLogLevel.entries.mapIndexed { index, ehLogLevel ->
                        index to "${context.stringResource(ehLogLevel.nameRes)} (${
                            context.stringResource(ehLogLevel.description)
                        })"
                    }.toMap().toImmutableMap(),
                    title = stringResource(SYMR.strings.log_level),
                    subtitle = stringResource(SYMR.strings.log_level_summary),
                ),
                run {
                    var enableEncryptDatabase by rememberSaveable { mutableStateOf(false) }

                    if (enableEncryptDatabase) {
                        val dismiss = { enableEncryptDatabase = false }
                        AlertDialog(
                            onDismissRequest = dismiss,
                            title = { Text(text = stringResource(SYMR.strings.encrypt_database)) },
                            text = {
                                Text(
                                    text = remember {
                                        HtmlCompat.fromHtml(
                                            context.stringResource(SYMR.strings.encrypt_database_message),
                                            HtmlCompat.FROM_HTML_MODE_COMPACT,
                                        ).toAnnotatedString()
                                    },
                                )
                            },
                            dismissButton = {
                                TextButton(onClick = dismiss) {
                                    Text(text = stringResource(MR.strings.action_cancel))
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        dismiss()
                                        securityPreferences.encryptDatabase.set(true)
                                    },
                                ) {
                                    Text(text = stringResource(MR.strings.action_ok))
                                }
                            },
                        )
                    }
                    Preference.PreferenceItem.SwitchPreference(
                        preference = securityPreferences.encryptDatabase,
                        title = stringResource(SYMR.strings.encrypt_database),
                        subtitle = stringResource(SYMR.strings.encrypt_database_subtitle),
                        onValueChanged = {
                            if (it) {
                                enableEncryptDatabase = true
                                false
                            } else {
                                true
                            }
                        },
                    )
                },
                if (
                    exh.util.DeveloperOptionsGatePolicy.canExposeDiagnostics(
                        developerOptionsEnabled = developerOptionsEnabled,
                        evaluationModeEnabled = evaluationModeEnabled,
                    )
                ) {
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(SYMR.strings.open_debug_menu),
                        subtitle = remember {
                            HtmlCompat.fromHtml(
                                context.stringResource(SYMR.strings.open_debug_menu_summary),
                                HtmlCompat.FROM_HTML_MODE_COMPACT,
                            ).toAnnotatedString()
                        },
                        onClick = { navigator.push(SettingsDebugScreen()) },
                    )
                } else {
                    null
                },
            ).toImmutableList(),
        )
    }

    // SY <--
}
