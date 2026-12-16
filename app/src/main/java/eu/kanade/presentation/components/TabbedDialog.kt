package eu.kanade.presentation.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Tab
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEachIndexed
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.TabText
import tachiyomi.presentation.core.i18n.stringResource

object TabbedDialogPaddings {
    val Horizontal = 24.dp
    val Vertical = 8.dp
}

@Composable
fun TabbedDialog(
    onDismissRequest: () -> Unit,
    tabTitles: ImmutableList<String>,
    modifier: Modifier = Modifier,
    tabOverflowMenuContent: (@Composable ColumnScope.(() -> Unit) -> Unit)? = null,
    pagerState: PagerState = rememberPagerState { tabTitles.size },
    content: @Composable (Int) -> Unit,
) {
    AdaptiveSheet(
        modifier = modifier,
        onDismissRequest = onDismissRequest,
    ) {
        val scope = rememberCoroutineScope()

        Column {
            Row {
                BoxWithConstraints(Modifier.weight(1f)) {
                    val scrollable = tabLabelsNeedScroll(maxWidth, tabTitles)
                    val tabs: @Composable () -> Unit = {
                        tabTitles.fastForEachIndexed { index, tab ->
                            Tab(
                                selected = pagerState.currentPage == index,
                                onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                                content = {
                                    AdaptiveTabLabel(tab, scrollable, this@BoxWithConstraints.maxWidth)
                                },
                                unselectedContentColor = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    if (scrollable) {
                        PrimaryScrollableTabRow(
                            selectedTabIndex = pagerState.currentPage,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            edgePadding = 0.dp,
                            divider = {},
                            tabs = tabs,
                        )
                    } else {
                        PrimaryTabRow(
                            selectedTabIndex = pagerState.currentPage,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            divider = {},
                            tabs = tabs,
                        )
                    }
                }

                tabOverflowMenuContent?.let { MoreMenu(it) }
            }
            HorizontalDivider()

            HorizontalPager(
                modifier = Modifier.animateContentSize(),
                state = pagerState,
                verticalAlignment = Alignment.Top,
                pageContent = { page -> content(page) },
            )
        }
    }
}

@Composable
private fun MoreMenu(
    content: @Composable ColumnScope.(() -> Unit) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.wrapContentSize(Alignment.TopStart)) {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = stringResource(MR.strings.label_more),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            content { expanded = false }
        }
    }
}

@Composable
internal fun tabLabelsNeedScroll(
    availableWidth: Dp,
    labels: List<String>,
    badges: List<Int?> = emptyList(),
): Boolean {
    if (labels.isEmpty()) return false
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.titleSmall
    val density = LocalDensity.current
    val availableLabelWidth = with(density) { (availableWidth / labels.size - 32.dp).toPx() }
    return labels.indices.any { index ->
        val badgeWidth = badges.getOrNull(index)?.let { badge ->
            measurer.measure(badge.toString(), style = labelStyle.copy(fontSize = 10.sp)).size.width +
                with(density) { 16.dp.toPx() }
        } ?: 0f
        measurer.measure(labels[index], style = labelStyle).size.width + badgeWidth > availableLabelWidth
    }
}

@Composable
internal fun AdaptiveTabLabel(text: String, scrollable: Boolean, availableWidth: Dp, badgeCount: Int? = null) {
    val style = MaterialTheme.typography.titleSmall
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    // The scrollable row measures intrinsic height before constraining the label width.
    val width = (availableWidth - 32.dp).coerceAtLeast(1.dp)
    val badgeWidth = badgeCount?.let {
        measurer.measure(it.toString(), style = style.copy(fontSize = 10.sp)).size.width + with(density) { 16.dp.roundToPx() }
    } ?: 0
    val labelHeight = if (scrollable) {
        val pixels = (with(density) { width.roundToPx() } - badgeWidth).coerceAtLeast(1)
        val layout = measurer.measure(text, style = style, constraints = androidx.compose.ui.unit.Constraints(maxWidth = pixels), maxLines = 3)
        with(density) { layout.size.height.toDp() }
    } else {
        0.dp
    }
    ProvideTextStyle(style) {
        TabText(
            text = text,
            badgeCount = badgeCount,
            modifier = Modifier
                .heightIn(min = maxOf(48.dp, labelHeight + 12.dp))
                .padding(horizontal = 16.dp)
                .then(if (scrollable) Modifier.widthIn(max = width) else Modifier),
            maxLines = if (scrollable) 3 else 1,
        )
    }
}
