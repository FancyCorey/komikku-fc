package exh.recs.matching

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.LastPage
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import exh.recs.links.LinkGroupManagementScreen
import exh.util.rememberEvaluationModeEnabled
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import androidx.compose.ui.res.stringResource as androidStringResource

class CrossSourceIdentityReviewScreen : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { CrossSourceIdentityReviewScreenModel() }
        val state by screenModel.state.collectAsState()
        val evaluationMode = rememberEvaluationModeEnabled()
        val listState = rememberLazyListState()
        val isCurrentScreen = navigator.lastItem == this
        LaunchedEffect(screenModel, isCurrentScreen) {
            if (isCurrentScreen) screenModel.reload()
        }
        LaunchedEffect(state.selectedFilter, state.pageIndex) {
            listState.scrollToItem(0)
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(KMR.strings.identity_review_title),
                    navigateUp = navigator::pop,
                    actions = {
                        AppBarActions(
                            persistentListOf(
                                AppBar.Action(
                                    title = stringResource(MR.strings.action_webview_refresh),
                                    icon = Icons.Outlined.Refresh,
                                    enabled = !state.isLoading && !state.isMutating,
                                    onClick = screenModel::reload,
                                ),
                            ),
                        )
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            Column(modifier = Modifier.fillMaxSize().padding(contentPadding)) {
                TextButton(
                    onClick = { navigator.push(LinkGroupManagementScreen()) },
                    modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                ) {
                    Text(stringResource(KMR.strings.link_group_management_title))
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = MaterialTheme.padding.medium),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    items(CrossSourceIdentityReviewFilter.entries) { filter ->
                        FilterChip(
                            selected = state.selectedFilter == filter,
                            enabled = !state.isMutating,
                            onClick = { screenModel.selectFilter(filter) },
                            label = { Text(filterLabel(filter)) },
                        )
                    }
                }
                state.feedback?.let { feedback ->
                    Text(
                        text = feedbackLabel(feedback),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (feedback in setOf(CrossSourceIdentityMutationResult.CONFLICT, CrossSourceIdentityMutationResult.FAILED)) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                    )
                }
                if (state.failed) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(androidStringResource(R.string.kmk_pair_review_load_failed), Modifier.weight(1f))
                        TextButton(onClick = screenModel::reload) {
                            Text(stringResource(MR.strings.action_retry))
                        }
                    }
                }
                when {
                    state.rows.isNotEmpty() -> {
                        Box(Modifier.fillMaxWidth().height(4.dp)) {
                            if (state.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f), state = listState) {
                            itemsIndexed(state.rows, key = { _, row -> row.token }) { index, row ->
                                IdentityReviewRow(
                                    row = row,
                                    position = state.pageIndex * CrossSourceIdentityReviewScreenModel.MAX_REVIEW_ROWS + index + 1,
                                    evaluationMode = evaluationMode,
                                    enabled = !state.isLoading && !state.isMutating && !state.failed,
                                    onInspect = { screenModel.inspect(row.token) },
                                    onMutate = { screenModel.mutate(row.token, it) },
                                )
                            }
                        }
                    }
                    state.isLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                    !state.failed -> Text(
                        text = if (state.selectedFilter == CrossSourceIdentityReviewFilter.CONFIRMED) {
                            androidStringResource(R.string.kmk_pair_review_confirmed_empty)
                        } else {
                            stringResource(KMR.strings.identity_review_empty)
                        },
                        modifier = Modifier.padding(MaterialTheme.padding.medium),
                    )
                }
                IdentityReviewPagination(
                    pageIndex = state.pageIndex,
                    pageCount = state.pageCount,
                    enabled = !state.isLoading && !state.isMutating,
                    onPage = screenModel::selectPage,
                )
            }
        }

        state.inspectedRow?.let { row ->
            AlertDialog(
                onDismissRequest = screenModel::dismissInspection,
                title = { Text(stringResource(KMR.strings.identity_review_inspect)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                        IdentityReviewEdition(row, first = true, evaluationMode = evaluationMode)
                        IdentityReviewEdition(row, first = false, evaluationMode = evaluationMode)
                        Text(
                            when (row.filter) {
                                CrossSourceIdentityReviewFilter.LEGACY -> stringResource(KMR.strings.identity_review_legacy_notice)
                                CrossSourceIdentityReviewFilter.NEEDS_REVIEW -> stringResource(KMR.strings.identity_review_conflict_notice)
                                else -> stringResource(KMR.strings.identity_review_current_notice)
                            },
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = screenModel::dismissInspection) {
                        Text(stringResource(tachiyomi.i18n.MR.strings.action_ok))
                    }
                },
            )
        }
    }
}

@Composable
private fun IdentityReviewRow(
    row: CrossSourceIdentityReviewRow,
    position: Int,
    evaluationMode: Boolean,
    enabled: Boolean,
    onInspect: () -> Unit,
    onMutate: (CrossSourceIdentityMutation) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) { if (!enabled) menuExpanded = false }
    ListItem(
        overlineContent = if (evaluationMode) {
            { Text(androidStringResource(R.string.kmk_pair_review_number, position)) }
        } else {
            null
        },
        headlineContent = { IdentityReviewEdition(row, first = true, evaluationMode = evaluationMode) },
        supportingContent = { IdentityReviewEdition(row, first = false, evaluationMode = evaluationMode) },
        modifier = Modifier.fillMaxWidth(),
        trailingContent = {
            androidx.compose.foundation.layout.Box {
                IconButton(onClick = { menuExpanded = true }, enabled = enabled) {
                    Icon(
                        Icons.Outlined.MoreVert,
                        contentDescription = androidStringResource(R.string.kmk_pair_review_number_actions, position),
                    )
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(KMR.strings.identity_review_inspect)) },
                        onClick = {
                            menuExpanded = false
                            onInspect()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(KMR.strings.identity_review_confirm)) },
                        onClick = {
                            menuExpanded = false
                            onMutate(CrossSourceIdentityMutation.CONFIRM)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(KMR.strings.identity_review_reject)) },
                        onClick = {
                            menuExpanded = false
                            onMutate(CrossSourceIdentityMutation.REJECT)
                        },
                    )
                    if (row.filter != CrossSourceIdentityReviewFilter.LEGACY) {
                        DropdownMenuItem(
                            text = { Text(stringResource(KMR.strings.identity_review_clear)) },
                            onClick = {
                                menuExpanded = false
                                onMutate(CrossSourceIdentityMutation.CLEAR)
                            },
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun IdentityReviewEdition(row: CrossSourceIdentityReviewRow, first: Boolean, evaluationMode: Boolean) {
    if (evaluationMode) {
        Text(stringResource(if (first) KMR.strings.identity_review_version_one else KMR.strings.identity_review_version_two))
        return
    }
    val title = if (first) row.firstTitle else row.secondTitle
    val source = if (first) row.firstSource else row.secondSource
    val cover = if (first) row.firstCover else row.secondCover
    val sourceLabel = source ?: stringResource(KMR.strings.identity_review_source_unavailable)
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = MaterialTheme.padding.extraSmall),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MangaCover.Book(data = cover, modifier = Modifier.width(32.dp).height(46.dp))
        Column(Modifier.weight(1f)) {
            if (title.isNotBlank()) {
                Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            }
            Text(sourceLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun IdentityReviewPagination(pageIndex: Int, pageCount: Int, enabled: Boolean, onPage: (Int) -> Unit) {
    if (pageCount <= 1) return
    val canGoBack = enabled && pageIndex > 0
    val canGoForward = enabled && pageIndex < pageCount - 1
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.extraSmall),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { onPage(0) }, enabled = canGoBack, modifier = Modifier.size(48.dp)) {
            Icon(
                Icons.AutoMirrored.Outlined.LastPage,
                androidStringResource(R.string.kmk_pair_review_first),
                modifier = Modifier.scale(scaleX = -1f, scaleY = 1f),
            )
        }
        IconButton(onClick = { onPage(pageIndex - 1) }, enabled = canGoBack, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, androidStringResource(R.string.kmk_pair_review_previous))
        }
        Text(
            text = stringResource(KMR.strings.best_version_preview_page_indicator, pageIndex + 1, pageCount),
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall,
        )
        IconButton(onClick = { onPage(pageIndex + 1) }, enabled = canGoForward, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, androidStringResource(R.string.kmk_pair_review_next))
        }
        IconButton(onClick = { onPage(pageCount - 1) }, enabled = canGoForward, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Outlined.LastPage, androidStringResource(R.string.kmk_pair_review_last))
        }
    }
}

@Composable
private fun filterLabel(filter: CrossSourceIdentityReviewFilter): String = stringResource(
    when (filter) {
        CrossSourceIdentityReviewFilter.CONFIRMED -> KMR.strings.identity_review_confirmed
        CrossSourceIdentityReviewFilter.REJECTED -> KMR.strings.identity_review_rejected
        CrossSourceIdentityReviewFilter.LEGACY -> KMR.strings.identity_review_legacy
        CrossSourceIdentityReviewFilter.NEEDS_REVIEW -> KMR.strings.identity_review_needs_review
    },
)

@Composable
private fun feedbackLabel(result: CrossSourceIdentityMutationResult): String = stringResource(
    when (result) {
        CrossSourceIdentityMutationResult.APPLIED -> KMR.strings.identity_review_applied
        CrossSourceIdentityMutationResult.UNCHANGED -> KMR.strings.identity_review_unchanged
        CrossSourceIdentityMutationResult.CONFLICT -> KMR.strings.identity_review_conflict
        CrossSourceIdentityMutationResult.FAILED -> KMR.strings.identity_review_failed
    },
)
