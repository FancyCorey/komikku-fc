package exh.recs.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.browse.components.GlobalSearchCardRow
import eu.kanade.presentation.browse.components.GlobalSearchErrorResultItem
import eu.kanade.presentation.browse.components.GlobalSearchLoadingResultItem
import eu.kanade.presentation.browse.components.GlobalSearchResultItem
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.formattedMessage
import eu.kanade.tachiyomi.R
import exh.recs.RecommendationItemResult
import exh.recs.RecommendsScreenModel
import exh.recs.sources.RecommendationPagingSource
import exh.recs.sources.StaticResultPagingSource
import exh.recs.sources.providerKey
import exh.util.EvaluationModeFormatter
import exh.util.rememberEvaluationModeEnabled
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.domain.manga.model.Manga
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.screens.LoadingScreen
import androidx.compose.ui.res.stringResource as androidStringResource

@Composable
fun RecommendsScreen(
    title: String,
    state: RecommendsScreenModel.State,
    navigateUp: () -> Unit,
    onRetry: () -> Unit,
    broaderBrowse: Boolean,
    getManga: @Composable (Manga) -> State<Manga>,
    onClickSource: (RecommendationPagingSource) -> Unit,
    onClickItem: (Manga) -> Unit,
    onLongClickItem: (Manga) -> Unit,
    // KMK -->
    extensionSearchEnabled: Boolean = false,
    onExtensionSearchChange: ((Boolean) -> Unit)? = null,
    onAspectChange: (String?) -> Unit = {},
    // KMK <--
) {
    Scaffold(
        topBar = { scrollBehavior ->
            Column {
                AppBar(title = title, scrollBehavior = scrollBehavior, navigateUp = navigateUp)
                if (onExtensionSearchChange != null) {
                    ListItem(
                        headlineContent = { Text(stringResource(KMR.strings.rec_match_search_action)) },
                        trailingContent = { Switch(checked = extensionSearchEnabled, onCheckedChange = null) },
                        modifier = Modifier
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .toggleable(
                                value = extensionSearchEnabled,
                                role = Role.Switch,
                                onValueChange = onExtensionSearchChange,
                            ),
                    )
                }
                if (state.availableAspects.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) {
                        item {
                            FilterChip(
                                selected = state.selectedAspect == null,
                                onClick = { onAspectChange(null) },
                                label = { Text(androidStringResource(R.string.kmk_similar_all_results)) },
                            )
                        }
                        state.availableAspects.forEach { (aspect, label) ->
                            item(key = aspect) {
                                val selected = state.selectedAspect == aspect
                                FilterChip(
                                    selected = selected,
                                    onClick = { onAspectChange(if (selected) null else aspect) },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { paddingValues ->
        val seedProblem = state.seedProblem
        if (seedProblem != null) {
            EmptyScreen(
                stringRes = when (seedProblem) {
                    RecommendsScreenModel.SeedProblem.Missing -> KMR.strings.seeded_recommendations_missing_manga
                    RecommendsScreenModel.SeedProblem.ReadFailed -> KMR.strings.seeded_recommendations_seed_read_failed
                },
                modifier = Modifier.padding(paddingValues),
                actions = persistentListOf(EmptyScreenAction(MR.strings.action_retry, Icons.Outlined.Refresh, onRetry)),
            )
        } else if (state.hasNoResults) {
            EmptyScreen(
                stringRes = SYMR.strings.rec_no_results,
                modifier = Modifier.padding(paddingValues),
                actions = persistentListOf(EmptyScreenAction(MR.strings.action_retry, Icons.Outlined.Refresh, onRetry)),
            )
        } else if (state.filteredItems.isEmpty()) {
            LoadingScreen(modifier = Modifier.padding(paddingValues))
        } else {
            RecommendsContent(
                items = state.filteredItems,
                contentPadding = paddingValues,
                getManga = getManga,
                onClickSource = onClickSource,
                onClickItem = onClickItem,
                onLongClickItem = onLongClickItem,
                broaderBrowse = broaderBrowse,
            )
        }
    }
}

@Composable
internal fun RecommendsContent(
    items: ImmutableMap<RecommendationPagingSource, RecommendationItemResult>,
    contentPadding: PaddingValues,
    getManga: @Composable (Manga) -> State<Manga>,
    onClickSource: (RecommendationPagingSource) -> Unit,
    onClickItem: (Manga) -> Unit,
    onLongClickItem: (Manga) -> Unit,
    broaderBrowse: Boolean,
) {
    // KMK --> v0.8.19: evaluation mode source-name obfuscation
    val evaluationModeEnabled = rememberEvaluationModeEnabled()
    // KMK <--
    LazyColumn(
        contentPadding = contentPadding,
    ) {
        items.forEach { (source, recResult) ->
            val key = if (source is StaticResultPagingSource) {
                "${source.providerKey.itemKey}:${source.name}:${source.category.resourceId}"
            } else {
                source.providerKey.itemKey
            }
            item(key = key) {
                val category = stringResource(source.category)
                GlobalSearchResultItem(
                    // KMK -->
                    title = if (evaluationModeEnabled) {
                        EvaluationModeFormatter.sourceLabel(source.name)
                    } else {
                        source.name
                    },
                    // KMK <--
                    subtitle = if (broaderBrowse) {
                        stringResource(KMR.strings.seeded_recommendations_browse_broader, category)
                    } else {
                        category
                    },
                    onClick = { onClickSource(source) },
                ) {
                    when (recResult) {
                        RecommendationItemResult.Loading -> {
                            GlobalSearchLoadingResultItem()
                        }
                        is RecommendationItemResult.Success -> {
                            GlobalSearchCardRow(
                                titles = recResult.result,
                                getManga = getManga,
                                onClick = onClickItem,
                                onLongClick = onLongClickItem,
                                // KMK -->
                                selection = emptyList(),
                                // KMK <--
                            )
                        }
                        is RecommendationItemResult.Error -> {
                            GlobalSearchErrorResultItem(
                                message = with(LocalContext.current) {
                                    recResult.throwable.formattedMessage
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
