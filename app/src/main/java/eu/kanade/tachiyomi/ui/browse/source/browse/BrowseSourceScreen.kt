package eu.kanade.tachiyomi.ui.browse.source.browse

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.core.util.ifSourcesLoaded
import eu.kanade.presentation.browse.BrowseLoadSnackbar
import eu.kanade.presentation.browse.BrowseSourceContent
import eu.kanade.presentation.browse.BrowseSourceTitlePolicy
import eu.kanade.presentation.browse.MissingSourceScreen
import eu.kanade.presentation.browse.components.BrowseSourceToolbar
import eu.kanade.presentation.browse.components.BulkFavoriteDialogs
import eu.kanade.presentation.browse.components.RemoveMangaDialog
import eu.kanade.presentation.browse.components.SavedSearchCreateDialog
import eu.kanade.presentation.browse.components.SavedSearchDeleteDialog
import eu.kanade.presentation.browse.components.SavedSearchEditDialog
import eu.kanade.presentation.category.components.ChangeCategoryDialog
import eu.kanade.presentation.components.BulkSelectionToolbar
import eu.kanade.presentation.manga.DuplicateMangaDialog
import eu.kanade.presentation.more.settings.screen.SettingsEhScreen
import eu.kanade.presentation.util.AssistContentScreen
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.DebugBrowseFixtureSource
import eu.kanade.tachiyomi.source.getHomeUrlOrNull
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.online.all.MangaDex
import eu.kanade.tachiyomi.ui.browse.BulkFavoriteScreenModel
import eu.kanade.tachiyomi.ui.browse.extension.details.SourcePreferencesScreen
import eu.kanade.tachiyomi.ui.browse.source.SourcesScreen
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceScreenModel.Listing
import eu.kanade.tachiyomi.ui.category.CategoryScreen
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.ui.setting.SettingsScreen
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import eu.kanade.tachiyomi.util.system.toast
import exh.md.follows.MangaDexFollowsScreen
import exh.recs.ForYouExclusionStatus
import exh.source.ExhPreferences
import exh.source.anyIs
import exh.source.getMainSource
import exh.source.isEhBasedSource
import exh.ui.smartsearch.SmartSearchScreen
import exh.util.rememberEvaluationModeEnabled
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import mihon.feature.migration.dialog.MigrateMangaDialog
import mihon.presentation.core.util.collectAsLazyPagingItems
import tachiyomi.core.common.Constants
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.source.model.StubSource
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.source.local.LocalSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

data class BrowseSourceScreen(
    val sourceId: Long,
    private val listingQuery: String?,
    // SY -->
    private val filtersJson: String? = null,
    private val savedSearch: Long? = null,
    private val forYouRestrictionsJson: String? = null,
    /** being set when called from [SmartSearchScreen] or when click on a manga from this screen
     * which was previously opened from `SmartSearchScreen` */
    private val smartSearchConfig: SourcesScreen.SmartSearchConfig? = null,
    // SY <--
    private val returnSelection: Boolean = false,
) : Screen(), AssistContentScreen {

    private var assistUrl: String? = null

    override fun onProvideAssistUrl() = assistUrl

    @Composable
    override fun Content() {
        if (!ifSourcesLoaded()) {
            LoadingScreen()
            return
        }

        var visitFiltersJson by rememberSaveable(sourceId, filtersJson, forYouRestrictionsJson, savedSearch) {
            mutableStateOf<String?>(null)
        }
        val isForYouBrowseVisit = forYouRestrictionsJson != null
        val screenModel = rememberScreenModel {
            BrowseSourceScreenModel(
                sourceId = sourceId,
                listingQuery = listingQuery,
                // SY -->
                filtersJson = filtersJson,
                savedSearch = savedSearch,
                forYouRestrictionsJson = forYouRestrictionsJson,
                visitFiltersJson = visitFiltersJson.takeIf { isForYouBrowseVisit },
                // SY <--
            )
        }
        val state by screenModel.state.collectAsState()
        val evaluationModeEnabled = rememberEvaluationModeEnabled()

        val navigator = LocalNavigator.currentOrThrow
        val navigateUp: () -> Unit = {
            when {
                !state.isUserQuery && state.toolbarQuery != null -> screenModel.setToolbarQuery(null)
                else -> navigator.pop()
            }
        }

        // SY -->
        val context = LocalContext.current
        // SY <--

        // KMK -->
        screenModel.source.let {
            // KMK <--
            if (it is StubSource) {
                if (screenModel.isResolvingSource) {
                    LoadingScreen()
                } else {
                    MissingSourceScreen(
                        source = it,
                        navigateUp = navigateUp,
                    )
                }
                return
            }
        }

        val scope = rememberCoroutineScope()
        val haptic = LocalHapticFeedback.current
        val uriHandler = LocalUriHandler.current
        val snackbarHostState = remember { SnackbarHostState() }

        LaunchedEffect(screenModel.hasInvalidForYouRestrictionContext) {
            if (screenModel.hasInvalidForYouRestrictionContext) {
                snackbarHostState.showSnackbar(
                    context.stringResource(KMR.strings.rec_browse_restrictions_unavailable),
                )
            }
        }

        val onHelpClick = { uriHandler.openUri(LocalSource.HELP_URL) }
        val onWebViewClick = f@{
            val source = screenModel.source as? HttpSource ?: return@f
            // KMK -->
            // An extension that fails to give its URL would crash the app
            val url = source.getHomeUrlOrNull() ?: return@f
            // KMK <--
            navigator.push(
                WebViewScreen(
                    url = /* KMK --> */ url /* KMK <-- */,
                    initialTitle = BrowseSourceTitlePolicy.resolve(evaluationModeEnabled, source.id) {
                        source.name
                    },
                    sourceId = source.id,
                ),
            )
        }

        // KMK -->
        val bulkFavoriteScreenModel = rememberScreenModel { BulkFavoriteScreenModel() }
        val bulkFavoriteState by bulkFavoriteScreenModel.state.collectAsState()

        BackHandler(enabled = bulkFavoriteState.selectionMode) {
            bulkFavoriteScreenModel.backHandler()
        }
        // KMK <--

        LaunchedEffect(screenModel.source) {
            // KMK -->
            assistUrl = (screenModel.source as? HttpSource)?.getHomeUrlOrNull()
            // KMK <--
        }

        // KMK -->
        // Komikku's MangaDex, which the follows need, not the extension's own source kept when building it failed
        val isMangaDex = screenModel.source.getMainSource<MangaDex>() != null
        // KMK <--

        // KMK -->
        val exclusions = screenModel.forYouExclusionRead?.collectAsState()?.value
        val mangaList = key(exclusions) { screenModel.mangaPagerFlowFlow.collectAsLazyPagingItems() }

        val isHentaiEnabled: Boolean = Injekt.get<ExhPreferences>().isHentaiEnabled.get()
        val isConfigurableSource = screenModel.source.anyIs<ConfigurableSource>() ||
            (screenModel.source.isEhBasedSource() && isHentaiEnabled)
        // KMK <--

        Scaffold(
            topBar = {
                Column(
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.surface)
                        .pointerInput(Unit) {},
                ) {
                    // KMK -->
                    if (bulkFavoriteState.selectionMode) {
                        BulkSelectionToolbar(
                            selectedCount = bulkFavoriteState.selection.size,
                            isRunning = bulkFavoriteState.isRunning,
                            onClickClearSelection = bulkFavoriteScreenModel::toggleSelectionMode,
                            onChangeCategoryClick = bulkFavoriteScreenModel::addFavorite,
                            onSelectAll = {
                                mangaList.itemSnapshotList.items
                                    .map { it.value.first }
                                    .forEach { bulkFavoriteScreenModel.select(it) }
                            },
                            onReverseSelection = {
                                mangaList.itemSnapshotList.items
                                    .map { it.value.first }
                                    .let { bulkFavoriteScreenModel.reverseSelection(it) }
                            },
                        )
                    } else {
                        // KMK <--
                        BrowseSourceToolbar(
                            searchQuery = state.toolbarQuery,
                            onSearchQueryChange = screenModel::setToolbarQuery,
                            source = screenModel.source,
                            displayMode = screenModel.displayMode
                                // KMK -->
                                .takeIf {
                                    !screenModel.source.isEhBasedSource() || !screenModel.ehentaiBrowseDisplayMode
                                },
                            // KMK <--
                            onDisplayModeChange = { screenModel.displayMode = it },
                            navigateUp = navigateUp,
                            onWebViewClick = onWebViewClick,
                            onHelpClick = onHelpClick,
                            // KMK -->
                            onToggleIncognito = screenModel::toggleIncognitoMode,
                            onSettingsClick = {
                                when {
                                    screenModel.source.isEhBasedSource() && isHentaiEnabled ->
                                        navigator.push(SettingsScreen(page = SettingsEhScreen))
                                    screenModel.source.anyIs<ConfigurableSource>() ->
                                        navigator.push(SourcePreferencesScreen(sourceId))
                                    else -> {}
                                }
                            }.takeIf { isConfigurableSource },
                            // KMK <--
                            onSearch = screenModel::search,
                            // KMK -->
                            toggleSelectionMode = bulkFavoriteScreenModel::toggleSelectionMode,
                            isRunning = bulkFavoriteState.isRunning,
                            // KMK <--
                        )
                    }

                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = MaterialTheme.padding.small),
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    ) {
                        FilterChip(
                            selected = state.listing == Listing.Popular,
                            onClick = {
                                screenModel.resetFilters()
                                visitFiltersJson = null
                                screenModel.setListing(Listing.Popular)
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Favorite,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(FilterChipDefaults.IconSize),
                                )
                            },
                            label = {
                                Text(text = stringResource(MR.strings.popular))
                            },
                        )
                        // KMK: The local source supports its own latest list.
                        if (screenModel.source.supportsLatest) {
                            FilterChip(
                                selected = state.listing == Listing.Latest,
                                onClick = {
                                    screenModel.resetFilters()
                                    visitFiltersJson = null
                                    screenModel.setListing(Listing.Latest)
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.NewReleases,
                                        contentDescription = null,
                                        modifier = Modifier
                                            .size(FilterChipDefaults.IconSize),
                                    )
                                },
                                label = {
                                    Text(text = stringResource(MR.strings.latest))
                                },
                            )
                        }
                        if (/* SY --> */ state.filterable /* SY <-- */) {
                            FilterChip(
                                selected = state.listing is Listing.Search &&
                                    // KMK -->
                                    (state.listing as Listing.Search).savedSearchId == null,
                                // KMK <--
                                onClick = screenModel::openFilterSheet,
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.FilterList,
                                        contentDescription = null,
                                        modifier = Modifier
                                            .size(FilterChipDefaults.IconSize),
                                    )
                                },
                                label = {
                                    // SY -->
                                    Text(
                                        text = if (state.filters.isNotEmpty()) {
                                            stringResource(MR.strings.action_filter)
                                        } else {
                                            stringResource(MR.strings.action_search)
                                        },
                                    )
                                    // SY <--
                                },
                            )
                        }
                        // KMK -->
                        state.savedSearches.forEach { savedSearch ->
                            FilterChip(
                                selected = state.listing is Listing.Search &&
                                    (state.listing as Listing.Search).savedSearchId == savedSearch.id,
                                onClick = {
                                    visitFiltersJson = null
                                    screenModel.onSavedSearch(savedSearch) {
                                        context.toast(it)
                                    }
                                },
                                label = {
                                    Text(
                                        text = savedSearch.name,
                                    )
                                },
                            )
                        }
                        // KMK <--
                    }

                    HorizontalDivider()
                }
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState, snackbar = { BrowseLoadSnackbar(it) }) },
        ) { paddingValues ->
            if (exclusions != null && exclusions.keys == null) {
                ForYouExclusionStatus(exclusions, screenModel::retryForYouExclusions, Modifier.padding(paddingValues))
                return@Scaffold
            }
            BrowseSourceContent(
                source = screenModel.source,
                // Use the rebound source identity for presentation policy. The route argument can
                // outlive an asynchronous source-manager rebind, while the rendered source is the
                // authoritative owner of the visible error/empty state.
                sourceId = screenModel.source.id,
                isDeterministicFixtureSource = BuildConfig.DEBUG &&
                    screenModel.source.id == DebugBrowseFixtureSource.ID &&
                    screenModel.browseFixtureFailureMode == BrowseDebugFixtureMode.SOURCE_UNAVAILABLE.prefValue,
                mangaList = mangaList,
                columns = screenModel.getColumnsPreference(LocalConfiguration.current.orientation),
                // SY -->
                ehentaiBrowseDisplayMode = screenModel.ehentaiBrowseDisplayMode,
                // SY <--
                displayMode = screenModel.displayMode,
                snackbarHostState = snackbarHostState,
                contentPadding = paddingValues,
                onWebViewClick = onWebViewClick,
                onHelpClick = { uriHandler.openUri(Constants.URL_HELP) },
                onLocalSourceHelpClick = onHelpClick,
                onMangaClick = { manga ->
                    // KMK -->
                    if (bulkFavoriteState.selectionMode) {
                        bulkFavoriteScreenModel.toggleSelection(manga)
                    } else if (returnSelection) {
                        finishWithSelection(context, manga.id)
                    } else {
                        // KMK <--
                        navigator.push(
                            MangaScreen(
                                mangaId = manga.id,
                                // KMK -->
                                // Finding the entry to be merged to, so we don't want to expand description
                                // so that user can see the `Merge to another` button
                                fromSource = smartSearchConfig == null,
                                // KMK <--
                                smartSearchConfig = smartSearchConfig,
                            ),
                        )
                    }
                },
                onMangaLongClick = { manga ->
                    // KMK -->
                    if (returnSelection) {
                        Unit
                    } else {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (bulkFavoriteState.selectionMode) {
                            navigator.push(MangaScreen(manga.id, true))
                        } else {
                            // KMK <--
                            scope.launchIO {
                                val duplicates = screenModel.getDuplicateLibraryManga(manga)
                                when {
                                    manga.favorite -> screenModel.setDialog(BrowseSourceScreenModel.Dialog.RemoveManga(manga))
                                    duplicates.isNotEmpty() -> screenModel.setDialog(
                                        BrowseSourceScreenModel.Dialog.AddDuplicateManga(manga, duplicates),
                                    )
                                    else -> screenModel.addFavorite(manga)
                                }
                            }
                        }
                    }
                },
                // KMK -->
                selection = bulkFavoriteState.selection,
                // KMK <--
            )
        }

        val onDismissRequest = { screenModel.setDialog(null) }
        when (val dialog = state.dialog) {
            is BrowseSourceScreenModel.Dialog.Filter -> {
                SourceFilterDialog(
                    onDismissRequest = onDismissRequest,
                    filters = state.filters,
                    onReset = {
                        screenModel.resetFilters()
                        visitFiltersJson = screenModel.serializeVisitFilters().takeIf { isForYouBrowseVisit }
                    },
                    onFilter = { screenModel.search(filters = state.filters) },
                    onUpdate = { filters ->
                        screenModel.setFilters(filters)
                        visitFiltersJson = screenModel.serializeVisitFilters(filters).takeIf { isForYouBrowseVisit }
                    },
                    // SY -->
                    startExpanded = screenModel.startExpanded,
                    onSave = screenModel::onSaveSearch,
                    savedSearches = state.savedSearches,
                    onSavedSearch = { search ->
                        visitFiltersJson = null
                        screenModel.onSavedSearch(search) {
                            context.toast(it)
                        }
                    },
                    onSavedSearchPress = screenModel::onSavedSearchPress,
                    // KMK -->
                    onSavedSearchPressDesc = stringResource(KMR.strings.saved_searches_delete),
                    // KMK <--
                    openMangaDexRandom = if (/* KMK --> */ isMangaDex /* KMK <-- */) {
                        {
                            screenModel.onMangaDexRandom {
                                navigator.replace(
                                    BrowseSourceScreen(
                                        sourceId,
                                        "id:$it",
                                    ),
                                )
                            }
                        }
                    } else {
                        null
                    },
                    openMangaDexFollows = if (/* KMK --> */ isMangaDex /* KMK <-- */) {
                        {
                            // KMK -->
                            // navigator.replace(MangaDexFollowsScreen(sourceId))
                            navigator.push(MangaDexFollowsScreen(sourceId))
                            // KMK <--
                        }
                    } else {
                        null
                    },
                    // SY <--
                )
            }
            is BrowseSourceScreenModel.Dialog.AddDuplicateManga -> {
                DuplicateMangaDialog(
                    duplicates = dialog.duplicates,
                    onDismissRequest = onDismissRequest,
                    onConfirm = { screenModel.addFavorite(dialog.manga) },
                    onOpenManga = { navigator.push(MangaScreen(it.id)) },
                    onMigrate = { screenModel.setDialog(BrowseSourceScreenModel.Dialog.Migrate(dialog.manga, it)) },
                    // KMK -->
                    targetManga = dialog.manga,
                    // KMK <--
                )
            }

            is BrowseSourceScreenModel.Dialog.Migrate -> {
                MigrateMangaDialog(
                    current = dialog.current,
                    target = dialog.target,
                    // Initiated from the context of [dialog.target] so we show [dialog.current].
                    onClickTitle = { navigator.push(MangaScreen(dialog.current.id)) },
                    onDismissRequest = onDismissRequest,
                )
            }
            is BrowseSourceScreenModel.Dialog.RemoveManga -> {
                RemoveMangaDialog(
                    onDismissRequest = onDismissRequest,
                    onConfirm = {
                        screenModel.changeMangaFavorite(dialog.manga)
                    },
                    mangaToRemove = dialog.manga,
                )
            }
            is BrowseSourceScreenModel.Dialog.ChangeMangaCategory -> {
                ChangeCategoryDialog(
                    initialSelection = dialog.initialSelection,
                    onDismissRequest = onDismissRequest,
                    onEditCategories = { navigator.push(CategoryScreen()) },
                    onConfirm = { include, _ ->
                        screenModel.changeMangaFavorite(dialog.manga)
                        screenModel.moveMangaToCategories(dialog.manga, include)
                    },
                )
            }
            is BrowseSourceScreenModel.Dialog.CreateSavedSearch -> SavedSearchCreateDialog(
                onDismissRequest = onDismissRequest,
                currentSavedSearches = dialog.currentSavedSearches,
                saveSearch = screenModel::saveSearch,
            )
            // KMK -->
            is BrowseSourceScreenModel.Dialog.EditSavedSearch -> SavedSearchEditDialog(
                onDismissRequest = onDismissRequest,
                name = dialog.name,
                currentSavedSearches = dialog.currentSavedSearches,
                onRename = { screenModel.renameSearch(dialog.id, it) },
                onDelete = { screenModel.askDeleteSearch(dialog.id, dialog.name) },
            )
            // KMK <--
            is BrowseSourceScreenModel.Dialog.DeleteSavedSearch -> SavedSearchDeleteDialog(
                onDismissRequest = onDismissRequest,
                name = dialog.name,
                deleteSavedSearch = {
                    screenModel.deleteSearch(dialog.idToDelete)
                },
            )
            else -> {}
        }

        // KMK -->
        // Bulk-favorite actions only
        BulkFavoriteDialogs(
            bulkFavoriteScreenModel = bulkFavoriteScreenModel,
            dialog = bulkFavoriteState.dialog,
        )
        // KMK <--

        LaunchedEffect(Unit) {
            queryEvent.receiveAsFlow()
                .collectLatest {
                    when (it) {
                        is SearchType.Genre -> screenModel.searchGenre(it.txt)
                        is SearchType.Text -> screenModel.search(it.txt)
                    }
                }
        }
    }

    private fun finishWithSelection(context: android.content.Context, mangaId: Long) {
        val activity = context as? android.app.Activity ?: return
        activity.setResult(
            android.app.Activity.RESULT_OK,
            android.content.Intent().putExtra(MainActivity.EXTRA_ALTERNATE_SOURCE_MANGA_ID, mangaId),
        )
        activity.finish()
    }

    suspend fun search(query: String) = queryEvent.send(SearchType.Text(query))
    suspend fun searchGenre(name: String) = queryEvent.send(SearchType.Genre(name))

    companion object {
        private val queryEvent = Channel<SearchType>()
    }

    sealed class SearchType(val txt: String) {
        class Text(txt: String) : SearchType(txt)
        class Genre(txt: String) : SearchType(txt)
    }
}
