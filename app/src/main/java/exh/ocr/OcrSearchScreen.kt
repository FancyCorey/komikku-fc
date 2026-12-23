package exh.ocr

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import exh.util.EvaluationModeFormatter
import exh.util.rememberEvaluationModeEnabled
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import java.text.DecimalFormat

// KMK --> OCR v0.1.1 (updated from v0.1.0)

class OcrSearchScreen : Screen() {

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val focusManager = LocalFocusManager.current
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { OcrSearchScreenModel(context) }
        val resultScope = rememberCoroutineScope()
        var checkingResult by remember { mutableStateOf(false) }
        var showIndexMaintenance by rememberSaveable { mutableStateOf(false) }
        var pendingClearChapterId by remember { mutableStateOf<Long?>(null) }
        var pendingClearMangaId by remember { mutableStateOf<Long?>(null) }
        val state by screenModel.state.collectAsState()

        Scaffold(
            topBar = {
                AppBar(
                    title = stringResource(KMR.strings.ocr_search_downloads_title),
                    navigateUp = navigator::pop,
                    actions = {
                        AppBarActions(
                            persistentListOf(
                                AppBar.OverflowAction(
                                    title = stringResource(KMR.strings.ocr_manage_index),
                                    onClick = {
                                        focusManager.clearFocus()
                                        showIndexMaintenance = true
                                    },
                                ),
                            ),
                        )
                    },
                )
            },
        ) { contentPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding)
                    .consumeWindowInsets(contentPadding)
                    .imePadding(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxSize()
                        .padding(horizontal = MaterialTheme.padding.medium),
                ) {
                    Spacer(Modifier.height(MaterialTheme.padding.small))

                    // Search field
                    OutlinedTextField(
                        value = state.query,
                        onValueChange = screenModel::onQueryChange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(KMR.strings.ocr_search_hint)) },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = {
                            if (state.query.isNotEmpty()) {
                                IconButton(onClick = { screenModel.onQueryChange("") }) {
                                    Icon(
                                        Icons.Outlined.Clear,
                                        contentDescription = stringResource(MR.strings.action_clear_search),
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                    )

                    Spacer(Modifier.height(MaterialTheme.padding.small))

                    // Keep page validation visible regardless of the result list's scroll position.
                    if (checkingResult) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = MaterialTheme.padding.small)
                                .semantics { liveRegion = LiveRegionMode.Polite },
                            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text(
                                text = stringResource(KMR.strings.ocr_checking_result),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = MaterialTheme.padding.small),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    ) {
                        when (state.searchContent()) {
                            OcrSearchContent.SETUP -> item {
                                val setupAction = stringResource(KMR.strings.ocr_setup_action)
                                Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                                    OcrIndexRunSummary(state.indexProgress)
                                    Text(stringResource(KMR.strings.ocr_empty_state_no_index, setupAction))
                                    MaxPagesRow(state.maxPages, screenModel::setMaxPages)
                                    Button(
                                        onClick = {
                                            focusManager.clearFocus()
                                            screenModel.requestIndexAll()
                                        },
                                    ) {
                                        Text(setupAction)
                                    }
                                }
                            }

                            OcrSearchContent.SEARCHING -> item {
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            }

                            OcrSearchContent.NO_RECOGNIZED_TEXT -> item {
                                Text(stringResource(KMR.strings.ocr_empty_state_no_recognized))
                            }

                            OcrSearchContent.NO_MATCHES -> item {
                                Text(stringResource(KMR.strings.ocr_empty_state_no_results, state.query))
                            }

                            OcrSearchContent.RESULTS -> {
                                items(state.results, key = { it.indexedPageId }) { result ->
                                    OcrResultCard(
                                        result = result,
                                        canOpen = !checkingResult,
                                        canClear = !state.isIndexRunning,
                                        onClick = {
                                            if (!checkingResult) {
                                                checkingResult = true
                                                resultScope.launch {
                                                    try {
                                                        screenModel.openResult(result) { target ->
                                                            val intent = ReaderActivity.newIntent(
                                                                context,
                                                                result.mangaId,
                                                                result.chapterId,
                                                                result.pageIndex,
                                                            )
                                                            target.writeTo(intent)
                                                            context.startActivity(intent)
                                                        }
                                                    } finally {
                                                        checkingResult = false
                                                    }
                                                }
                                            }
                                        },
                                        onClearChapter = { pendingClearChapterId = result.chapterId },
                                        onClearManga = { pendingClearMangaId = result.mangaId },
                                    )
                                }
                            }

                            OcrSearchContent.IDLE -> Unit
                        }
                    }

                    if (state.isIndexRunning) {
                        OcrIndexRunningStatus(
                            progress = state.indexProgress,
                            onCancel = screenModel::cancelIndexing,
                        )
                    }
                }
            }
        }

        if (showIndexMaintenance) {
            OcrIndexMaintenanceDialog(
                state = state,
                screenModel = screenModel,
                onDismiss = { showIndexMaintenance = false },
            )
        }

        pendingClearChapterId?.let { chapterId ->
            AlertDialog(
                onDismissRequest = { pendingClearChapterId = null },
                title = { Text(stringResource(KMR.strings.ocr_clear_chapter_confirm_title)) },
                text = { Text(stringResource(KMR.strings.ocr_clear_chapter_confirm_message)) },
                confirmButton = {
                    Button(
                        onClick = {
                            screenModel.deleteOcrForChapter(chapterId)
                            pendingClearChapterId = null
                        },
                        enabled = !state.isIndexRunning,
                    ) {
                        Text(stringResource(KMR.strings.ocr_clear_index_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingClearChapterId = null }) {
                        Text(stringResource(tachiyomi.i18n.MR.strings.action_cancel))
                    }
                },
            )
        }

        pendingClearMangaId?.let { mangaId ->
            AlertDialog(
                onDismissRequest = { pendingClearMangaId = null },
                title = { Text(stringResource(KMR.strings.ocr_clear_manga_confirm_title)) },
                text = { Text(stringResource(KMR.strings.ocr_clear_manga_confirm_message)) },
                confirmButton = {
                    Button(
                        onClick = {
                            screenModel.deleteOcrForManga(mangaId)
                            pendingClearMangaId = null
                        },
                        enabled = !state.isIndexRunning,
                    ) {
                        Text(stringResource(KMR.strings.ocr_clear_index_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingClearMangaId = null }) {
                        Text(stringResource(tachiyomi.i18n.MR.strings.action_cancel))
                    }
                },
            )
        }

        // Index all confirm
        if (state.showIndexAllConfirm) {
            AlertDialog(
                onDismissRequest = screenModel::dismissIndexAllConfirm,
                title = { Text(stringResource(KMR.strings.ocr_index_all_confirm_title)) },
                text = { Text(stringResource(KMR.strings.ocr_index_all_confirm_message)) },
                confirmButton = {
                    Button(onClick = screenModel::startIndexAll) {
                        Text(stringResource(KMR.strings.ocr_index_all_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = screenModel::dismissIndexAllConfirm) {
                        Text(stringResource(tachiyomi.i18n.MR.strings.action_cancel))
                    }
                },
            )
        }

        // Force re-index confirm
        if (state.showForceReindexConfirm) {
            AlertDialog(
                onDismissRequest = screenModel::dismissForceReindexConfirm,
                title = { Text(stringResource(KMR.strings.ocr_force_reindex_confirm_title)) },
                text = { Text(stringResource(KMR.strings.ocr_force_reindex_confirm_message)) },
                confirmButton = {
                    Button(onClick = screenModel::startForceReindex) {
                        Text(stringResource(KMR.strings.ocr_force_reindex_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = screenModel::dismissForceReindexConfirm) {
                        Text(stringResource(tachiyomi.i18n.MR.strings.action_cancel))
                    }
                },
            )
        }

        // Clear confirm
        if (state.showClearConfirm) {
            AlertDialog(
                onDismissRequest = screenModel::dismissClearConfirm,
                title = { Text(stringResource(KMR.strings.ocr_clear_index_confirm_title)) },
                text = { Text(stringResource(KMR.strings.ocr_clear_index_confirm_message)) },
                confirmButton = {
                    Button(onClick = screenModel::clearIndex) {
                        Text(stringResource(KMR.strings.ocr_clear_index_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = screenModel::dismissClearConfirm) {
                        Text(stringResource(tachiyomi.i18n.MR.strings.action_cancel))
                    }
                },
            )
        }

        // Error snackbar — KMK v0.7.46: typed key mapped to a KMR string, never raw exception text
        state.errorKey?.let { key ->
            Snackbar(
                action = {
                    TextButton(
                        onClick = if (state.errorAction == OcrSearchScreenModel.ErrorAction.RETRY_SEARCH) {
                            screenModel::retrySearch
                        } else {
                            screenModel::clearError
                        },
                    ) {
                        Text(
                            stringResource(
                                if (state.errorAction == OcrSearchScreenModel.ErrorAction.RETRY_SEARCH) {
                                    tachiyomi.i18n.MR.strings.action_retry
                                } else {
                                    tachiyomi.i18n.MR.strings.action_ok
                                },
                            ),
                        )
                    }
                },
            ) {
                Text(stringResource(ocrErrorMessageRes(key)))
            }
        }
    }
}

internal enum class OcrSearchContent {
    SETUP,
    SEARCHING,
    NO_RECOGNIZED_TEXT,
    NO_MATCHES,
    RESULTS,
    IDLE,
}

internal fun OcrSearchScreenModel.State.searchContent(): OcrSearchContent = when {
    results.isNotEmpty() -> OcrSearchContent.RESULTS
    indexStats?.processedPages == 0L -> if (isIndexRunning) OcrSearchContent.IDLE else OcrSearchContent.SETUP
    errorAction == OcrSearchScreenModel.ErrorAction.RETRY_SEARCH -> OcrSearchContent.IDLE
    isSearching || (isLoadingIndexStats && query.isNotBlank()) -> OcrSearchContent.SEARCHING
    indexStats?.recognizedPages == 0L && !isIndexRunning -> OcrSearchContent.NO_RECOGNIZED_TEXT
    query.isNotBlank() -> OcrSearchContent.NO_MATCHES
    else -> OcrSearchContent.IDLE
}

@Composable
private fun OcrIndexRunningStatus(progress: OcrIndexProgress?, onCancel: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            if (progress != null && progress.totalPages > 0) {
                Text(
                    text = pluralStringResource(
                        KMR.plurals.ocr_indexing_progress_v2,
                        count = progress.totalPages,
                        progress.completedPages,
                        progress.totalPages,
                        progress.recognizedPages,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                LinearProgressIndicator(
                    progress = { progress.completedPages.toFloat() / progress.totalPages },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Text(
                    text = stringResource(KMR.strings.ocr_indexing_starting),
                    style = MaterialTheme.typography.bodySmall,
                )
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        TextButton(onClick = onCancel) {
            Text(stringResource(KMR.strings.ocr_cancel_indexing))
        }
    }
}

@Composable
private fun OcrIndexMaintenanceDialog(
    state: OcrSearchScreenModel.State,
    screenModel: OcrSearchScreenModel,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(KMR.strings.ocr_manage_index)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                Text(stringResource(KMR.strings.ocr_latin_only_disclaimer))
                val stats = state.indexStats
                if (stats != null && (stats.processedPages > 0 || stats.oldEngineRows > 0)) {
                    Text(
                        pluralStringResource(
                            KMR.plurals.ocr_index_status_v2,
                            count = stats.totalChapters.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
                            stats.recognizedPages,
                            stats.processedPages,
                            stats.totalManga,
                            stats.totalChapters,
                            formatBytes(stats.estimatedBytes),
                        ),
                    )
                }

                if (state.isIndexRunning) {
                    OcrIndexRunningStatus(state.indexProgress, screenModel::cancelIndexing)
                } else {
                    OcrIndexRunSummary(state.indexProgress)
                    MaxPagesRow(state.maxPages, screenModel::setMaxPages)
                    Button(
                        onClick = {
                            onDismiss()
                            screenModel.requestIndexAll()
                        },
                    ) {
                        Text(stringResource(KMR.strings.ocr_index_all_downloaded))
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            screenModel.requestForceReindex()
                        },
                    ) {
                        Text(stringResource(KMR.strings.ocr_force_reindex_all))
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            screenModel.requestClearIndex()
                        },
                    ) {
                        Text(stringResource(KMR.strings.ocr_clear_index))
                    }
                    if (stats != null && (stats.emptyPages > 0 || stats.failedPages > 0)) {
                        TextButton(onClick = screenModel::clearEmptyAndFailed) {
                            Text(stringResource(KMR.strings.ocr_clear_empty_and_failed))
                        }
                    }
                    if (stats != null && stats.oldEngineRows > 0) {
                        TextButton(onClick = screenModel::clearOldEngineRows) {
                            Text(
                                pluralStringResource(
                                    KMR.plurals.ocr_index_status_old_rows,
                                    count = stats.oldEngineRows.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
                                    stats.oldEngineRows,
                                ),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(MR.strings.action_close))
            }
        },
    )
}

@Composable
private fun OcrIndexRunSummary(progress: OcrIndexProgress?) {
    if (progress == null || progress.isRunning) return
    if (progress.isFailed) {
        val error = OcrErrorKey.fromStorageKey(progress.lastError) ?: OcrErrorKey.Internal
        Text(
            text = stringResource(ocrErrorMessageRes(error)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
    if (progress.isCancelled) {
        Text(
            text = stringResource(KMR.strings.ocr_error_cancelled),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (progress.failedPages > 0) {
        Text(
            text = pluralStringResource(
                KMR.plurals.ocr_failed_pages_run,
                count = progress.failedPages,
                progress.failedPages,
            ),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (progress.unreadableChapters > 0) {
        Text(
            text = pluralStringResource(
                KMR.plurals.ocr_unreadable_chapters,
                count = progress.unreadableChapters,
                progress.unreadableChapters,
            ),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun MaxPagesRow(currentLimit: Int, onSelect: (Int) -> Unit) {
    val options = listOf(0, 50, 100, 250, 500)
    var expanded by remember { mutableStateOf(false) }
    val label = if (currentLimit == 0) {
        stringResource(KMR.strings.ocr_max_pages_unlimited)
    } else {
        currentLimit.toString()
    }
    Box {
        TextButton(onClick = { expanded = true }) {
            Text(
                text = stringResource(KMR.strings.ocr_max_pages_label, label),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { limit ->
                DropdownMenuItem(
                    text = {
                        Text(
                            if (limit == 0) {
                                stringResource(KMR.strings.ocr_max_pages_unlimited)
                            } else {
                                limit.toString()
                            },
                        )
                    },
                    onClick = {
                        onSelect(limit)
                        expanded = false
                    },
                )
            }
        }
    }
}

// KMK v0.7.46: maps a typed OcrErrorKey to its KMR string, including a generic fallback for legacy
// stored rows whose error_message predates this classification and holds raw exception text.
private fun ocrErrorMessageRes(key: OcrErrorKey) = when (key) {
    OcrErrorKey.UnreadableChapters -> KMR.strings.ocr_error_unreadable_chapters
    OcrErrorKey.ResultUnavailable -> KMR.strings.ocr_error_result_unavailable
    OcrErrorKey.Storage -> KMR.strings.ocr_error_storage
    OcrErrorKey.ImageDecode -> KMR.strings.ocr_error_image_decode
    OcrErrorKey.ResourceLimit -> KMR.strings.ocr_error_resource_limit
    OcrErrorKey.NoDownloadedPages -> KMR.strings.ocr_error_no_downloaded_pages
    OcrErrorKey.Cancelled -> KMR.strings.ocr_error_cancelled
    OcrErrorKey.PermissionOrFileAccess -> KMR.strings.ocr_error_file_access
    OcrErrorKey.Internal -> KMR.strings.ocr_error_internal
}

@Composable
internal fun OcrResultCard(
    result: OcrSearchResult,
    canOpen: Boolean,
    onClick: () -> Unit,
    onClearChapter: () -> Unit,
    onClearManga: () -> Unit,
    canClear: Boolean = true,
) {
    val pageLabel = stringResource(KMR.strings.ocr_result_page, result.pageIndex + 1)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = canOpen, onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(MaterialTheme.padding.medium)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = result.mangaTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                // KMK v0.7.46 Phase 3: compact overflow menu for per-chapter/per-manga OCR clearing
                var menuExpanded by remember { mutableStateOf(false) }
                Box {
                    IconButton(enabled = canClear, onClick = { menuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = stringResource(
                                KMR.strings.ocr_result_actions,
                                result.mangaTitle,
                                result.chapterName,
                                pageLabel,
                            ),
                        )
                    }
                    DropdownMenu(expanded = menuExpanded && canClear, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(KMR.strings.ocr_clear_chapter)) },
                            onClick = {
                                menuExpanded = false
                                onClearChapter()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(KMR.strings.ocr_clear_manga)) },
                            onClick = {
                                menuExpanded = false
                                onClearManga()
                            },
                        )
                    }
                }
            }
            if (result.sourceName != null) {
                // KMK --> v0.8.19: evaluation mode source-name obfuscation
                Text(
                    text = if (rememberEvaluationModeEnabled()) {
                        EvaluationModeFormatter.sourceLabel(result.sourceId)
                    } else {
                        result.sourceName
                    },
                    // KMK <--
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
            Text(
                text = result.chapterName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = pageLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = matchTypeLabel(result),
                style = MaterialTheme.typography.labelSmall,
                color = when (result.matchType) {
                    OcrMatchType.EXACT -> MaterialTheme.colorScheme.primary
                    OcrMatchType.ALL_TOKENS -> MaterialTheme.colorScheme.secondary
                    OcrMatchType.PARTIAL -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (result.snippet.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = result.snippet,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                )
            }
        }
    }
}

@Composable
private fun matchTypeLabel(result: OcrSearchResult): String = when (result.matchType) {
    OcrMatchType.EXACT -> stringResource(KMR.strings.ocr_match_exact)
    OcrMatchType.ALL_TOKENS -> stringResource(KMR.strings.ocr_match_all_tokens)
    OcrMatchType.PARTIAL -> pluralStringResource(
        KMR.plurals.ocr_match_partial,
        count = result.matchedWords.size + result.missingWords.size,
        result.matchedWords.size,
        result.matchedWords.size + result.missingWords.size,
    )
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "${DecimalFormat("0.#").format(kb)} KB"
    val mb = kb / 1024.0
    return "${DecimalFormat("0.#").format(mb)} MB"
}

// KMK <--
