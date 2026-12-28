package eu.kanade.presentation.library.components

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.FlipToBack
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.SearchToolbar
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.components.Pill
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.theme.active

@Composable
fun LibraryToolbar(
    hasActiveFilters: Boolean,
    selectedCount: Int,
    title: LibraryToolbarTitle,
    onClickUnselectAll: () -> Unit,
    onClickSelectAll: () -> Unit,
    onClickInvertSelection: () -> Unit,
    onClickFilter: () -> Unit,
    onClickRefresh: () -> Unit,
    onClickGlobalUpdate: () -> Unit,
    onClickOpenRandomManga: () -> Unit,
    onClickSyncNow: () -> Unit,
    // SY -->
    onClickSyncExh: (() -> Unit)?,
    isSyncEnabled: Boolean,
    // SY <--
    searchQuery: String?,
    onSearchQueryChange: (String?) -> Unit,
    scrollBehavior: TopAppBarScrollBehavior?,
    onInvalidateDownloadCache: (Context) -> Unit,
    // KMK --> v0.7.36: Loved/Liked/Disliked quick access from Library toolbar
    onClickFindDuplicates: (() -> Unit)? = null,
    onClickLovedManga: (() -> Unit)? = null,
    onClickLikedManga: (() -> Unit)? = null,
    onClickDislikedManga: (() -> Unit)? = null,
    onClickNotInterestedManga: (() -> Unit)? = null,
    showSectionRow: Boolean = false,
    onToggleSectionRow: (() -> Unit)? = null,
    // KMK <--
) = when {
    selectedCount > 0 -> LibrarySelectionToolbar(
        selectedCount = selectedCount,
        onClickUnselectAll = onClickUnselectAll,
        onClickSelectAll = onClickSelectAll,
        onClickInvertSelection = onClickInvertSelection,
    )
    else -> LibraryRegularToolbar(
        title = title,
        hasFilters = hasActiveFilters,
        searchQuery = searchQuery,
        onSearchQueryChange = onSearchQueryChange,
        onClickFilter = onClickFilter,
        onClickRefresh = onClickRefresh,
        onClickGlobalUpdate = onClickGlobalUpdate,
        onClickOpenRandomManga = onClickOpenRandomManga,
        onClickSyncNow = onClickSyncNow,
        // SY -->
        onClickSyncExh = onClickSyncExh,
        isSyncEnabled = isSyncEnabled,
        // SY <--
        scrollBehavior = scrollBehavior,
        onInvalidateDownloadCache = onInvalidateDownloadCache,
        // KMK --> v0.7.36
        onClickFindDuplicates = onClickFindDuplicates,
        onClickLovedManga = onClickLovedManga,
        onClickLikedManga = onClickLikedManga,
        onClickDislikedManga = onClickDislikedManga,
        onClickNotInterestedManga = onClickNotInterestedManga,
        showSectionRow = showSectionRow,
        onToggleSectionRow = onToggleSectionRow,
        // KMK <--
    )
}

@Composable
private fun LibraryRegularToolbar(
    title: LibraryToolbarTitle,
    hasFilters: Boolean,
    searchQuery: String?,
    onSearchQueryChange: (String?) -> Unit,
    onClickFilter: () -> Unit,
    onClickRefresh: () -> Unit,
    onClickGlobalUpdate: () -> Unit,
    onClickOpenRandomManga: () -> Unit,
    onClickSyncNow: () -> Unit,
    // SY -->
    onClickSyncExh: (() -> Unit)?,
    isSyncEnabled: Boolean,
    // SY <--
    scrollBehavior: TopAppBarScrollBehavior?,
    onInvalidateDownloadCache: (Context) -> Unit,
    // KMK --> v0.7.36: Loved/Liked/Disliked quick access
    onClickFindDuplicates: (() -> Unit)? = null,
    onClickLovedManga: (() -> Unit)? = null,
    onClickLikedManga: (() -> Unit)? = null,
    onClickDislikedManga: (() -> Unit)? = null,
    onClickNotInterestedManga: (() -> Unit)? = null,
    showSectionRow: Boolean = false,
    onToggleSectionRow: (() -> Unit)? = null,
    // KMK <--
) {
    val context = LocalContext.current
    val pillAlpha = if (isSystemInDarkTheme()) 0.12f else 0.08f
    SearchToolbar(
        placeholderText = stringResource(KMR.strings.library_search_hint),
        titleContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                // KMK -->
                modifier = if (onToggleSectionRow != null) {
                    Modifier
                        .clip(MaterialTheme.shapes.small)
                        .clickable(role = Role.Button, onClick = onToggleSectionRow)
                        .heightIn(min = 48.dp)
                } else {
                    Modifier
                },
                // KMK <--
            ) {
                Text(
                    text = title.text,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, false),
                    overflow = TextOverflow.Ellipsis,
                )
                if (title.numberOfManga != null) {
                    Pill(
                        text = "${title.numberOfManga}",
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = pillAlpha),
                        fontSize = 14.sp,
                    )
                }
                // KMK -->
                if (onToggleSectionRow != null) LibrarySectionArrow(open = showSectionRow)
                // KMK <--
            }
        },
        searchQuery = searchQuery,
        onChangeSearchQuery = onSearchQueryChange,
        actions = {
            val filterTint = if (hasFilters) MaterialTheme.colorScheme.active else LocalContentColor.current
            AppBarActions(
                persistentListOf(
                    AppBar.Action(
                        title = stringResource(MR.strings.action_filter),
                        icon = Icons.Outlined.FilterList,
                        iconTint = filterTint,
                        onClick = onClickFilter,
                    ),
                    AppBar.OverflowAction(
                        title = stringResource(MR.strings.action_update_library),
                        onClick = onClickGlobalUpdate,
                    ),
                    AppBar.OverflowAction(
                        title = stringResource(MR.strings.action_update_category),
                        onClick = onClickRefresh,
                    ),
                    AppBar.OverflowAction(
                        title = stringResource(MR.strings.action_open_random_manga),
                        onClick = onClickOpenRandomManga,
                    ),
                    AppBar.OverflowAction(
                        title = stringResource(MR.strings.pref_invalidate_download_cache),
                        onClick = {
                            onInvalidateDownloadCache(context)
                        },
                    ),
                ).builder().apply {
                    // SY -->
                    if (onClickSyncExh != null) {
                        add(
                            AppBar.OverflowAction(
                                title = stringResource(SYMR.strings.sync_favorites),
                                onClick = onClickSyncExh,
                            ),
                        )
                    }
                    if (isSyncEnabled) {
                        add(
                            AppBar.OverflowAction(
                                title = stringResource(SYMR.strings.sync_library),
                                onClick = onClickSyncNow,
                            ),
                        )
                    }
                    // SY <--
                    // KMK --> v0.7.36: Loved/Liked/Disliked quick access overflow items
                    if (onClickFindDuplicates != null) {
                        add(
                            AppBar.OverflowAction(
                                title = stringResource(KMR.strings.find_duplicates_title),
                                onClick = onClickFindDuplicates,
                            ),
                        )
                    }
                    if (onClickLovedManga != null) {
                        add(
                            AppBar.OverflowAction(
                                title = stringResource(KMR.strings.loved_manga_title),
                                onClick = onClickLovedManga,
                            ),
                        )
                    }
                    if (onClickLikedManga != null) {
                        add(
                            AppBar.OverflowAction(
                                title = stringResource(KMR.strings.liked_manga_title),
                                onClick = onClickLikedManga,
                            ),
                        )
                    }
                    if (onClickDislikedManga != null) {
                        add(
                            AppBar.OverflowAction(
                                title = stringResource(KMR.strings.disliked_manga_title),
                                onClick = onClickDislikedManga,
                            ),
                        )
                    }
                    // KMK: the same four rated lists as the For You menu
                    if (onClickNotInterestedManga != null) {
                        add(
                            AppBar.OverflowAction(
                                title = stringResource(KMR.strings.not_interested_manga_title),
                                onClick = onClickNotInterestedManga,
                            ),
                        )
                    }
                    // KMK <--
                }.build(),
            )
        },
        scrollBehavior = scrollBehavior,
    )
}

@Composable
private fun LibrarySelectionToolbar(
    selectedCount: Int,
    onClickUnselectAll: () -> Unit,
    onClickSelectAll: () -> Unit,
    onClickInvertSelection: () -> Unit,
) {
    AppBar(
        titleContent = { Text(text = "$selectedCount") },
        actions = {
            AppBarActions(
                persistentListOf(
                    AppBar.Action(
                        title = stringResource(MR.strings.action_select_all),
                        icon = Icons.Outlined.SelectAll,
                        onClick = onClickSelectAll,
                    ),
                    AppBar.Action(
                        title = stringResource(MR.strings.action_select_inverse),
                        icon = Icons.Outlined.FlipToBack,
                        onClick = onClickInvertSelection,
                    ),
                ),
            )
        },
        isActionMode = true,
        onCancelActionMode = onClickUnselectAll,
    )
}

@Immutable
data class LibraryToolbarTitle(
    val text: String,
    val numberOfManga: Int? = null,
)
