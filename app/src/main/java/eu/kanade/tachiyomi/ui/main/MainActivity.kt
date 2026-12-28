package eu.kanade.tachiyomi.ui.main

import android.animation.ValueAnimator
import android.app.SearchManager
import android.app.assist.AssistContent
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.core.animation.doOnEnd
import androidx.core.net.toUri
import androidx.core.splashscreen.SplashScreen
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.interpolator.view.animation.LinearOutSlowInInterpolator
import androidx.lifecycle.lifecycleScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.NavigatorDisposeBehavior
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.connections.service.ConnectionsPreferences
import eu.kanade.domain.source.interactor.GetIncognitoState
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.presentation.components.AppStateBanners
import eu.kanade.presentation.components.BackupCleanupRecoveryDialog
import eu.kanade.presentation.components.DownloadedOnlyBannerBackgroundColor
import eu.kanade.presentation.components.IncognitoModeBannerBackgroundColor
import eu.kanade.presentation.components.IndexingBannerBackgroundColor
import eu.kanade.presentation.components.RestoringBannerBackgroundColor
import eu.kanade.presentation.components.SyncingBannerBackgroundColor
import eu.kanade.presentation.components.UpdatingBannerBackgroundColor
import eu.kanade.presentation.more.settings.screen.ConfigureExhDialog
import eu.kanade.presentation.more.settings.screen.SettingsDataScreen
import eu.kanade.presentation.more.settings.screen.SettingsDiscordScreen
import eu.kanade.presentation.more.settings.screen.SettingsMangadexScreen
import eu.kanade.presentation.more.settings.screen.SettingsReaderScreen
import eu.kanade.presentation.more.settings.screen.about.AboutScreen
import eu.kanade.presentation.more.settings.screen.about.KmkRecsWhatsNewDialog
import eu.kanade.presentation.more.settings.screen.about.KmkRecsWhatsNewPolicy
import eu.kanade.presentation.more.settings.screen.about.WhatsNewDialog
import eu.kanade.presentation.more.settings.screen.browse.ExtensionStoresScreen
import eu.kanade.presentation.more.settings.screen.data.RestoreBackupScreen
import eu.kanade.presentation.util.AssistContentScreen
import eu.kanade.presentation.util.DefaultNavigatorScreenTransition
import eu.kanade.tachiyomi.App
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.BackupRestoreStatus
import eu.kanade.tachiyomi.data.LibraryUpdateStatus
import eu.kanade.tachiyomi.data.SyncStatus
import eu.kanade.tachiyomi.data.backup.create.BackupCreateJob
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.coil.MangaCoverMetadata
import eu.kanade.tachiyomi.data.connections.discord.DiscordRPCService
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.updater.AppUpdateChecker
import eu.kanade.tachiyomi.data.updater.AppUpdateJob
import eu.kanade.tachiyomi.extension.api.ExtensionApi
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceScreen
import eu.kanade.tachiyomi.ui.browse.source.feed.SourceFeedScreen
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.ui.deeplink.DeepLinkScreen
import eu.kanade.tachiyomi.ui.download.DownloadQueueSheet
import eu.kanade.tachiyomi.ui.download.LocalOpenDownloadQueue
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.library.LibraryTab
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.ui.more.KmkRecsWhatsNewScreen
import eu.kanade.tachiyomi.ui.more.NewUpdateScreen
import eu.kanade.tachiyomi.ui.more.OnboardingScreen
import eu.kanade.tachiyomi.ui.more.WhatsNewScreen
import eu.kanade.tachiyomi.ui.setting.showSettingsPage
import eu.kanade.tachiyomi.util.system.dpToPx
import eu.kanade.tachiyomi.util.system.isDebugBuildType
import eu.kanade.tachiyomi.util.system.isNavigationBarNeedsScrim
import eu.kanade.tachiyomi.util.system.isPreviewBuildType
import eu.kanade.tachiyomi.util.system.isReleaseBuildType
import eu.kanade.tachiyomi.util.system.toast
import eu.kanade.tachiyomi.util.system.updaterEnabled
import eu.kanade.tachiyomi.util.view.setComposeContent
import exh.debug.DebugToggles
import exh.eh.EHentaiUpdateWorker
import exh.log.DebugModeOverlay
import exh.recs.evaluation.SOURCE_CHECK_STATUS_ANCHOR
import exh.recs.evaluation.SourceCheckNotificationTarget
import exh.recs.evaluation.SourceCheckScreen
import exh.recs.evaluation.SourceEvaluationScreen
import exh.recs.settings.FindNewSourcesScreen
import exh.recs.settings.RecommendationTasteTagsSettingsScreen
import exh.source.ExhPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.core.migration.Migrator
import mihon.domain.extension.ExtensionStoreUrlPolicy
import tachiyomi.core.common.Constants
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.backup.service.BackupPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.release.interactor.GetApplicationRelease
import tachiyomi.domain.release.model.Release
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import java.util.LinkedList

class MainActivity : BaseActivity() {

    private val incomingIntents = Channel<Intent>(Channel.BUFFERED)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Keep the latest navigation intent available if Android recreates this activity before
        // the navigator's intent consumer finishes handling it.
        setIntent(intent)
        incomingIntents.trySend(intent)
    }

    private val libraryPreferences: LibraryPreferences by injectLazy()
    private val preferences: BasePreferences by injectLazy()

    // SY -->
    private val exhPreferences: ExhPreferences by injectLazy()
    // SY <--

    // KMK -->
    private val backupPreferences: BackupPreferences by injectLazy()
    private val syncPreferences: SyncPreferences by injectLazy()
    private val backupRestoreStatus: BackupRestoreStatus by injectLazy()
    private val syncStatus: SyncStatus by injectLazy()
    private val libraryUpdateStatus: LibraryUpdateStatus by injectLazy()
    // KMK <--

    private val downloadCache: DownloadCache by injectLazy()
    private val chapterCache: ChapterCache by injectLazy()

    private val getIncognitoState: GetIncognitoState by injectLazy()

    // To be checked by splash screen. If true then splash screen will be removed.
    var ready = false

    private var navigator: Navigator? = null

    // AM (CONNECTIONS) -->
    private val connectionsPreferences: ConnectionsPreferences by injectLazy()
    // <-- AM (CONNECTIONS)

    init {
        registerSecureActivity(this)
    }

    // SY -->
    // Idle-until-urgent
    private var firstPaint = false
    private val iuuQueue = LinkedList<() -> Unit>()

    private fun initWhenIdle(task: () -> Unit) {
        // Avoid sync issues by enforcing main thread
        if (Looper.myLooper() != Looper.getMainLooper()) {
            throw IllegalStateException("Can only be called on main thread!")
        }

        if (firstPaint) {
            task()
        } else {
            iuuQueue += task
        }
    }

    override fun onResume() {
        super.onResume()

        if (!firstPaint) {
            window.decorView.postDelayed({
                if (!firstPaint) {
                    firstPaint = true
                    val queuedTasks = iuuQueue.toList()
                    iuuQueue.clear()
                    queuedTasks.forEach { it() }
                }
            }, FIRST_PAINT_IDLE_DELAY_MS)
        }
    }

    private var runExhConfigureDialog by mutableStateOf(false)
    private var downloadQueueExpanded by mutableStateOf(false)
    // SY <--

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            // Clear focus before embedded Android views detach during Compose updates.
            ComposeUiFlags.isViewFocusFixEnabled = true
        }
        val isLaunch = savedInstanceState == null

        // Prevent splash screen showing up on configuration changes
        val splashScreen = if (isLaunch) installSplashScreen() else null

        super.onCreate(savedInstanceState)
        downloadQueueExpanded = savedInstanceState?.getBoolean("downloadQueueExpanded") == true

        // Do not let the launcher create a new activity http://stackoverflow.com/questions/16283079.
        // Reader alternate-source search is intentionally launched for a result above the reader;
        // it must be allowed to host GlobalSearchScreen and return the selected manga.
        val isAlternateSourceReturnSelection = intent.getBooleanExtra(
            EXTRA_ALTERNATE_SOURCE_RETURN_SELECTION,
            false,
        )
        if (!isTaskRoot && !isAlternateSourceReturnSelection) {
            finish()
            return
        }

        // KMK: Do not block the main looper while migrations finish. Recreation waits on the same job.
        val startedAt = android.os.SystemClock.elapsedRealtime()
        var awaitingMigration = true
        splashScreen?.setKeepOnScreenCondition {
            val elapsed = android.os.SystemClock.elapsedRealtime() - startedAt
            awaitingMigration || elapsed <= SPLASH_MIN_DURATION || (!ready && elapsed <= SPLASH_MAX_DURATION)
        }
        lifecycleScope.launch {
            val didMigration = try {
                Migrator.awaitAndRelease()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                if (!isDestroyed) finish()
                throw cancelled
            } finally {
                awaitingMigration = false
            }
            if (isFinishing || isDestroyed) return@launch
            showMigratedContent(isLaunch, didMigration, splashScreen)
        }
    }

    private fun showMigratedContent(isLaunch: Boolean, didMigration: Boolean, splashScreen: SplashScreen?) {
        // SY -->
        @Suppress("KotlinConstantConditions")
        val hasDebugOverlay = (isDebugBuildType || BuildConfig.BUILD_TYPE == "releaseTest")
        // SY <--

        // KMK F2-05.0.1 (KFC-V0.8.21-FIX2-CORRECTIVE-RECHECK-AND-RELEASE-PROGRAM): resets the
        // process-lifetime LibraryTab.isInitiallyLoaded latch for THIS Activity instance before any
        // Composition (and therefore before ReportDrawnWhen below or LibraryTab's own
        // Content()) can observe it -- see LibraryTab.resetForNewActivityInstance's own KDoc for
        // why this exact ordering boundary (onCreate() strictly completes before setComposeContent's
        // Composition is created) makes this race-free for every fresh Activity instance: true cold
        // start, same-process recreation (e.g. configuration change), and process-death relaunch
        // alike.
        LibraryTab.resetForNewActivityInstance()

        val startupChangelog = (application as App).startupChangelog
        val komikkuNotice = startupChangelog.pendingKomikkuChangelog(
            isRelease = isReleaseBuildType,
            isPreview = isPreviewBuildType,
            didMigration = didMigration,
        )
        val komikkuPrompt = komikkuNotice?.let { notice ->
            StartupChangelogPrompt { startupChangelog.acknowledgeKomikkuChangelog(notice) }
        }
        setComposeContent {
            val context = LocalContext.current

            var incognito by remember { mutableStateOf(getIncognitoState.await(null)) }
            val downloadOnly by preferences.downloadedOnly.collectAsState()
            val indexing by downloadCache.isInitializing.collectAsState()
            // KMK -->
            val restoringState by backupRestoreStatus.isRunning.collectAsState()
            val syncingState by syncStatus.isRunning.collectAsState()
            val updatingState by libraryUpdateStatus.isRunning.collectAsState()
            val restoringProgressBanner by backupPreferences.showRestoringProgressBanner.collectAsState()
            val syncingProgressBanner by syncPreferences.showSyncingProgressBanner.collectAsState()
            val updatingProgressBanner by libraryPreferences.showUpdatingProgressBanner.collectAsState()
            val restoring = restoringState && restoringProgressBanner
            val syncing = syncingState && syncingProgressBanner
            val updating = updatingState && updatingProgressBanner
            val restoringProgress by backupRestoreStatus.progress.collectAsState()
            val syncingProgress by syncStatus.progress.collectAsState()
            val updatingProgress by libraryUpdateStatus.progress.collectAsState()
            // KMK <--

            val isSystemInDarkTheme = isSystemInDarkTheme()
            val statusBarBackgroundColor = when {
                // KMK -->
                updating -> UpdatingBannerBackgroundColor
                syncing -> SyncingBannerBackgroundColor
                restoring -> RestoringBannerBackgroundColor
                // KMK <--
                indexing -> IndexingBannerBackgroundColor
                downloadOnly -> DownloadedOnlyBannerBackgroundColor
                incognito -> IncognitoModeBannerBackgroundColor
                else -> MaterialTheme.colorScheme.surface
            }
            LaunchedEffect(isSystemInDarkTheme, statusBarBackgroundColor) {
                // Draw edge-to-edge and set system bars color to transparent
                val lightStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.BLACK)
                val darkStyle = SystemBarStyle.dark(Color.TRANSPARENT)
                enableEdgeToEdge(
                    statusBarStyle = if (statusBarBackgroundColor.luminance() > 0.5) lightStyle else darkStyle,
                    navigationBarStyle = if (isSystemInDarkTheme) darkStyle else lightStyle,
                )
            }

            val komikkuPromptState = komikkuPrompt?.state?.collectAsState()
            val showChangelog = komikkuPromptState?.value?.let { it != StartupChangelogPrompt.State.CLOSED } == true
            var showKmkChangelog by remember { mutableStateOf(startupChangelog.hasUnseenKmkChangelog()) }

            Navigator(
                screen = HomeScreen,
                disposeBehavior = NavigatorDisposeBehavior(disposeNestedNavigators = false, disposeSteps = true),
            ) { navigator ->
                LaunchedEffect(navigator) {
                    this@MainActivity.navigator = navigator

                    if (isLaunch) {
                        // Set start screen
                        handleIntentAction(intent, navigator)

                        // Reset Incognito Mode on relaunch
                        preferences.incognitoMode.set(false)

                        // SY -->
                        initWhenIdle {
                            // Upload settings
                            if (exhPreferences.enableExhentai.get() &&
                                exhPreferences.exhShowSettingsUploadWarning.get()
                            ) {
                                runExhConfigureDialog = true
                            }
                            // Scheduler uploader job if required

                            EHentaiUpdateWorker.scheduleBackground(this@MainActivity)
                        }
                        // SY <--
                    }
                }
                LaunchedEffect(navigator.lastItem) {
                    (
                        (navigator.lastItem as? BrowseSourceScreen)?.sourceId
                            // KMK -->
                            ?: (navigator.lastItem as? SourceFeedScreen)?.sourceId
                        // KMK <--
                        )
                        .let(getIncognitoState::subscribe)
                        .collectLatest { incognito = it }
                }

                // KMK F2-05.0 (KFC-V0.8.21-FIX2-CORRECTIVE-RECHECK-AND-RELEASE-PROGRAM): reports
                // Time-To-Full-Display only once the app's first meaningful content is genuinely on
                // screen -- see isHomeScreenTrulyDrawn's own KDoc for exactly why this predicate
                // cannot fire during initial loading, onboarding, or a blocking update dialog.
                // Deliberately NOT `ready` (see that predicate's own KDoc for why `ready` is too
                // coarse a signal for this purpose, despite being correct for the splash screen's
                // own keep-on-screen condition below).
                val libraryInitiallyLoaded by LibraryTab.isInitiallyLoaded.collectAsState()
                ReportDrawnWhen { isHomeScreenTrulyDrawn(navigator.lastItem, libraryInitiallyLoaded) }

                val scaffoldInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal)
                Scaffold(
                    // KMK F2-05.0.2 (KFC-V0.8.21-FIX2-CORRECTIVE-RECHECK-AND-RELEASE-PROGRAM): maps
                    // every descendant Modifier.testTag (e.g. LibraryTab.LIBRARY_READY_CONTENT_TEST_TAG,
                    // OnboardingScreen's ONBOARDING_ACCEPT_BUTTON_TEST_TAG) onto the Android View
                    // accessibility node's resource-id, so UI Automator's By.res(...) can find them --
                    // Compose-level testTag alone is invisible to UI Automator/device automation.
                    // Applied exactly once, high in the hierarchy, per the official guidance at
                    // developer.android.com/develop/ui/compose/testing/interoperability. isImportantForAccessibility
                    // is false for this property (confirmed via AndroidX source,
                    // SemanticsProperties.android.kt) -- it only maps tags that are already explicitly
                    // set via testTag elsewhere; it does not itself expose any new accessibility surface.
                    modifier = Modifier.semantics { testTagsAsResourceId = true },
                    topBar = {
                        AppStateBanners(
                            downloadedOnlyMode = downloadOnly,
                            incognitoMode = incognito,
                            indexing = indexing,
                            // KMK -->
                            restoring = restoring,
                            syncing = syncing,
                            updating = updating,
                            progress = when {
                                updating -> updatingProgress
                                syncing -> syncingProgress
                                restoring -> restoringProgress
                                else -> null
                            },
                            // KMK <--
                            modifier = Modifier.windowInsetsPadding(scaffoldInsets),
                        )
                    },
                    contentWindowInsets = scaffoldInsets,
                ) { contentPadding ->
                    // Consume insets already used by app state banners
                    // KMK: keep the navigation scrim anchored even when a destination has no content yet.
                    Box(Modifier.fillMaxSize()) {
                        // Shows current screen
                        CompositionLocalProvider(LocalOpenDownloadQueue provides { downloadQueueExpanded = true }) {
                            DefaultNavigatorScreenTransition(
                                navigator = navigator,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(contentPadding)
                                    .consumeWindowInsets(contentPadding),
                            )
                        }
                        if (downloadQueueExpanded) {
                            DownloadQueueSheet(navigator) { downloadQueueExpanded = false }
                        }

                        // Draw navigation bar scrim when needed
                        if (remember { isNavigationBarNeedsScrim() }) {
                            Spacer(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .windowInsetsBottomHeight(WindowInsets.navigationBars)
                                    .alpha(0.8f)
                                    .background(MaterialTheme.colorScheme.surfaceContainer),
                            )
                        }
                    }
                }

                // Pop source-related screens when incognito mode is turned off
                LaunchedEffect(Unit) {
                    preferences.incognitoMode.changes()
                        .drop(1)
                        .filter { !it }
                        .onEach {
                            val currentScreen = navigator.lastItem
                            if (currentScreen is BrowseSourceScreen ||
                                (currentScreen is MangaScreen && currentScreen.fromSource)
                            ) {
                                navigator.popUntilRoot()
                            }
                        }
                        .launchIn(this)

                    // AM (DISCORD) -->
                    connectionsPreferences.enableDiscordRPC.changes()
                        .drop(1)
                        .onEach {
                            if (it) {
                                DiscordRPCService.start(this@MainActivity.applicationContext)
                            } else {
                                DiscordRPCService.stop(this@MainActivity.applicationContext, 0L)
                            }
                        }.launchIn(this)

                    connectionsPreferences.discordRPCStatus.changes()
                        .drop(1)
                        .onEach {
                            with(DiscordRPCService) {
                                discordScope.launchIO {
                                    restart(this@MainActivity.applicationContext)
                                }
                            }
                        }.launchIn(this)
                    // <-- AM (DISCORD)
                }

                HandleOnNewIntent(navigator)

                // KMK -->
                RearmJobs()
                // KMK <--
                CheckForUpdates(
                    // KMK -->
                    // Upstream skips CheckForUpdates on recreation; it stays composed here so a saved
                    // pendingUpdate is still shown, and only the checks run on launch
                    isLaunch = isLaunch,
                    isShowingWhatsNew = {
                        komikkuPromptState?.value?.let { it != StartupChangelogPrompt.State.CLOSED } == true || showKmkChangelog
                    },
                    // KMK <--
                )
                ShowOnboarding()
            }

            // SY -->
            if (hasDebugOverlay) {
                val isDebugOverlayEnabled by remember {
                    DebugToggles.ENABLE_DEBUG_OVERLAY.asPref(lifecycleScope)
                }
                if (isDebugOverlayEnabled) {
                    DebugModeOverlay()
                }
            }
            // SY <--

            if (komikkuPrompt != null && showChangelog) {
                WhatsNewDialog(
                    onDismissRequest = komikkuPrompt::dismiss,
                    onOpenWhatsNew = {
                        lifecycleScope.launch {
                            try {
                                komikkuPrompt.open(
                                    fetch = {
                                        val result = AppUpdateChecker().getReleaseNotes()
                                        (result as? GetApplicationRelease.Result.NewUpdate)
                                            ?.release?.takeIf { it.info.isNotBlank() }
                                    },
                                    navigate = { release ->
                                        val destination = navigator
                                        if (destination == null) {
                                            false
                                        } else {
                                            destination.push(
                                                WhatsNewScreen(
                                                    currentVersion = BuildConfig.VERSION_NAME,
                                                    versionName = release.version,
                                                    changelogInfo = release.info,
                                                    releaseLink = release.releaseLink,
                                                ),
                                            )
                                            true
                                        }
                                    },
                                    onUnavailable = { context.toast(KMR.strings.error_load_internal) },
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                if (komikkuPrompt.state.value == StartupChangelogPrompt.State.PENDING) {
                                    context.toast(KMR.strings.error_load_internal)
                                }
                                logcat(LogPriority.ERROR, e)
                            }
                        }
                    },
                )
                // The KMK notice stays pending while the Komikku prompt is visible or loading.
            } else if (KmkRecsWhatsNewPolicy.shouldShowKmkDialog(showChangelog, showKmkChangelog)) {
                KmkRecsWhatsNewDialog(
                    onDismissRequest = {
                        showKmkChangelog = false
                        startupChangelog.acknowledgeKmkChangelog()
                    },
                    onOpenWhatsNew = {
                        showKmkChangelog = false
                        startupChangelog.acknowledgeKmkChangelog()
                        navigator?.push(KmkRecsWhatsNewScreen())
                    },
                )
            }
            // KMK <--

            // SY -->
            ConfigureExhDialog(run = runExhConfigureDialog, onRunning = { runExhConfigureDialog = false })
            // SY <--

            // Rendered at
            // the application composition root -- alongside the other always-reachable dialogs above
            // -- so a pending backup SAF cleanup offer stays visible/actionable regardless of which
            // screen is currently active, or whether CreateBackupScreen itself has been popped.
            BackupCleanupRecoveryDialog()
        }

        setSplashScreenExitAnimation(splashScreen)

        if (isLaunch && libraryPreferences.autoClearChapterCache.get()) {
            lifecycleScope.launchIO {
                chapterCache.clear()
            }
        }
    }

    // KMK -->
    override fun onPause() {
        super.onPause()
        MangaCoverMetadata.savePrefs()
    }
    // KMK <--

    override fun onProvideAssistContent(outContent: AssistContent) {
        super.onProvideAssistContent(outContent)
        when (val screen = navigator?.lastItem) {
            is AssistContentScreen -> {
                screen.onProvideAssistUrl()?.let { outContent.webUri = it.toUri() }
            }
        }
    }

    override fun reportFullyDrawn() {
        try {
            super.reportFullyDrawn()
        } catch (e: SecurityException) {
            // Some Samsung Android 9 to 11 builds deny the platform's fully drawn broadcast
            // and the report only feeds startup metrics, so it shouldn't crash the app
            logcat(LogPriority.WARN, e)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("downloadQueueExpanded", downloadQueueExpanded)
    }

    @Composable
    private fun HandleOnNewIntent(navigator: Navigator) {
        LaunchedEffect(navigator) {
            for (intent in incomingIntents) {
                handleIntentAction(intent, navigator)
            }
        }
    }

    // KMK -->
    @Composable
    private fun RearmJobs() {
        val context = LocalContext.current

        LaunchedEffect(Unit) {
            launchIO {
                try {
                    if (!LibraryUpdateJob.isPeriodicUpdateScheduled(context)) {
                        LibraryUpdateJob.setupTask(context)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            context,
                            stringResource(KMR.strings.job_failed_schedule_update_check, stringResource(MR.strings.unknown_error)),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
                try {
                    if (!BackupCreateJob.isPeriodicBackupScheduled(context)) {
                        BackupCreateJob.setupTask(context)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            context,
                            stringResource(KMR.strings.job_failed_schedule_backup_check, stringResource(MR.strings.unknown_error)),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            }
        }
    }
    // KMK <--

    @Composable
    private fun CheckForUpdates(
        // KMK -->
        isLaunch: Boolean,
        isShowingWhatsNew: () -> Boolean,
        // KMK <--
    ) {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow

        // KMK -->
        // Saved so a found update keeps waiting for the just-updated dialog if the activity is
        // recreated, as the recreated activity doesn't check again
        var pendingUpdate by rememberSaveable(stateSaver = PendingReleaseSaver) {
            mutableStateOf<Release?>(null)
        }
        // KMK <--

        // App updates
        LaunchedEffect(Unit) {
            if (updaterEnabled /* KMK --> */ && isLaunch /* KMK <-- */) {
                try {
                    // KMK -->
                    AppUpdateJob.setupTask(context)
                    // KMK <--
                    val result = AppUpdateChecker().checkForUpdate(context)
                    if (result is GetApplicationRelease.Result.NewUpdate) {
                        // KMK -->
                        // Pushed by the LaunchedEffect(pendingUpdate) below
                        pendingUpdate = result.release
                        // KMK <--
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e)
                }
            }
        }

        // KMK -->
        LaunchedEffect(pendingUpdate) {
            val release = pendingUpdate ?: return@LaunchedEffect
            // Show the new update after the just-updated dialog and What's new screen
            snapshotFlow {
                isShowingWhatsNew() || navigator.items.any { it is WhatsNewScreen || it is KmkRecsWhatsNewScreen }
            }
                .first { !it }
            val updateScreen = NewUpdateScreen(
                versionName = release.version,
                changelogInfo = release.info,
                releaseLink = release.releaseLink,
                downloadLink = release.downloadLink,
            )
            navigator.push(updateScreen)
            pendingUpdate = null
        }
        // KMK <--

        // Extensions updates
        LaunchedEffect(Unit) {
            // KMK -->
            if (!isLaunch) return@LaunchedEffect
            // KMK <--
            try {
                ExtensionApi().checkForUpdates(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e)
            }
        }
    }

    @Composable
    private fun ShowOnboarding() {
        val navigator = LocalNavigator.currentOrThrow

        LaunchedEffect(Unit) {
            if (!preferences.shownOnboardingFlow.get() && navigator.lastItem !is OnboardingScreen) {
                navigator.push(OnboardingScreen())
            }
        }
    }

    /**
     * Sets custom splash screen exit animation on devices prior to Android 12.
     *
     * When custom animation is used, status and navigation bar color will be set to transparent and will be restored
     * after the animation is finished.
     */
    @Suppress("Deprecation")
    private fun setSplashScreenExitAnimation(splashScreen: SplashScreen?) {
        val root = findViewById<View>(android.R.id.content)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && splashScreen != null) {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT

            splashScreen.setOnExitAnimationListener { splashProvider ->
                // For some reason the SplashScreen applies (incorrect) Y translation to the iconView
                splashProvider.iconView.translationY = 0F

                val activityAnim = ValueAnimator.ofFloat(1F, 0F).apply {
                    interpolator = LinearOutSlowInInterpolator()
                    duration = SPLASH_EXIT_ANIM_DURATION
                    addUpdateListener { va ->
                        val value = va.animatedValue as Float
                        root.translationY = value * 16.dpToPx
                    }
                }

                val splashAnim = ValueAnimator.ofFloat(1F, 0F).apply {
                    interpolator = FastOutSlowInInterpolator()
                    duration = SPLASH_EXIT_ANIM_DURATION
                    addUpdateListener { va ->
                        val value = va.animatedValue as Float
                        splashProvider.view.alpha = value
                    }
                    doOnEnd {
                        splashProvider.remove()
                    }
                }

                activityAnim.start()
                splashAnim.start()
            }
        }
    }

    private inline fun <reified T : SourceCheckScreen> Navigator.focusSourceCheck(screen: () -> T) {
        val current = lastItem
        if (current is T) current.focusSourceCheckStatus() else push(screen())
    }

    private fun handleIntentAction(intent: Intent, navigator: Navigator): Boolean {
        val notificationId = intent.getIntExtra("notificationId", -1)
        if (notificationId > -1) {
            NotificationReceiver.dismissNotification(
                applicationContext,
                notificationId,
                intent.getIntExtra("groupId", 0),
            )
        }

        val tabToOpen = when (intent.action) {
            Constants.SHORTCUT_LIBRARY -> HomeScreen.Tab.Library()
            Constants.SHORTCUT_MANGA -> {
                val idToOpen = intent.extras?.getLong(Constants.MANGA_EXTRA) ?: return false
                navigator.popUntilRoot()
                // KMK: after Use as main in the reader, offer Migrate / Copy for the old library entry
                val migrateFrom = intent.extras?.getLong(Constants.MIGRATE_FROM_MANGA_EXTRA, -1L)?.takeIf { it > 0 }
                if (migrateFrom != null) {
                    navigator.push(MangaScreen(idToOpen, migrateFromMangaId = migrateFrom))
                    return true
                }
                HomeScreen.Tab.Library(idToOpen)
            }
            Constants.SHORTCUT_UPDATES -> HomeScreen.Tab.Updates
            Constants.SHORTCUT_HISTORY -> HomeScreen.Tab.History
            Constants.SHORTCUT_SOURCES -> HomeScreen.Tab.Browse(false)
            Constants.SHORTCUT_EXTENSIONS -> HomeScreen.Tab.Browse(true)
            Constants.SHORTCUT_DOWNLOADS -> {
                downloadQueueExpanded = true
                return true
            }
            // KMK -->
            Constants.SHORTCUT_LIBRARY_UPDATE_ERRORS -> {
                navigator.popUntilRoot()
                HomeScreen.Tab.More(toDownloads = false, toLibraryUpdateErrors = true)
            }
            SourceCheckNotificationTarget.EVALUATION.action -> {
                navigator.focusSourceCheck<SourceEvaluationScreen> { SourceEvaluationScreen(SOURCE_CHECK_STATUS_ANCHOR) }
                return true
            }
            SourceCheckNotificationTarget.REFRESH_SUGGESTIONS.action -> {
                navigator.focusSourceCheck<FindNewSourcesScreen> { FindNewSourcesScreen(SOURCE_CHECK_STATUS_ANCHOR) }
                return true
            }
            SourceCheckNotificationTarget.SOURCE_MATCH.action -> {
                navigator.focusSourceCheck<RecommendationTasteTagsSettingsScreen> {
                    RecommendationTasteTagsSettingsScreen(SOURCE_CHECK_STATUS_ANCHOR)
                }
                return true
            }
            // KMK v0.9.0: from the "can't open the download folder" notice
            Constants.OPEN_STORAGE_LOCATION_SETTINGS -> {
                navigator.showSettingsPage(SettingsDataScreen, stringResource(MR.strings.pref_storage_location))
                null
            }
            Constants.OPEN_SYNC_SETTINGS -> {
                navigator.showSettingsPage(SettingsDataScreen, stringResource(SYMR.strings.pref_sync_now))
                null
            }
            Constants.OPEN_BACKUP_SETTINGS -> {
                navigator.showSettingsPage(
                    SettingsDataScreen,
                    stringResource(SettingsDataScreen.restorePreferenceKeyString),
                )
                null
            }
            Constants.OPEN_DISCORD_SETTINGS -> {
                navigator.showSettingsPage(SettingsDiscordScreen, stringResource(KMR.strings.pref_enable_discord_rpc))
                null
            }
            Constants.OPEN_ABOUT -> {
                navigator.showSettingsPage(AboutScreen(), stringResource(MR.strings.check_for_updates))
                null
            }
            Constants.OPEN_READER_SCHEDULE_SETTINGS -> {
                navigator.showSettingsPage(SettingsReaderScreen, stringResource(KMR.strings.reading_schedule_configure))
                null
            }
            // KMK v0.8.8: chapter-completion rating prompt's "rate other versions" step. Only
            // primitives travel through the Intent (manga id + rating int) — the actual
            // CrossExtensionMatchScreen/CrossExtensionMatchMode objects are constructed fresh here,
            // never serialized. Reuses the exact same CrossExtensionMatchScreen.fromMode(...) entry
            // point RatedMangaScreen's item menu already uses for "Find Other Versions".
            Constants.OPEN_CROSS_EXTENSION_MATCH_FOR_RATING -> {
                val mangaId = intent.extras?.getLong(Constants.CROSS_EXTENSION_MATCH_MANGA_ID_EXTRA) ?: return false
                val ratingValue = intent.extras?.getInt(Constants.CROSS_EXTENSION_MATCH_RATING_EXTRA) ?: return false
                val rating = tachiyomi.domain.taste.model.MangaRating.fromValue(ratingValue) ?: return false
                navigator.popUntilRoot()
                navigator.push(
                    exh.recs.matching.CrossExtensionMatchScreen.fromMode(
                        mangaId,
                        exh.recs.matching.CrossExtensionMatchMode.Rating(rating),
                    ),
                )
                null
            }
            // KMK OCR -->
            Constants.OPEN_OCR_SEARCH -> {
                navigator.popUntilRoot()
                navigator.push(exh.ocr.OcrSearchScreen())
                null
            }
            // KMK OCR <--
            Constants.SHORTCUT_MANGADEX_SETTINGS -> {
                navigator.showSettingsPage(SettingsMangadexScreen, SettingsMangadexScreen.loginTitle())
                null
            }
            // KMK <--
            Intent.ACTION_SEARCH, Intent.ACTION_SEND, "com.google.android.gms.actions.SEARCH_ACTION" -> {
                // If the intent match the "standard" Android search intent
                // or the Google-specific search intent (triggered by saying or typing "search *query* on *Tachiyomi*" in Google Search/Google Assistant)

                // Get the search query provided in extras, and if not null, perform a global search with it.
                val query = intent.getStringExtra(SearchManager.QUERY) ?: intent.getStringExtra(Intent.EXTRA_TEXT)
                if (!query.isNullOrEmpty()) {
                    navigator.popUntilRoot()
                    navigator.push(DeepLinkScreen(query))
                }
                null
            }
            // KMK v0.8.25: Best Version for a manga being read, to pick the version to read from
            INTENT_BEST_VERSION -> {
                val mangaId = intent.getLongExtra(Constants.MANGA_EXTRA, -1L)
                if (mangaId > 0L) {
                    navigator.popUntilRoot()
                    navigator.push(
                        exh.recs.bestversion.BestVersionCompareScreen(
                            originMangaId = mangaId,
                            returnSelection = intent.getBooleanExtra(EXTRA_ALTERNATE_SOURCE_RETURN_SELECTION, false),
                            requestedChapterNumber = intent.getDoubleExtra(EXTRA_COMPARE_CHAPTER_NUMBER, Double.NaN)
                                .takeIf { it.isFinite() },
                            requestedOriginChapterId = intent.getLongExtra(EXTRA_COMPARE_CHAPTER_ID, -1L)
                                .takeIf { it > 0L },
                        ),
                    )
                }
                null
            }
            INTENT_SEARCH -> {
                val query = intent.getStringExtra(INTENT_SEARCH_QUERY)
                if (!query.isNullOrEmpty()) {
                    val filter = intent.getStringExtra(INTENT_SEARCH_FILTER)
                    navigator.popUntilRoot()
                    navigator.push(
                        GlobalSearchScreen(
                            query,
                            filter,
                            intent.getBooleanExtra(EXTRA_ALTERNATE_SOURCE_RETURN_SELECTION, false),
                            intent.getLongExtra(INTENT_SEARCH_GROUP_OF, -1L).takeIf { it > 0L },
                        ),
                    )
                }
                null
            }
            Intent.ACTION_VIEW -> {
                // Handling opening of backup files
                val data = intent.data
                if (BackupDeepLinkPolicy.isAllowed(data?.scheme, data?.path)) {
                    navigator.popUntilRoot()
                    navigator.push(RestoreBackupScreen(data.toString()))
                }
                // Deep link to add extension repo
                else if (intent.scheme == "tachiyomi" && intent.data?.host == "add-repo") {
                    intent.data?.getQueryParameter("url")
                        ?.takeIf(ExtensionStoreUrlPolicy::isAllowed)
                        ?.let { repoUrl ->
                            navigator.popUntilRoot()
                            navigator.push(ExtensionStoresScreen(repoUrl))
                        }
                }
                null
            }
            else -> return false
        }

        if (tabToOpen != null) {
            // The tabs only change while they're on screen, so close any page covering them first.
            navigator.popUntilRoot()
            lifecycleScope.launch { HomeScreen.openTab(tabToOpen) }
        }

        ready = true
        return true
    }

    companion object {
        const val INTENT_SEARCH = "eu.kanade.tachiyomi.SEARCH"
        const val INTENT_BEST_VERSION = "eu.kanade.tachiyomi.BEST_VERSION"
        const val INTENT_SEARCH_QUERY = "query"
        const val INTENT_SEARCH_GROUP_OF = "group_of" // KMK
        const val INTENT_SEARCH_FILTER = "filter"
        const val EXTRA_ALTERNATE_SOURCE_RETURN_SELECTION = "alternate_source_return_selection"
        const val EXTRA_ALTERNATE_SOURCE_CHAPTER_URL = "alternate_source_chapter_url"
        const val EXTRA_ALTERNATE_SOURCE_PAGE = "alternate_source_page"
        const val EXTRA_COMPARE_CHAPTER_NUMBER = "compare_chapter_number"
        const val EXTRA_COMPARE_CHAPTER_ID = "compare_chapter_id"
        const val EXTRA_ALTERNATE_SOURCE_MANGA_ID = "alternate_source_manga_id"
    }
}

// Splash screen
private const val SPLASH_MIN_DURATION = 500 // ms
private const val SPLASH_MAX_DURATION = 5000 // ms
private const val SPLASH_EXIT_ANIM_DURATION = 400L // ms
private const val FIRST_PAINT_IDLE_DELAY_MS = 500L

// KMK -->
private val PendingReleaseSaver = listSaver<Release?, String>(
    save = { release ->
        release?.let { listOf(it.version, it.info, it.releaseLink, it.downloadLink) }.orEmpty()
    },
    restore = { saved ->
        saved.takeIf { it.size == 4 }?.let { (version, info, releaseLink, downloadLink) ->
            Release(version = version, info = info, releaseLink = releaseLink, downloadLink = downloadLink)
        }
    },
)
// KMK <--
