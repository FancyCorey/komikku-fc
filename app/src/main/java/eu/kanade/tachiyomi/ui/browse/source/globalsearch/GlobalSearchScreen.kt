package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.core.util.ifSourcesLoaded
import eu.kanade.presentation.browse.GlobalSearchScreen
import eu.kanade.presentation.browse.components.BulkFavoriteDialogs
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.browse.BulkFavoriteScreenModel
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceScreen
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import exh.recs.bestversion.BestVersionCompareScreen
import exh.recs.links.LibraryGroupSuggestionPlanner
import tachiyomi.domain.manga.model.Manga
import tachiyomi.presentation.core.screens.LoadingScreen

class GlobalSearchScreen(
    val searchQuery: String = "",
    private val extensionFilter: String? = null,
    private val returnSelection: Boolean = false,
    // KMK: a manga whose group's other names are searched too
    private val groupOf: Long? = null,
) : Screen() {

    @Composable
    override fun Content() {
        if (!ifSourcesLoaded()) {
            LoadingScreen()
            return
        }

        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        var restoredSearchQuery by rememberSaveable { mutableStateOf(searchQuery) }

        val screenModel = rememberScreenModel {
            GlobalSearchScreenModel(
                initialQuery = restoredSearchQuery,
                initialExtensionFilter = extensionFilter,
                returnSelection = returnSelection,
                groupOf = groupOf,
            )
        }
        val state by screenModel.state.collectAsState()
        val compareHits = remember(state.filteredItems, state.searchQuery) {
            if (returnSelection) {
                emptyList()
            } else {
                bestVersionSearchHits(
                    state.searchQuery,
                    state.filteredItems.values.filterIsInstance<SearchItemResult.Success>().flatMap { it.result },
                )
            }
        }
        var showSingleLoadingScreen by remember {
            mutableStateOf(
                searchQuery.isNotEmpty() &&
                    !extensionFilter.isNullOrEmpty() &&
                    GlobalSearchSelectionPolicy.shouldAutoSelect(returnSelection, state.total),
            )
        }

        // KMK -->
        val bulkFavoriteScreenModel = rememberScreenModel { BulkFavoriteScreenModel() }
        val bulkFavoriteState by bulkFavoriteScreenModel.state.collectAsState()

        val haptic = LocalHapticFeedback.current

        BackHandler(enabled = bulkFavoriteState.selectionMode) {
            bulkFavoriteScreenModel.backHandler()
        }
        // KMK v0.8.24: opened from the reader to pick an alternate source, system Back must return to the reader like the
        // top-bar arrow does. Without this it popped to the library behind the search screen.
        BackHandler(enabled = returnSelection && !bulkFavoriteState.selectionMode) {
            (context as? android.app.Activity)?.finish()
        }
        // KMK <--

        if (showSingleLoadingScreen) {
            LoadingScreen()

            LaunchedEffect(state.items) {
                when (val result = state.items.values.singleOrNull()) {
                    SearchItemResult.Loading -> return@LaunchedEffect
                    is SearchItemResult.Success -> {
                        val manga = result.result.singleOrNull()
                        if (manga != null) {
                            if (returnSelection) {
                                finishWithSelection(context, manga.id)
                            } else {
                                navigator.replace(MangaScreen(manga.id, true))
                            }
                        } else {
                            // Backoff to result screen
                            showSingleLoadingScreen = false
                        }
                    }
                    else -> showSingleLoadingScreen = false
                }
            }
        } else {
            GlobalSearchScreen(
                state = state,
                navigateUp = {
                    if (returnSelection) {
                        (context as? android.app.Activity)?.finish()
                    } else {
                        navigator.pop()
                    }
                },
                onChangeSearchQuery = { query ->
                    restoredSearchQuery = query.orEmpty()
                    screenModel.updateSearchQuery(query)
                },
                onSearch = { screenModel.search() },
                getManga = { screenModel.getManga(it) },
                onChangeSearchFilter = screenModel::setSourceFilter,
                onToggleResults = screenModel::toggleFilterResults,
                onClickSource = {
                    navigator.push(
                        BrowseSourceScreen(
                            sourceId = it.id,
                            listingQuery = state.searchQuery,
                            returnSelection = returnSelection,
                        ),
                    )
                },
                onClickItem = { manga ->
                    // KMK -->
                    if (bulkFavoriteState.selectionMode) {
                        bulkFavoriteScreenModel.toggleSelection(manga)
                    } else if (returnSelection) {
                        finishWithSelection(context, manga.id)
                    } else {
                        // KMK <--
                        navigator.push(MangaScreen(manga.id, true))
                    }
                },
                onLongClickItem = { manga ->
                    // KMK -->
                    if (returnSelection) {
                        Unit
                    } else if (!bulkFavoriteState.selectionMode) {
                        bulkFavoriteScreenModel.addRemoveManga(manga, haptic)
                    } else {
                        // KMK <--
                        navigator.push(MangaScreen(manga.id, true))
                    }
                },
                // KMK -->
                bulkFavoriteScreenModel = bulkFavoriteScreenModel,
                hasPinnedSources = screenModel.hasPinnedSources(),
                sourceCategories = screenModel.sourceCategories,
                onChangeSourceCategory = screenModel::setSourceCategory,
                onCompareVersions = compareHits.takeIf { it.size > 1 }?.let { matches ->
                    {
                        navigator.push(BestVersionCompareScreen(matches.first().id, existingSearchHits = matches.map { it.id }))
                    }
                },
                // KMK <--
            )
        }

        // KMK -->
        BulkFavoriteDialogs(
            bulkFavoriteScreenModel = bulkFavoriteScreenModel,
            dialog = bulkFavoriteState.dialog,
        )
        // KMK <--
    }

    private fun finishWithSelection(context: android.content.Context, mangaId: Long) {
        val activity = context as? android.app.Activity ?: return
        activity.setResult(
            android.app.Activity.RESULT_OK,
            android.content.Intent().putExtra(MainActivity.EXTRA_ALTERNATE_SOURCE_MANGA_ID, mangaId),
        )
        activity.finish()
    }
}

/** Compare a concrete title using the hits already fetched by Global Search. */
internal fun bestVersionSearchHits(query: String?, hits: List<Manga>): List<Manga> {
    val title = LibraryGroupSuggestionPlanner.normalize(query.orEmpty())
    if (title.isBlank()) return emptyList()
    val matches = hits.filter { manga ->
        title == LibraryGroupSuggestionPlanner.normalize(manga.title) ||
            title == LibraryGroupSuggestionPlanner.normalize(manga.ogTitle)
    }.distinctBy { it.source to it.url }
    if (matches.map { it.source }.distinct().size < 2) return emptyList()
    return matches.take(24)
}
