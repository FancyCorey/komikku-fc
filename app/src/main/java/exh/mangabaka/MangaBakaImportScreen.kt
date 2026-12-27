package exh.mangabaka

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.formatChapterNumber
import eu.kanade.tachiyomi.data.track.mangabaka.MangaBaka
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import exh.mangabaka.MangaBakaImportScreenModel.Match
import exh.util.EvaluationModeFormatter
import exh.util.rememberEvaluationModeEnabled
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen

class MangaBakaImportScreen(private val uri: String) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val screenModel = rememberScreenModel { MangaBakaImportScreenModel(context, uri) }
        val state by screenModel.state.collectAsState()
        LaunchedEffect(Unit) { screenModel.checkLibrary() }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(KMR.strings.mangabaka_import_title),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            val rows = state.rows
            when {
                state.unreadable -> EmptyScreen(KMR.strings.mangabaka_import_unreadable, Modifier.padding(contentPadding))
                rows == null -> LoadingScreen(Modifier.padding(contentPadding))
                rows.isEmpty() -> EmptyScreen(KMR.strings.mangabaka_import_empty, Modifier.padding(contentPadding))
                else -> MangaBakaImportContent(
                    state = state,
                    rows = rows,
                    contentPadding = contentPadding,
                    onToggle = screenModel::toggle,
                    onOpen = { navigator.push(MangaScreen(it)) },
                    onSearch = { navigator.push(GlobalSearchScreen(it)) },
                    onRetry = screenModel::retry,
                    onAdd = screenModel::addSelected,
                )
            }
        }
    }
}

@Composable
internal fun MangaBakaImportContent(
    state: MangaBakaImportScreenModel.State,
    rows: List<MangaBakaImportScreenModel.Row>,
    contentPadding: PaddingValues,
    onToggle: (Int) -> Unit,
    onOpen: (Long) -> Unit,
    onSearch: (String) -> Unit,
    onRetry: () -> Unit,
    onAdd: () -> Unit,
) {
    val hideSourceNames = rememberEvaluationModeEnabled()
    val statuses = remember { MangaBaka.statusNames }
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        when {
            state.adding -> LinearProgressIndicator(Modifier.fillMaxWidth())
            state.searching -> LinearProgressIndicator({ state.done / rows.size.toFloat() }, Modifier.fillMaxWidth())
        }
        LazyColumn(Modifier.weight(1f)) {
            item(key = "where") {
                Text(
                    text = stringResource(
                        if (state.onlyPinned) KMR.strings.mangabaka_import_pinned else KMR.strings.mangabaka_import_all_sources,
                    ),
                    modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            itemsIndexed(rows, key = { index, _ -> index }) { index, row ->
                val match = row.match
                val name = row.title.names.first()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = match != Match.Waiting) {
                            when (match) {
                                is Match.Found -> onToggle(index)
                                is Match.InLibrary -> onOpen(match.mangaId)
                                is Match.Added -> onOpen(match.mangaId)
                                Match.Nowhere, Match.NoAnswer -> onSearch(name)
                                Match.Waiting -> Unit
                            }
                        }
                        .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MangaCover.Book(data = row.title.coverUrl, modifier = Modifier.width(40.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = listOfNotNull(
                                statuses[row.title.status]?.let { stringResource(it) },
                                row.title.chapter.takeIf { it > 0 }?.let {
                                    stringResource(MR.strings.display_mode_chapter, formatChapterNumber(it))
                                },
                            ).joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = when (match) {
                                Match.Waiting -> stringResource(KMR.strings.mangabaka_import_waiting)
                                is Match.Found -> when {
                                    match.failed -> stringResource(KMR.strings.mangabaka_import_failed)
                                    hideSourceNames -> EvaluationModeFormatter.sourceLabel(match.sourceId)
                                    else -> match.sourceName
                                }
                                Match.Nowhere -> stringResource(KMR.strings.mangabaka_import_nowhere)
                                Match.NoAnswer -> stringResource(KMR.strings.mangabaka_import_no_answer)
                                is Match.InLibrary -> stringResource(MR.strings.in_library)
                                is Match.Added -> stringResource(
                                    if (match.chaptersMissing) {
                                        KMR.strings.mangabaka_import_added_without_chapters
                                    } else {
                                        KMR.strings.track_locally_state_added
                                    },
                                )
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (match is Match.Found && !match.failed) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    when (match) {
                        is Match.Found -> {
                            // The found one may not be the one the user wants
                            IconButton(onClick = { onSearch(name) }) {
                                Icon(Icons.Outlined.Search, stringResource(MR.strings.action_global_search))
                            }
                            Checkbox(checked = index in state.selected, onCheckedChange = { onToggle(index) }, enabled = !state.adding)
                        }
                        Match.Nowhere, Match.NoAnswer -> Icon(
                            Icons.Outlined.Search,
                            contentDescription = stringResource(MR.strings.action_global_search),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        else -> Unit
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(MaterialTheme.padding.medium),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            if (state.canRetry) {
                OutlinedButton(onClick = onRetry, modifier = Modifier.weight(1f)) { Text(stringResource(MR.strings.action_retry)) }
            }
            Button(onClick = onAdd, enabled = state.selected.isNotEmpty() && !state.adding, modifier = Modifier.weight(2f)) {
                Text(stringResource(KMR.strings.rec_bundle_import_add_selected, state.selected.size))
            }
        }
    }
}
