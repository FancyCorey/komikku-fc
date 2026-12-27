package eu.kanade.presentation.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.ui.browse.BulkFavoriteScreenModel
import eu.kanade.tachiyomi.ui.browse.feed.FeedScreenModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun TabbedScreen(
    titleRes: StringResource,
    tabs: ImmutableList<TabContent>,
    state: PagerState = rememberPagerState { tabs.size },
    searchQuery: String? = null,
    onChangeSearchQuery: (String?) -> Unit = {},
    // KMK -->
    feedScreenModel: FeedScreenModel,
    bulkFavoriteScreenModel: BulkFavoriteScreenModel,
    // KMK: a long press on any tab opens this, such as the Browse tab editor
    onLongPressTabs: (() -> Unit)? = null,
    onLongPressTabsLabel: String? = null,
    // KMK <--
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val selectedPage = clampTabbedScreenPage(state.currentPage, tabs.size)

    LaunchedEffect(tabs.size) {
        if (state.currentPage != selectedPage) {
            state.scrollToPage(selectedPage)
        }
    }

    // KMK -->
    val feedState by feedScreenModel.state.collectAsState()
    val bulkFavoriteState by bulkFavoriteScreenModel.state.collectAsState()
    // KMK <--

    Scaffold(
        topBar = {
            val tab = tabs[selectedPage]
            val searchEnabled = tab.searchEnabled
            // KMK -->
            if (bulkFavoriteState.selectionMode) {
                BulkSelectionToolbar(
                    selectedCount = bulkFavoriteState.selection.size,
                    isRunning = bulkFavoriteState.isRunning,
                    onClickClearSelection = bulkFavoriteScreenModel::toggleSelectionMode,
                    onChangeCategoryClick = bulkFavoriteScreenModel::addFavorite,
                    onSelectAll = {
                        feedState.items?.let { result ->
                            result.mapNotNull { it.results }
                                .flatten()
                                .forEach { bulkFavoriteScreenModel.select(it) }
                        }
                    },
                    onReverseSelection = {
                        feedState.items?.let { result ->
                            result.mapNotNull { it.results }
                                .flatten()
                                .let { bulkFavoriteScreenModel.reverseSelection(it) }
                        }
                    },
                )
            } else {
                // KMK <--
                SearchToolbar(
                    titleContent = { AppBarTitle(stringResource(titleRes)) },
                    searchEnabled = searchEnabled,
                    searchQuery = if (searchEnabled) searchQuery else null,
                    onChangeSearchQuery = onChangeSearchQuery,
                    actions = { AppBarActions(tab.actions) },
                )
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { contentPadding ->
        Column(
            modifier = Modifier.padding(
                top = contentPadding.calculateTopPadding(),
                start = contentPadding.calculateStartPadding(LocalLayoutDirection.current),
                end = contentPadding.calculateEndPadding(LocalLayoutDirection.current),
            ),
        ) {
            BoxWithConstraints {
                val labels = tabs.map { stringResource(it.titleRes) }
                val scrollable = tabs.size > FIXED_TAB_ROW_MAX || tabLabelsNeedScroll(maxWidth, labels, tabs.map { it.badgeNumber })
                val tabItems: @Composable () -> Unit = {
                    tabs.forEachIndexed { index, tab ->
                        Tab(
                            selected = selectedPage == index,
                            onClick = { scope.launch { state.animateScrollToPage(index) } },
                            // KMK -->
                            modifier = if (onLongPressTabs != null) {
                                Modifier.longPressInsteadOfClick(onLongPressTabsLabel, onLongPressTabs)
                            } else {
                                Modifier
                            },
                            // KMK <--
                            content = {
                                AdaptiveTabLabel(labels[index], scrollable, this@BoxWithConstraints.maxWidth, tab.badgeNumber)
                            },
                            unselectedContentColor = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                if (scrollable) {
                    PrimaryScrollableTabRow(
                        selectedTabIndex = selectedPage,
                        modifier = Modifier.zIndex(1f),
                        edgePadding = 0.dp,
                        tabs = tabItems,
                    )
                } else {
                    PrimaryTabRow(
                        selectedTabIndex = selectedPage,
                        modifier = Modifier.zIndex(1f),
                        tabs = tabItems,
                    )
                }
            }

            HorizontalPager(
                modifier = Modifier.fillMaxSize(),
                state = state,
                verticalAlignment = Alignment.Top,
            ) { page ->
                // KMK: the pager prepares the next tab early, which froze the open one. A tab is built when it comes into view.
                val inView by remember(state, page) {
                    derivedStateOf {
                        page == state.currentPage || page == state.targetPage ||
                            state.layoutInfo.visiblePagesInfo.any { it.index == page }
                    }
                }
                if (!inView) return@HorizontalPager
                tabs.getOrNull(page)?.content(
                    PaddingValues(bottom = contentPadding.calculateBottomPadding()),
                    snackbarHostState,
                )
            }
        }
    }
}

// KMK -->
/** A long press runs [onLongPress] and the tap that ends it does not also select the tab. */
private fun Modifier.longPressInsteadOfClick(label: String?, onLongPress: () -> Unit): Modifier = this
    .pointerInput(onLongPress) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                waitForUpOrCancellation(PointerEventPass.Initial)
            }
            if (released == null) {
                onLongPress()
                // swallow the rest of this press so the tab under it is not tapped
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        }
    }
    .semantics {
        onLongClick(label = label) {
            onLongPress()
            true
        }
    }
// KMK <--

internal fun clampTabbedScreenPage(currentPage: Int, tabCount: Int): Int =
    currentPage.coerceIn(0, (tabCount - 1).coerceAtLeast(0))

data class TabContent(
    val titleRes: StringResource,
    val badgeNumber: Int? = null,
    val searchEnabled: Boolean = false,
    val actions: ImmutableList<AppBar.AppBarAction> = persistentListOf(),
    val content: @Composable (contentPadding: PaddingValues, snackbarHostState: SnackbarHostState) -> Unit,
)

// KMK v0.8.25
private const val FIXED_TAB_ROW_MAX = 4
