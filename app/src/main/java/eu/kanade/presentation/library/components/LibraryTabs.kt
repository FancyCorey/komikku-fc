package eu.kanade.presentation.library.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import eu.kanade.presentation.category.visualName
import eu.kanade.tachiyomi.ui.library.LibrarySection
import tachiyomi.domain.category.model.Category
import tachiyomi.presentation.core.components.material.TabText

@Composable
internal fun LibraryTabs(
    categories: List<Category>,
    pagerState: PagerState,
    getItemCountForCategory: (Category) -> Int?,
    onTabItemClick: (Int) -> Unit,
    // KMK -->
    hasSections: (Category) -> Boolean,
    showSectionRow: Boolean,
    getFoldedSection: (Category) -> LibrarySection?,
    // KMK <--
) {
    val currentPageIndex = pagerState.currentPage.coerceAtMost(categories.lastIndex)
    Column(modifier = Modifier.zIndex(2f)) {
        PrimaryScrollableTabRow(
            selectedTabIndex = currentPageIndex,
            edgePadding = 0.dp,
            // TODO: use default when width is fixed upstream
            // https://issuetracker.google.com/issues/242879624
            divider = {},
        ) {
            categories.forEachIndexed { index, category ->
                // KMK -->
                val foldable = currentPageIndex == index && hasSections(category)
                val folded = if (foldable) getFoldedSection(category) else null
                // KMK <--
                Tab(
                    selected = currentPageIndex == index,
                    onClick = { onTabItemClick(index) },
                    text = {
                        // KMK -->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // KMK <--
                            TabText(
                                text = /* KMK --> */ sectionTitle(category.visualName, folded) /* KMK <-- */,
                                badgeCount = getItemCountForCategory(category)
                                    // KMK -->
                                    ?.let { folded?.mangaIds?.size ?: it },
                                // KMK <--
                            )
                            // KMK -->
                            if (foldable) LibrarySectionArrow(open = showSectionRow)
                        }
                        // KMK <--
                    },
                    unselectedContentColor = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        HorizontalDivider()
    }
}
