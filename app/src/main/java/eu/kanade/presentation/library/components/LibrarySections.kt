package eu.kanade.presentation.library.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.library.LibrarySection
import tachiyomi.presentation.core.components.material.padding

// KMK: the sub-categories of the open tab.

const val LIBRARY_SECTION_ROW_TEST_TAG = "library_section_row"

@Composable
fun LibrarySection.visualName(): String = when (id) {
    LibrarySection.ALL -> stringResource(R.string.sub_categories_all)
    LibrarySection.OTHER -> stringResource(R.string.sub_categories_other)
    else -> name.orEmpty()
}

/** The name of a main category, and of what is showing under it while the row is folded away. */
@Composable
internal fun sectionTitle(mainName: String, folded: LibrarySection?): String =
    if (folded == null || folded.id == LibrarySection.ALL) {
        mainName
    } else {
        stringResource(R.string.sub_categories_path, mainName, folded.visualName())
    }

/** Sits next to the name that folds the row away or brings it back. */
@Composable
internal fun LibrarySectionArrow(open: Boolean) {
    Icon(
        imageVector = if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
        contentDescription = stringResource(if (open) R.string.sub_categories_hide_row else R.string.sub_categories_show_row),
        modifier = Modifier.size(20.dp),
    )
}

/** All stays in place; the others scroll beside it. */
@Composable
internal fun LibrarySectionRow(
    sections: List<LibrarySection>,
    shown: LibrarySection?,
    showCounts: Boolean,
    onPick: (LibrarySection) -> Unit,
) {
    val all = sections.firstOrNull() ?: return
    val others = sections.drop(1)
    val listState = rememberLazyListState()
    val shownIndex = others.indexOfFirst { it.id == shown?.id }
    LaunchedEffect(shownIndex, others.size) {
        if (shownIndex < 0) return@LaunchedEffect
        val layout = listState.layoutInfo
        val item = layout.visibleItemsInfo.find { it.index == shownIndex }
        val fullyVisible = item != null && item.offset >= layout.viewportStartOffset &&
            item.offset + item.size <= layout.viewportEndOffset
        if (!fullyVisible) listState.animateScrollToItem(shownIndex)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(LIBRARY_SECTION_ROW_TEST_TAG)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionChip(all, all.id == shown?.id, showCounts, onPick, Modifier.padding(start = MaterialTheme.padding.small))
        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            contentPadding = PaddingValues(end = MaterialTheme.padding.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(others, key = { _, section -> section.id }) { _, section ->
                SectionChip(section, section.id == shown?.id, showCounts, onPick)
            }
        }
    }
}

@Composable
private fun SectionChip(
    section: LibrarySection,
    selected: Boolean,
    showCount: Boolean,
    onPick: (LibrarySection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val name = section.visualName()
    val countStyle = MaterialTheme.typography.labelMedium.toSpanStyle().copy(fontWeight = FontWeight.Normal)
    FilterChip(
        modifier = modifier,
        selected = selected,
        onClick = { onPick(section) },
        label = {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = if (selected) FontWeight.Bold else null)) { append(name) }
                    if (showCount) {
                        append(' ')
                        withStyle(countStyle) { append(section.mangaIds.size.toString()) }
                    }
                },
                maxLines = 1,
            )
        },
    )
}

/** A search that finds nothing in one sub-category, while the rest of its main category does have a match. */
@Composable
internal fun LibrarySectionNoMatch(
    sectionName: String,
    mainName: String,
    searchQuery: String,
    contentPadding: PaddingValues,
    onSearchAll: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(horizontal = MaterialTheme.padding.large, vertical = 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
    ) {
        Text(
            text = stringResource(R.string.sub_categories_no_match, sectionName, searchQuery),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onSearchAll) {
            Text(stringResource(R.string.sub_categories_search_all, mainName), textAlign = TextAlign.Center)
        }
    }
}
