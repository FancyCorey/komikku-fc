package eu.kanade.tachiyomi.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.util.fastAll
import androidx.compose.ui.util.fastAny
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.presentation.category.components.ChangeCategoryDialog
import eu.kanade.presentation.library.DeleteLibraryMangaDialog
import eu.kanade.presentation.library.LibrarySettingsDialog
import eu.kanade.presentation.library.ResetInfoMangaDialog
import eu.kanade.presentation.library.components.LibraryContent
import eu.kanade.presentation.library.components.LibraryToolbar
import eu.kanade.presentation.library.components.SyncFavoritesConfirmDialog
import eu.kanade.presentation.library.components.SyncFavoritesProgressDialog
import eu.kanade.presentation.library.components.SyncFavoritesWarningDialog
import eu.kanade.presentation.library.components.sectionTitle
import eu.kanade.presentation.manga.components.LibraryBottomActionMenu
import eu.kanade.presentation.more.onboarding.GETTING_STARTED_URL
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.connections.discord.DiscordRPCService
import eu.kanade.tachiyomi.data.connections.discord.DiscordScreen
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.sync.SyncDataJob
import eu.kanade.tachiyomi.ui.browse.source.SourcesScreen
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.ui.category.CategoryScreen
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.util.system.toast
import exh.favorites.FavoritesSyncStatus
import exh.recs.RecommendsScreen
import exh.recs.batch.RecommendationSearchBottomSheetDialog
import exh.recs.batch.RecommendationSearchProgressDialog
import exh.recs.batch.SearchStatus
import exh.recs.links.BulkGroupSuggestionsScreen
import exh.recs.links.LinkGroupManagementScreen
import exh.recs.loved.LovedMangaScreen
import exh.recs.loved.RatedMangaScreen
import exh.source.MERGED_SOURCE_ID
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import mihon.feature.migration.config.MigrationConfigScreen
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.model.LibraryGroup
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.source.local.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import androidx.compose.ui.res.stringResource as androidStringResource

data object LibraryTab : Tab {
    private fun readResolve(): Any = LibraryTab

    override val options: TabOptions
        @Composable
        get() {
            val isSelected = LocalTabNavigator.current.current.key == key
            val image = AnimatedImageVector.animatedVectorResource(R.drawable.anim_library_enter)
            return TabOptions(
                index = 0u,
                title = stringResource(MR.strings.label_library),
                icon = rememberAnimatedVectorPainter(image, isSelected),
            )
        }

    override suspend fun onReselect(navigator: Navigator) {
        requestOpenSettingsSheet()
    }

    // KMK F2-05.0 (KFC-V0.8.21-FIX2-CORRECTIVE-RECHECK-AND-RELEASE-PROGRAM): a lightweight,
    // companion-level readiness signal -- same established pattern as this object's own
    // librarySearchEvent/openTabEvent-style singletons used elsewhere in this codebase for
    // cross-screen communication without full DI -- exposing whether LibraryScreenModel's real
    // [LibraryScreenModel.State.isLoading] has finished its FIRST transition to false. This is the
    // one genuinely truthful "Library tab has real content" signal: it can only be set from inside
    // this Tab's own Content() composable, which Voyager only composes at all when this Tab is
    // both the visible screen (HomeScreen is navigator.lastItem, not OnboardingScreen or
    // NewUpdateScreen) AND the currently selected tab. See MainActivity's ReportDrawnWhen wiring,
    // which combines this with an explicit navigator.lastItem check for a belt-and-suspenders
    // predicate that structurally cannot fire during onboarding, a blocking update dialog, or
    // Library's own initial load.
    //
    // KMK F2-05.0.1 (KFC-V0.8.21-FIX2-CORRECTIVE-RECHECK-AND-RELEASE-PROGRAM) lifecycle
    // correction: this field lives on a process-lifetime Kotlin `object`, so once it latches
    // `true` it survives a same-process Activity recreation (e.g. configuration change) even
    // though `androidx.activity.compose.ReportDrawnWhen`'s own predicate is evaluated fresh on
    // that NEW Activity instance's first composition, with no built-in gate on that instance
    // having actually measured/laid out/drawn its own Library content yet (confirmed by reading
    // ReportDrawnWhen's and FullyDrawnReporter's actual AndroidX source: the predicate is
    // observed via a plain SnapshotStateObserver read at composition time, and
    // Activity.reportFullyDrawn() is gated only on a reporter-count reaching zero, not on any
    // draw/layout completion signal of its own). [resetForNewActivityInstance] closes that gap:
    // [eu.kanade.tachiyomi.ui.main.MainActivity.onCreate] calls it unconditionally, before Compose
    // content is ever set, so every fresh Activity instance -- true cold start, same-process
    // recreation, or process-death relaunch -- starts this signal at `false` and can only latch
    // `true` again once ITS OWN LibraryTab.Content() observes ITS OWN LibraryScreenModel's real
    // isLoading transition to false. `onCreate()` is a hard, unambiguous ordering boundary (it
    // completes before the Composition that could set this back to `true` is even created), so
    // this fix is race-free by construction rather than dependent on Compose effect-ordering.
    private val _isInitiallyLoaded = MutableStateFlow(false)
    val isInitiallyLoaded: StateFlow<Boolean> = _isInitiallyLoaded.asStateFlow()

    fun resetForNewActivityInstance() {
        _isInitiallyLoaded.value = false
    }

    // KMK F2-05.0.1: stable, locale- and text-independent Compose semantics tag for the
    // Library-ready destination -- same established pattern as
    // eu.kanade.presentation.more.onboarding.ONBOARDING_ACCEPT_BUTTON_TEST_TAG. Applied to the
    // Scaffold's content slot exactly when state.isLoading is false (the identical condition that
    // latches isInitiallyLoaded), covering both the populated-library and empty-library ready
    // states -- not just the populated branch -- so an automation check for "Library reached its
    // ready state" cannot spuriously fail against a genuinely empty but fully-loaded library.
    const val LIBRARY_READY_CONTENT_TEST_TAG = "library_ready_content"

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val haptic = LocalHapticFeedback.current

        val screenModel = rememberScreenModel { LibraryScreenModel() }
        val settingsScreenModel = rememberScreenModel { LibrarySettingsScreenModel() }
        val state by screenModel.state.collectAsState()

        val snackbarHostState = remember { SnackbarHostState() }

        val onClickRefresh: (Category?) -> Boolean = { category ->
            // SY -->
            val started = LibraryUpdateJob.startNow(
                context = context,
                // KMK -->
                scope = state.activeScope.takeIf { category != null && state.groupType == LibraryGroup.BY_DEFAULT },
                // KMK <--
                group = state.groupType,
                groupExtra = when (state.groupType) {
                    LibraryGroup.BY_DEFAULT -> null
                    LibraryGroup.BY_SOURCE, LibraryGroup.BY_TRACK_STATUS -> category?.id?.toString()
                    LibraryGroup.BY_STATUS -> category?.id?.minus(1)?.toString()
                    else -> null
                },
            )
            // SY <--
            scope.launch {
                val msgRes = when {
                    !started -> MR.strings.update_already_running
                    category != null -> MR.strings.updating_category
                    else -> MR.strings.updating_library
                }
                snackbarHostState.showSnackbar(context.stringResource(msgRes))
            }
            started
        }

        Scaffold(
            topBar = { scrollBehavior ->
                val title = state.getToolbarTitle(
                    defaultTitle = stringResource(MR.strings.label_library),
                    defaultCategoryTitle = stringResource(MR.strings.label_default),
                    page = state.coercedActiveCategoryIndex,
                )
                // KMK: without tabs the title names the open category, so it also has the arrow
                val titleCategory = state.displayedCategories.getOrNull(state.coercedActiveCategoryIndex)
                    ?.takeIf { !state.showCategoryTabs && state.getSections(it).isNotEmpty() }
                LibraryToolbar(
                    hasActiveFilters = state.hasActiveFilters,
                    selectedCount = state.selection.size,
                    title = /* KMK --> */ titleCategory?.let { state.getFoldedSection(it) }?.let { folded ->
                        title.copy(
                            text = sectionTitle(title.text, folded),
                            numberOfManga = title.numberOfManga?.let { folded.mangaIds.size },
                        )
                    } ?: /* KMK <-- */ title,
                    onClickUnselectAll = screenModel::clearSelection,
                    onClickSelectAll = screenModel::selectAll,
                    onClickInvertSelection = screenModel::invertSelection,
                    onClickFilter = screenModel::showSettingsDialog,
                    onClickRefresh = { onClickRefresh(state.activeCategory) },
                    onClickGlobalUpdate = { onClickRefresh(null) },
                    onClickOpenRandomManga = {
                        scope.launch {
                            val randomItem = screenModel.getRandomLibraryItemForCurrentCategory()
                            if (randomItem != null) {
                                navigator.push(MangaScreen(randomItem.libraryManga.manga.id))
                            } else {
                                snackbarHostState.showSnackbar(
                                    context.stringResource(MR.strings.information_no_entries_found),
                                )
                            }
                        }
                    },
                    onClickSyncNow = {
                        if (!SyncDataJob.isRunning(context)) {
                            SyncDataJob.startNow(context, manual = true)
                        } else {
                            context.toast(SYMR.strings.sync_in_progress)
                        }
                    },
                    // SY -->
                    onClickSyncExh = screenModel::openFavoritesSyncDialog.takeIf { state.showSyncExh },
                    isSyncEnabled = state.isSyncEnabled,
                    // SY <--
                    searchQuery = state.searchQuery,
                    // KMK --> v0.7.36: Library toolbar shortcuts for Loved/Liked/Disliked manga
                    onClickFindDuplicates = { navigator.push(BulkGroupSuggestionsScreen(findDuplicates = true)) },
                    onClickLovedManga = { navigator.push(LovedMangaScreen()) },
                    onClickLikedManga = { navigator.push(RatedMangaScreen(MangaRating.LIKE.value)) },
                    onClickDislikedManga = { navigator.push(RatedMangaScreen(MangaRating.DISLIKE.value)) },
                    onClickNotInterestedManga = { navigator.push(RatedMangaScreen(MangaRating.NOT_INTERESTED.value)) },
                    showSectionRow = state.showSectionRow,
                    onToggleSectionRow = screenModel::toggleSectionRow.takeIf { titleCategory != null },
                    // KMK <--
                    onSearchQueryChange = screenModel::search,
                    onInvalidateDownloadCache = { context ->
                        Injekt.get<DownloadCache>().invalidateCache()
                        context.toast(MR.strings.download_cache_invalidated)
                    },
                    // For scroll overlay when no tab
                    scrollBehavior = scrollBehavior.takeIf { !state.showCategoryTabs },
                )
            },
            bottomBar = {
                LibraryBottomActionMenu(
                    visible = state.selectionMode,
                    // KMK v0.9.0
                    onTrackLocallyClicked = {
                        val selection = state.selectedManga.filterNot { it.source == MERGED_SOURCE_ID }.map { it.id }
                        screenModel.clearSelection()
                        if (selection.isEmpty()) {
                            context.toast(SYMR.strings.no_valid_entry)
                        } else {
                            navigator.push(exh.recs.links.TrackLocallyBatchScreen(selection))
                        }
                    },
                    onChangeCategoryClicked = screenModel::openChangeCategoryDialog,
                    onMarkAsReadClicked = { screenModel.markReadSelection(true) },
                    onMarkAsUnreadClicked = { screenModel.markReadSelection(false) },
                    onDownloadClicked = screenModel::performDownloadAction
                        .takeIf { state.selectedManga.fastAll { !it.isLocal() } },
                    onDeleteClicked = screenModel::openDeleteMangaDialog,
                    onMigrateClicked = {
                        val selection = state
                            // KMK -->
                            .selectedManga
                            .filterNot { it.source == MERGED_SOURCE_ID }
                            .map { it.id }
                        // KMK <--
                        screenModel.clearSelection()
                        // KMK -->
                        if (selection.isEmpty()) {
                            context.toast(SYMR.strings.no_valid_entry)
                        } else {
                            // KMK <--
                            navigator.push(MigrationConfigScreen(selection))
                        }
                    },
                    // KMK -->
                    onMergeClicked = {
                        if (state.selection.size == 1) {
                            val manga = state.selectedManga.first()
                            // Invoke merging for this manga
                            screenModel.clearSelection()
                            val smartSearchConfig = SourcesScreen.SmartSearchConfig(manga.title, manga.id)
                            navigator.push(SourcesScreen(smartSearchConfig))
                        } else if (state.selection.isNotEmpty()) {
                            // Invoke multiple merge
                            val selectedManga = state.selectedManga
                            screenModel.clearSelection()
                            scope.launchIO {
                                val mergingMangas = selectedManga.filterNot { it.source == MERGED_SOURCE_ID }
                                val mergedMangaId = screenModel.smartSearchMerge(selectedManga.toPersistentList())
                                snackbarHostState.showSnackbar(context.stringResource(SYMR.strings.entry_merged))
                                if (mergedMangaId != null) {
                                    val result = snackbarHostState.showSnackbar(
                                        message = context.stringResource(KMR.strings.action_remove_merged),
                                        actionLabel = context.stringResource(MR.strings.action_remove),
                                        withDismissAction = true,
                                    )
                                    if (result == SnackbarResult.ActionPerformed) {
                                        screenModel.removeMangas(
                                            mangas = mergingMangas,
                                            deleteFromLibrary = true,
                                            deleteChapters = false,
                                        )
                                    }
                                    navigator.push(MangaScreen(mergedMangaId))
                                } else {
                                    snackbarHostState.showSnackbar(context.stringResource(SYMR.strings.merged_references_invalid))
                                }
                            }
                        } else {
                            screenModel.clearSelection()
                            context.toast(SYMR.strings.no_valid_entry)
                        }
                    },
                    onSelectionUpdateClicked = {
                        scope.launch {
                            val msgRes = try {
                                if (screenModel.updateSelectedManga()) KMR.strings.updating else MR.strings.update_already_running
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                MR.strings.unknown_error
                            }
                            snackbarHostState.showSnackbar(context.stringResource(msgRes))
                        }
                    },
                    // KMK <--
                    // SY -->
                    onClickCleanTitles = screenModel::cleanTitles.takeIf { state.showCleanTitles },
                    onClickCollectRecommendations = screenModel::showRecommendationSearchDialog.takeIf { state.selection.size > 1 },
                    onClickAddToMangaDex = screenModel::syncMangaToDex.takeIf { state.showAddToMangadex },
                    // KMK -->
                    // onClickResetInfo = screenModel::resetInfo.takeIf { state.showResetInfo },
                    onClickResetInfo = screenModel::openResetInfoMangaDialog.takeIf { state.showResetInfo },
                    // KMK <--
                    // SY <--
                )
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        ) { contentPadding ->
            // KMK F2-05.0.1: tags the entire content slot with LIBRARY_READY_CONTENT_TEST_TAG
            // exactly when state.isLoading is false -- the identical condition that latches
            // isInitiallyLoaded -- so an automation check can distinguish "still loading" from
            // "genuinely ready" regardless of whether the ready library turns out empty or
            // populated.
            val layoutDirection = LocalLayoutDirection.current
            val bottomPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding())
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .let { if (!state.isLoading) it.testTag(LIBRARY_READY_CONTENT_TEST_TAG) else it }
                    .padding(
                        start = contentPadding.calculateStartPadding(layoutDirection),
                        top = contentPadding.calculateTopPadding(),
                        end = contentPadding.calculateEndPadding(layoutDirection),
                    ),
            ) {
                if (!state.isLoading && !state.selectionMode) {
                    ListItem(
                        headlineContent = { Text(androidStringResource(R.string.library_manga_groups)) },
                        modifier = Modifier.clickable(role = Role.Button) {
                            navigator.push(LinkGroupManagementScreen())
                        },
                        trailingContent = {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }

                when {
                    state.isLoading -> {
                        LoadingScreen(Modifier.padding(bottomPadding))
                    }
                    state.searchQuery.isNullOrEmpty() && !state.hasActiveFilters && state.isLibraryEmpty -> {
                        // KMK v0.9.0 -->: next steps for a new reader, which they can hide; the guide stays one tap away
                        val (getStartedHidden, hideGetStarted) = exh.gettingstarted.rememberGetStartedHidden()
                        if (!getStartedHidden) {
                            androidx.compose.foundation.layout.Column(
                                modifier = Modifier
                                    .padding(bottomPadding)
                                    .fillMaxSize()
                                    .verticalScroll(androidx.compose.foundation.rememberScrollState())
                                    .padding(MaterialTheme.padding.medium),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                exh.gettingstarted.GetStartedCard(
                                    progress = exh.gettingstarted.rememberGetStartedProgress(),
                                    onHide = hideGetStarted,
                                    onOpenStores = {
                                        navigator.push(eu.kanade.presentation.more.settings.screen.browse.ExtensionStoresScreen())
                                    },
                                    onOpenExtensions = { scope.launch { HomeScreen.openTab(HomeScreen.Tab.Browse(toExtensions = true)) } },
                                    onOpenBrowse = { scope.launch { HomeScreen.openTab(HomeScreen.Tab.Browse()) } },
                                    onOpenGuide = { navigator.push(exh.gettingstarted.GettingStartedScreen()) },
                                )
                            }
                        } else {
                            EmptyScreen(
                                stringRes = MR.strings.information_empty_library,
                                modifier = Modifier.padding(bottomPadding),
                                actions = persistentListOf(
                                    EmptyScreenAction(
                                        stringRes = KMR.strings.getting_started_title,
                                        icon = Icons.AutoMirrored.Outlined.HelpOutline,
                                        onClick = { navigator.push(exh.gettingstarted.GettingStartedScreen()) },
                                    ),
                                ),
                            )
                        }
                        // KMK <--
                    }
                    else -> {
                        LibraryContent(
                            categories = state.displayedCategories,
                            // KMK -->
                            activeCategoryIndex = state.coercedActiveCategoryIndex,
                            // KMK <--
                            searchQuery = state.searchQuery,
                            selection = state.selection,
                            contentPadding = bottomPadding,
                            currentPage = state.coercedActiveCategoryIndex,
                            hasActiveFilters = state.hasActiveFilters,
                            showPageTabs = state.showCategoryTabs || !state.searchQuery.isNullOrEmpty(),
                            onChangeCurrentPage = screenModel::updateActiveCategoryIndex,
                            onClickManga = { navigator.push(MangaScreen(it)) },
                            onContinueReadingClicked = { it: LibraryManga ->
                                scope.launchIO {
                                    val chapter = screenModel.getNextUnreadChapter(it.manga)
                                    if (chapter != null) {
                                        context.startActivity(
                                            ReaderActivity.newIntent(context, it.manga.id, chapter.id),
                                        )
                                    } else {
                                        snackbarHostState.showSnackbar(context.stringResource(MR.strings.no_next_chapter))
                                    }
                                }
                                Unit
                            }.takeIf { state.showMangaContinueButton },
                            onToggleSelection = screenModel::toggleSelection,
                            onToggleRangeSelection = { category, manga ->
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                screenModel.toggleRangeSelection(category, manga)
                            },
                            onRefresh = { onClickRefresh(state.activeCategory) },
                            onGlobalSearchClicked = {
                                navigator.push(GlobalSearchScreen(screenModel.state.value.searchQuery ?: ""))
                            },
                            getItemCountForCategory = { state.getItemCountForCategory(it) },
                            getDisplayMode = { screenModel.getDisplayMode() },
                            getColumnsForOrientation = { screenModel.getColumnsForOrientation(it) },
                            getItemsForCategory = { state.getItemsForCategory(it) },
                            // KMK -->
                            showCounts = state.showMangaCount || !state.searchQuery.isNullOrEmpty(),
                            getSections = { state.getSections(it) },
                            getShownSection = { state.getShownSection(it) },
                            onPickSection = screenModel::pickSection,
                            showSectionRow = state.showSectionRow,
                            getFoldedSection = { state.getFoldedSection(it) },
                            onToggleSectionRow = screenModel::toggleSectionRow,
                            // KMK <--
                        )
                    }
                }
            }
        }

        val onDismissRequest = screenModel::closeDialog
        when (val dialog = state.dialog) {
            is LibraryScreenModel.Dialog.SettingsSheet -> run {
                LibrarySettingsDialog(
                    onDismissRequest = onDismissRequest,
                    screenModel = settingsScreenModel,
                    category = state.activeCategory,
                    // SY -->
                    hasCategories = state.libraryData.categories.fastAny { !it.isSystemCategory },
                    // SY <--
                    // KMK -->
                    categories = state.libraryData.categories.filterNot(Category::isSystemCategory),
                    // KMK <--
                )
            }
            is LibraryScreenModel.Dialog.ChangeCategory -> {
                ChangeCategoryDialog(
                    initialSelection = dialog.initialSelection,
                    onDismissRequest = onDismissRequest,
                    onEditCategories = {
                        // KMK -->
                        // screenModel.clearSelection()
                        // KMK <--
                        navigator.push(CategoryScreen())
                    },
                    onConfirm = { include, exclude ->
                        screenModel.clearSelection()
                        screenModel.setMangaCategories(dialog.manga, include, exclude)
                    },
                )
            }
            is LibraryScreenModel.Dialog.DeleteManga -> {
                DeleteLibraryMangaDialog(
                    containsLocalManga = dialog.manga.any(Manga::isLocal),
                    onDismissRequest = onDismissRequest,
                    onConfirm = { deleteManga, deleteChapter ->
                        screenModel.removeMangas(dialog.manga, deleteManga, deleteChapter)
                        screenModel.clearSelection()
                    },
                )
            }
            // KMK -->
            is LibraryScreenModel.Dialog.ResetInfoManga -> {
                ResetInfoMangaDialog(
                    onDismissRequest = onDismissRequest,
                    onConfirm = { screenModel.resetInfo(dialog.manga.map(Manga::id)) },
                )
            }
            // KMK <--
            // SY -->
            LibraryScreenModel.Dialog.SyncFavoritesWarning -> {
                SyncFavoritesWarningDialog(
                    onDismissRequest = onDismissRequest,
                    onAccept = {
                        onDismissRequest()
                        screenModel.onAcceptSyncWarning()
                    },
                )
            }
            LibraryScreenModel.Dialog.SyncFavoritesConfirm -> {
                SyncFavoritesConfirmDialog(
                    onDismissRequest = onDismissRequest,
                    onAccept = {
                        onDismissRequest()
                        screenModel.runSync()
                    },
                )
            }
            is LibraryScreenModel.Dialog.RecommendationSearchSheet -> {
                RecommendationSearchBottomSheetDialog(
                    onDismissRequest = onDismissRequest,
                    onSearchRequest = {
                        onDismissRequest()
                        screenModel.clearSelection()
                        screenModel.runRecommendationSearch(dialog.manga)
                    },
                )
            }
            // SY <--
            null -> {}
        }

        // SY -->
        SyncFavoritesProgressDialog(
            status = screenModel.favoritesSync.status.collectAsState().value,
            setStatusIdle = { screenModel.favoritesSync.status.value = FavoritesSyncStatus.Idle },
            openManga = { navigator.push(MangaScreen(it)) },
        )

        RecommendationSearchProgressDialog(
            status = screenModel.recommendationSearch.status.collectAsState().value,
            setStatusIdle = { screenModel.recommendationSearch.status.value = SearchStatus.Idle },
            setStatusCancelling = { screenModel.recommendationSearch.status.value = SearchStatus.Cancelling },
        )
        // SY <--

        BackHandler(enabled = state.selectionMode || state.searchQuery != null) {
            when {
                state.selectionMode -> screenModel.clearSelection()
                state.searchQuery != null -> screenModel.search(null)
            }
        }

        LaunchedEffect(state.selectionMode, state.dialog) {
            HomeScreen.showBottomNav(!state.selectionMode)
        }

        LaunchedEffect(state.isLoading) {
            if (!state.isLoading) {
                (context as? MainActivity)?.ready = true
                // KMK F2-05.0: latches true permanently on Library's first genuine data-loaded
                // transition -- see isInitiallyLoaded's own KDoc.
                _isInitiallyLoaded.value = true

                // AM (DISCORD) -->
                with(DiscordRPCService) {
                    discordScope.launchIO { setScreen(context, DiscordScreen.LIBRARY) }
                }
                // <-- AM (DISCORD)
            }
        }

        // SY -->
        val recSearchState by screenModel.recommendationSearch.status.collectAsState()
        LaunchedEffect(recSearchState) {
            when (val current = recSearchState) {
                is SearchStatus.Finished.WithResults -> {
                    RecommendsScreen.Args.MergedSourceMangas(current.results)
                        .let(::RecommendsScreen)
                        .let(navigator::push)

                    screenModel.recommendationSearch.status.value = SearchStatus.Idle
                }
                is SearchStatus.Finished.WithoutResults -> {
                    context.toast(SYMR.strings.rec_no_results)
                    screenModel.recommendationSearch.status.value = SearchStatus.Idle
                }
                is SearchStatus.Cancelling -> {
                    screenModel.cancelRecommendationSearch()
                    screenModel.recommendationSearch.status.value = SearchStatus.Idle
                }
                else -> {}
            }
        }
        // SY <--

        LaunchedEffect(Unit) {
            launch { queryEvent.receiveAsFlow().collect(screenModel::search) }
            launch { requestSettingsSheetEvent.receiveAsFlow().collectLatest { screenModel.showSettingsDialog() } }
        }
    }

    // For invoking search from other screen
    private val queryEvent = Channel<String>()
    suspend fun search(query: String) = queryEvent.send(query)

    // For opening settings sheet in LibraryController
    private val requestSettingsSheetEvent = Channel<Unit>()
    private suspend fun requestOpenSettingsSheet() = requestSettingsSheetEvent.send(Unit)
}
