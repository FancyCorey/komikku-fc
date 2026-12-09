package exh.recs.settings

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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.ClearDataConfirmationDialog
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.util.Screen
import exh.recs.RecommendationExposurePolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.ClearRecommendationExposure
import tachiyomi.domain.taste.interactor.GetRecommendationExposure
import tachiyomi.domain.taste.model.RecommendationExposure
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK v0.9.0 -->
/**
 * Repeat history: every manga For You has shown, most repeated first, so readers see what clearing removes. Each manga can be
 * cleared on its own, or all at once; both offer Undo instead of asking first. Only the ordering record changes.
 */
class RepeatHistoryScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val model = rememberScreenModel { RepeatHistoryScreenModel() }
        val state by model.state.collectAsState()
        RepeatHistoryContent(
            state = state,
            onBack = navigator::pop,
            onClear = model::clear,
            onClearAll = model::clearAll,
            onUndo = model::undo,
            onCleared = model::clearedShown,
        )
    }
}

class RepeatHistoryScreenModel(
    private val getExposure: GetRecommendationExposure = Injekt.get(),
    private val clearExposure: ClearRecommendationExposure = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val now: () -> Long = System::currentTimeMillis,
    private val io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) : StateScreenModel<RepeatHistoryScreenModel.State>(State()) {

    @Immutable
    data class Row(
        val exposure: RecommendationExposure,
        val title: String?,
        val sourceName: String,
        val manga: Manga?,
        /** Shown more than once inside the wait time, so For You may place it lower until you open, save or rate it. */
        val mayAppearLower: Boolean,
    ) {
        val key: Pair<Long, String> get() = exposure.sourceId to exposure.url
    }

    /** What the last clear removed, for its Undo. [title] is set when one manga was cleared. */
    @Immutable
    data class Cleared(val rows: List<RecommendationExposure>, val title: String?, val id: Long)

    @Immutable
    data class State(
        val loading: Boolean = true,
        val rows: List<Row> = emptyList(),
        val cleared: Cleared? = null,
        val failed: Boolean = false,
    ) {
        val lower: List<Row> get() = rows.filter { it.mayAppearLower }
        val others: List<Row> get() = rows.filterNot { it.mayAppearLower }
    }

    private var clearCount = 0L

    init {
        screenModelScope.launch { load() }
    }

    private suspend fun load() {
        val rows = try {
            withContext(io) {
                val enabled = sourcePreferences.recommendationExposureWindowEnabled().get()
                val windowDays = RecommendationExposurePolicy.validateWindowDays(
                    sourcePreferences.recommendationExposureWindowDays().get(),
                )
                val at = now()
                getExposure.awaitAll().map { exposure ->
                    val manga = exposure.mangaId?.let { getManga.await(it) }
                        ?: getManga.await(exposure.url, exposure.sourceId)
                    Row(
                        exposure = exposure,
                        title = manga?.title?.takeIf { it.isNotBlank() },
                        sourceName = sourceManager.getOrStub(exposure.sourceId).name,
                        manga = manga,
                        mayAppearLower = enabled && exposure.exposureCount > 1 &&
                            RecommendationExposurePolicy.isWithinWindow(at, exposure.lastExposedAt, windowDays),
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "KMK repeat history: could not load" }
            mutableState.update { it.copy(loading = false, failed = true) }
            return
        }
        mutableState.update { it.copy(loading = false, rows = rows, failed = false) }
    }

    fun clear(row: Row) = remove(listOf(row), row.title ?: row.sourceName) {
        clearExposure.awaitOne(row.exposure.sourceId, row.exposure.url)
    }

    fun clearAll() = remove(state.value.rows, null) { clearExposure.await() }

    private fun remove(rows: List<Row>, title: String?, write: suspend () -> Unit) {
        if (rows.isEmpty()) return
        val keys = rows.mapTo(mutableSetOf()) { it.key }
        val removed = Cleared(rows.map { it.exposure }, title, ++clearCount)
        mutableState.update { state -> state.copy(rows = state.rows.filterNot { it.key in keys }, cleared = removed) }
        screenModelScope.launch {
            try {
                withContext(io) { write() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "KMK repeat history: could not clear" }
                mutableState.update { it.copy(cleared = null, failed = true) }
                load()
            }
        }
    }

    fun undo(cleared: Cleared) {
        mutableState.update { it.copy(cleared = null) }
        screenModelScope.launch {
            try {
                withContext(io) { clearExposure.restore(cleared.rows) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "KMK repeat history: could not undo" }
                mutableState.update { it.copy(failed = true) }
            }
            load()
        }
    }

    fun clearedShown(cleared: Cleared) {
        mutableState.update { state -> state.copy(cleared = state.cleared?.takeUnless { it.id == cleared.id }) }
    }
}

@Composable
internal fun RepeatHistoryContent(
    state: RepeatHistoryScreenModel.State,
    onBack: () -> Unit,
    onClear: (RepeatHistoryScreenModel.Row) -> Unit,
    onClearAll: () -> Unit,
    onUndo: (RepeatHistoryScreenModel.Cleared) -> Unit,
    onCleared: (RepeatHistoryScreenModel.Cleared) -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    var clearTarget by remember { mutableStateOf<RepeatHistoryScreenModel.Row?>(null) }
    var confirmClearAll by remember { mutableStateOf(false) }
    val clearedOne = state.cleared?.title?.let { stringResource(KMR.strings.rec_repeat_history_cleared_one, it) }
    val clearedAll = stringResource(KMR.strings.rec_repeat_history_cleared_all)
    val undoLabel = stringResource(tachiyomi.i18n.MR.strings.action_undo)
    val failedText = stringResource(KMR.strings.rec_repeat_history_failed)
    LaunchedEffect(state.cleared?.id) {
        val cleared = state.cleared ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(
            message = clearedOne ?: clearedAll,
            actionLabel = undoLabel,
            withDismissAction = true,
            duration = SnackbarDuration.Long,
        )
        if (result == SnackbarResult.ActionPerformed) onUndo(cleared) else onCleared(cleared)
    }
    LaunchedEffect(state.failed) {
        if (state.failed) snackbar.showSnackbar(failedText)
    }
    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = stringResource(KMR.strings.rec_exposure_clear),
                navigateUp = onBack,
                scrollBehavior = scrollBehavior,
                actions = {
                    if (state.rows.isNotEmpty()) {
                        TextButton(onClick = { confirmClearAll = true }) { Text(stringResource(KMR.strings.rec_repeat_history_clear_all)) }
                    }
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
                text = stringResource(KMR.strings.rec_repeat_history_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(padding).padding(16.dp),
            )
            else -> LazyColumn(contentPadding = padding) {
                item(key = "intro") {
                    Text(
                        text = stringResource(KMR.strings.rec_repeat_history_intro),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                section("lower", KMR.strings.rec_repeat_history_lower, state.lower) { clearTarget = it }
                section("others", KMR.strings.rec_repeat_history_others, state.others) { clearTarget = it }
            }
        }
    }

    if (confirmClearAll) {
        ClearDataConfirmationDialog(
            title = stringResource(KMR.strings.rec_repeat_history_clear_all_title),
            message = stringResource(KMR.strings.rec_repeat_history_clear_all_message),
            onDismissRequest = { confirmClearAll = false },
            onClear = onClearAll,
        )
    }
    clearTarget?.let { target ->
        ClearDataConfirmationDialog(
            title = stringResource(KMR.strings.rec_repeat_history_clear_one_title, target.title ?: target.sourceName),
            message = stringResource(KMR.strings.rec_repeat_history_clear_one_message),
            onDismissRequest = { clearTarget = null },
            onClear = { onClear(target) },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(
    key: String,
    title: dev.icerock.moko.resources.StringResource,
    rows: List<RepeatHistoryScreenModel.Row>,
    onClear: (RepeatHistoryScreenModel.Row) -> Unit,
) {
    if (rows.isEmpty()) return
    item(key = "header_$key") {
        Text(
            text = "${stringResource(title)} (${rows.size})",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
                .semantics { heading() },
        )
    }
    items(rows, key = { "${it.exposure.sourceId}|${it.exposure.url}" }) { row ->
        RepeatHistoryRow(row, onClear)
        HorizontalDivider()
    }
}

@Composable
private fun RepeatHistoryRow(row: RepeatHistoryScreenModel.Row, onClear: (RepeatHistoryScreenModel.Row) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        row.manga?.let { MangaCover.Book(data = it.asMangaCover(), modifier = Modifier.width(40.dp).height(56.dp)) }
        Column(Modifier.weight(1f)) {
            Text(
                text = row.title ?: stringResource(KMR.strings.rec_repeat_history_untitled),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            val lastShown = android.text.format.DateUtils.getRelativeTimeSpanString(
                row.exposure.lastExposedAt,
                System.currentTimeMillis(),
                android.text.format.DateUtils.MINUTE_IN_MILLIS,
            ).toString()
            Text(
                text = row.sourceName + " · " +
                    pluralStringResource(KMR.plurals.rec_repeat_history_shown, row.exposure.exposureCount, row.exposure.exposureCount, lastShown),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val clearLabel = stringResource(KMR.strings.rec_repeat_history_clear_named, row.title ?: row.sourceName)
        TextButton(
            onClick = { onClear(row) },
            modifier = Modifier.semantics { contentDescription = clearLabel },
        ) { Text(stringResource(KMR.strings.rec_repeat_history_clear)) }
    }
}
// KMK <--
