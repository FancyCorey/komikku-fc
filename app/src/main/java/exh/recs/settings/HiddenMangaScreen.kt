package exh.recs.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.util.Screen
import exh.recs.ForYouHiddenManga
import exh.recs.MangaTasteKey
import exh.util.rememberEvaluationModeEnabled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Manga hidden from For You with Hide, newest first. Unhiding never touches a rating, library entry or tracking. */
class HiddenMangaScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val model = rememberScreenModel { HiddenMangaScreenModel() }
        val state by model.state.collectAsState()
        BackHandler(enabled = state.selected.isNotEmpty(), onBack = model::clearSelection)
        HiddenMangaContent(
            state = state,
            onBack = navigator::pop,
            onToggle = model::toggle,
            onSelectAll = model::selectAll,
            onClearSelection = model::clearSelection,
            onUnhideSelected = model::unhideSelected,
            onUnhideAll = model::unhideAll,
            onUndo = model::undo,
            onMessageShown = model::messageShown,
        )
    }
}

internal class HiddenMangaScreenModel(
    private val getManga: GetManga = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    sourcePreferences: SourcePreferences = Injekt.get(),
    private val io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) : StateScreenModel<HiddenMangaScreenModel.State>(State()) {

    @Immutable
    data class Row(val entry: ForYouHiddenManga.Entry, val title: String?, val sourceName: String, val manga: Manga?)

    /** What was just unhidden, for Undo. */
    @Immutable
    data class Unhidden(val rows: List<Row>, val id: Long)

    @Immutable
    data class State(
        val loading: Boolean = true,
        val rows: List<Row> = emptyList(),
        val selected: Set<MangaTasteKey> = emptySet(),
        val unhidden: Unhidden? = null,
    )

    private val hidden = ForYouHiddenManga(sourcePreferences.forYouHiddenManga())
    private var unhiddenCount = 0L

    init {
        screenModelScope.launch {
            val rows = withContext(io) { hidden.entries().sortedByDescending { it.hiddenAt }.map { row(it) } }
            mutableState.update { it.copy(loading = false, rows = rows) }
        }
    }

    private suspend fun row(entry: ForYouHiddenManga.Entry): Row {
        // A manga cleared from the database keeps its row, so it can still be shown again.
        val manga = try {
            getManga.await(entry.url, entry.source)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return Row(entry, manga?.title?.takeIf { it.isNotBlank() }, sourceManager.getOrStub(entry.source).name, manga)
    }

    fun toggle(row: Row) = mutableState.update { state ->
        val key = row.entry.key
        state.copy(selected = if (key in state.selected) state.selected - key else state.selected + key)
    }

    fun selectAll() = mutableState.update { state -> state.copy(selected = state.rows.mapTo(mutableSetOf()) { it.entry.key }) }

    fun clearSelection() = mutableState.update { it.copy(selected = emptySet()) }

    fun unhideSelected() = unhide(state.value.rows.filter { it.entry.key in state.value.selected })

    fun unhideAll() = unhide(state.value.rows)

    private fun unhide(rows: List<Row>) {
        if (rows.isEmpty()) return
        val keys = rows.mapTo(mutableSetOf()) { it.entry.key }
        hidden.show(keys)
        mutableState.update { state ->
            state.copy(
                rows = state.rows.filterNot { it.entry.key in keys },
                selected = emptySet(),
                unhidden = Unhidden(rows, ++unhiddenCount),
            )
        }
    }

    fun undo(unhidden: Unhidden) {
        hidden.restore(unhidden.rows.map { it.entry })
        mutableState.update { state ->
            state.copy(
                rows = (state.rows + unhidden.rows).distinctBy { it.entry.key }.sortedByDescending { it.entry.hiddenAt },
                unhidden = null,
            )
        }
    }

    fun messageShown(unhidden: Unhidden) {
        mutableState.update { state -> state.copy(unhidden = state.unhidden?.takeUnless { it.id == unhidden.id }) }
    }
}

@Composable
internal fun HiddenMangaContent(
    state: HiddenMangaScreenModel.State,
    onBack: () -> Unit,
    onToggle: (HiddenMangaScreenModel.Row) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onUnhideSelected: () -> Unit,
    onUnhideAll: () -> Unit,
    onUndo: (HiddenMangaScreenModel.Unhidden) -> Unit,
    onMessageShown: (HiddenMangaScreenModel.Unhidden) -> Unit,
) {
    val evaluationModeEnabled = rememberEvaluationModeEnabled()
    val snackbar = remember { SnackbarHostState() }
    val undoLabel = stringResource(MR.strings.action_undo)
    val count = state.unhidden?.rows?.size ?: 0
    val message = pluralStringResource(KMR.plurals.rec_hidden_manga_unhidden, count, count)
    LaunchedEffect(state.unhidden?.id) {
        val unhidden = state.unhidden ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(message, undoLabel, withDismissAction = true, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) onUndo(unhidden) else onMessageShown(unhidden)
    }
    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = stringResource(KMR.strings.rec_hidden_manga),
                navigateUp = onBack,
                scrollBehavior = scrollBehavior,
                actions = {
                    if (state.rows.isNotEmpty()) {
                        TextButton(onClick = onUnhideAll) { Text(stringResource(KMR.strings.rec_hidden_manga_unhide_all)) }
                    }
                },
                actionModeCounter = state.selected.size,
                onCancelActionMode = onClearSelection,
                actionModeActions = {
                    IconButton(onClick = onSelectAll) {
                        Icon(Icons.Outlined.SelectAll, contentDescription = stringResource(MR.strings.action_select_all))
                    }
                    TextButton(onClick = onUnhideSelected) { Text(stringResource(KMR.strings.rec_hidden_manga_unhide)) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when {
            state.loading -> Column(
                Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { CircularProgressIndicator() }
            state.rows.isEmpty() -> Text(
                text = stringResource(KMR.strings.rec_hidden_manga_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(padding).padding(16.dp),
            )
            else -> LazyColumn(contentPadding = padding) {
                item(key = "intro") {
                    Text(
                        text = stringResource(KMR.strings.rec_hidden_manga_intro),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                items(state.rows, key = { "${it.entry.source}|${it.entry.url}" }, contentType = { "manga" }) { row ->
                    HiddenMangaRow(
                        row = row,
                        evaluationModeEnabled = evaluationModeEnabled,
                        selected = row.entry.key in state.selected,
                        onToggle = { onToggle(row) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun HiddenMangaRow(
    row: HiddenMangaScreenModel.Row,
    evaluationModeEnabled: Boolean,
    selected: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .heightIn(min = 72.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(checked = selected, onCheckedChange = null)
        row.manga?.let { MangaCover.Book(data = it.asMangaCover(), modifier = Modifier.width(40.dp).height(56.dp)) }
        val title = row.title ?: stringResource(KMR.strings.rec_repeat_history_untitled)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sourceLabel = QualitySignalSourceLabelPolicy.resolve(evaluationModeEnabled, row.entry.source) {
                row.sourceName
            }
            Text(sourceLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
