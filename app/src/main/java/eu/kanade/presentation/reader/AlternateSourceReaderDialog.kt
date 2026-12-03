package eu.kanade.presentation.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.util.formatChapterNumber
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderCandidateRow
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderGenericLabelKind
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderLoadState
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderOpaqueToken
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderPresentation
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderRecoveryReason
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderResolvingPurpose
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun AlternateSourceReaderDialog(
    presentation: AlternateSourceReaderPresentation,
    onDismiss: () -> Unit,
    onSearchMore: () -> Unit,
    onSearchInApp: () -> Unit,
    // KMK v0.8.25: compare the versions (Best Version) and pick one to read from; null hides the button
    onCompareVersions: (() -> Unit)? = null,
    onSelectSource: (AlternateSourceReaderOpaqueToken) -> Unit,
    onConfirmSource: () -> Unit,
    onSelectChapter: (AlternateSourceReaderOpaqueToken) -> Unit,
    onConfirmChapter: () -> Unit,
    onConfirmPair: () -> Unit,
    onConfirmProvisional: () -> Unit,
    onConfirmSkip: () -> Unit,
    onRetry: () -> Unit,
) {
    when (presentation) {
        AlternateSourceReaderPresentation.Hidden -> Unit
        is AlternateSourceReaderPresentation.ChoosingSource -> SelectionDialog(
            // KMK v0.8.25: from the Next row, only the versions that can continue; search and compare stay in the full chooser
            title = stringResource(
                if (presentation.continuation) {
                    KMR.strings.alternate_source_reader_continue_title
                } else {
                    KMR.strings.alternate_source_reader_choose_source_title
                },
            ),
            subtitle = presentation.currentSourceLabel?.let {
                stringResource(KMR.strings.alternate_source_reader_current_source, it)
            },
            content = presentation.content,
            onDismiss = onDismiss,
            onSelect = onSelectSource,
            selectedToken = presentation.selectedToken,
            onConfirm = onConfirmSource,
            extraAction = onSearchMore.takeUnless { presentation.continuation },
            inAppAction = onSearchInApp.takeUnless { presentation.continuation },
            compareAction = onCompareVersions.takeUnless { presentation.continuation },
            retryAction = onRetry,
        )
        is AlternateSourceReaderPresentation.ChoosingChapter -> SelectionDialog(
            title = stringResource(KMR.strings.alternate_source_reader_choose_chapter_title),
            // KMK v0.8.24: say what to pick and what each button does; the old note about returning to the primary
            // source made users unsure which button went back.
            subtitle = stringResource(KMR.strings.alternate_source_reader_choose_chapter_hint),
            confirmLabel = stringResource(KMR.strings.alternate_source_reader_read_this_chapter),
            dismissLabel = stringResource(KMR.strings.alternate_source_reader_stay_here),
            content = presentation.content,
            onDismiss = onDismiss,
            onSelect = onSelectChapter,
            selectedToken = presentation.selectedToken,
            onConfirm = onConfirmChapter,
            retryAction = onRetry,
            bringSelectedIntoView = true,
        )
        is AlternateSourceReaderPresentation.ConfirmPair -> ConfirmationDialog(
            title = stringResource(KMR.strings.alternate_source_reader_confirm_pair_title),
            message = stringResource(KMR.strings.alternate_source_reader_confirm_pair_message),
            confirmLabel = stringResource(KMR.strings.wording_reader_confirm_manga),
            onDismiss = onDismiss,
            onConfirm = onConfirmPair,
        )
        is AlternateSourceReaderPresentation.ConfirmProvisional -> ConfirmationDialog(
            title = stringResource(KMR.strings.alternate_source_reader_confirm_provisional_title),
            message = stringResource(KMR.strings.alternate_source_reader_confirm_provisional_message),
            confirmLabel = stringResource(KMR.strings.wording_reader_read_chapter),
            onDismiss = onDismiss,
            onConfirm = onConfirmProvisional,
        )
        AlternateSourceReaderPresentation.ConfirmSkip -> ConfirmationDialog(
            title = stringResource(KMR.strings.alternate_source_reader_confirm_skip_title),
            message = stringResource(KMR.strings.alternate_source_reader_confirm_skip_message),
            confirmLabel = stringResource(KMR.strings.wording_reader_mark_wrong_match),
            onDismiss = onDismiss,
            onConfirm = onConfirmSkip,
        )
        is AlternateSourceReaderPresentation.Resolving -> AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            text = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator()
                    Text(
                        stringResource(
                            when (presentation.purpose) {
                                AlternateSourceReaderResolvingPurpose.ENTRY -> KMR.strings.alternate_source_reader_resolving_entry
                                AlternateSourceReaderResolvingPurpose.CORRECTION -> KMR.strings.alternate_source_reader_resolving_correction
                                AlternateSourceReaderResolvingPurpose.RETURN -> KMR.strings.alternate_source_reader_resolving_return
                            },
                        ),
                    )
                }
            },
        )
        is AlternateSourceReaderPresentation.RecoverableFailure -> AlertDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                if (presentation.canRetry) {
                    TextButton(onClick = onRetry, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                        Text(stringResource(MR.strings.action_retry))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
            text = { Text(stringResource(presentation.reason.resource)) },
        )
    }
}

@Composable
private fun SelectionDialog(
    title: String,
    subtitle: String? = null,
    content: AlternateSourceReaderLoadState<AlternateSourceReaderCandidateRow>,
    onDismiss: () -> Unit,
    onSelect: (AlternateSourceReaderOpaqueToken) -> Unit,
    selectedToken: AlternateSourceReaderOpaqueToken? = null,
    onConfirm: (() -> Unit)? = null,
    extraAction: (() -> Unit)? = null,
    inAppAction: (() -> Unit)? = null,
    compareAction: (() -> Unit)? = null,
    retryAction: (() -> Unit)? = null,
    bringSelectedIntoView: Boolean = false,
    confirmLabel: String? = null,
    dismissLabel: String? = null,
) {
    val selectedListState = rememberLazyListState()
    LaunchedEffect(bringSelectedIntoView, selectedToken, content) {
        if (bringSelectedIntoView) {
            val selectedContent =
                content as? AlternateSourceReaderLoadState.Content<AlternateSourceReaderCandidateRow>
            val selectedIndex = selectedContent
                ?.items
                ?.indexOfFirst { it.token == selectedToken }
                ?: -1
            if (selectedIndex >= 0) {
                val partialFailureOffset = if (selectedContent?.hasPartialFailure == true) 1 else 0
                selectedListState.scrollToItem(selectedIndex + partialFailureOffset)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title)
                subtitle?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            FlowRow(
                horizontalArrangement = Arrangement.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                compareAction?.let {
                    TextButton(onClick = it, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                        Text(stringResource(KMR.strings.alternate_source_reader_compare_versions))
                    }
                }
                inAppAction?.let {
                    TextButton(onClick = it, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                        Text(stringResource(KMR.strings.alternate_source_reader_search_in_app))
                    }
                }
                extraAction?.let {
                    TextButton(onClick = it, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                        Text(stringResource(KMR.strings.alternate_source_reader_search_more))
                    }
                }
                if (
                    content is AlternateSourceReaderLoadState.Failed ||
                    (content as? AlternateSourceReaderLoadState.Content)?.hasPartialFailure == true
                ) {
                    retryAction?.let {
                        TextButton(onClick = it, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                            Text(stringResource(MR.strings.action_retry))
                        }
                    }
                }
                // KMK v0.9.0: with nothing to choose, OK is left out instead of shown disabled between the search buttons
                onConfirm?.takeIf { content is AlternateSourceReaderLoadState.Content<*> }?.let {
                    TextButton(
                        onClick = it,
                        enabled = selectedToken != null,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(confirmLabel ?: stringResource(MR.strings.action_ok))
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(dismissLabel ?: stringResource(MR.strings.action_cancel))
            }
        },
        text = {
            if (bringSelectedIntoView && content is AlternateSourceReaderLoadState.Content) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    state = selectedListState,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (content.hasPartialFailure) {
                        item {
                            Text(
                                text = stringResource(KMR.strings.alternate_source_reader_partial),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    items(content.items, key = { it.token.value }) { row ->
                        CandidateRow(row, selectedToken, onSelect)
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when (content) {
                        AlternateSourceReaderLoadState.Loading -> {
                            CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                            Text(stringResource(KMR.strings.alternate_source_reader_loading))
                        }
                        AlternateSourceReaderLoadState.Empty -> Text(
                            stringResource(KMR.strings.alternate_source_reader_empty),
                        )
                        is AlternateSourceReaderLoadState.Failed -> Text(stringResource(content.reason.resource))
                        is AlternateSourceReaderLoadState.Content -> {
                            if (content.hasPartialFailure) {
                                Text(
                                    text = stringResource(KMR.strings.alternate_source_reader_partial),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            content.items.forEach { row ->
                                CandidateRow(row, selectedToken, onSelect)
                            }
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun CandidateRow(
    row: AlternateSourceReaderCandidateRow,
    selectedToken: AlternateSourceReaderOpaqueToken?,
    onSelect: (AlternateSourceReaderOpaqueToken) -> Unit,
) {
    val label = row.primaryLabel ?: row.genericLabel?.let { generic ->
        stringResource(
            when (generic.kind) {
                AlternateSourceReaderGenericLabelKind.SOURCE -> KMR.strings.alternate_source_reader_generic_source
                AlternateSourceReaderGenericLabelKind.CHAPTER -> KMR.strings.alternate_source_reader_generic_chapter
            },
            generic.ordinal,
        )
    }.orEmpty()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .selectable(
                selected = row.token == selectedToken,
                role = Role.RadioButton,
                onClick = { onSelect(row.token) },
            )
            .semantics { stateDescription = label }
            .padding(vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            RadioButton(
                selected = row.token == selectedToken,
                onClick = null,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 12.dp),
            ) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                row.secondaryLabel?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // KMK v0.8.25 -->
                row.latestChapter?.let { latest ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(MR.strings.display_mode_chapter, formatChapterNumber(latest.toDouble())),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (row.chaptersAhead > 0) {
                            Text(
                                text = pluralStringResource(
                                    KMR.plurals.alternate_source_reader_chapters_ahead,
                                    count = row.chaptersAhead,
                                    row.chaptersAhead,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                // KMK <--
            }
        }
    }
}

@Composable
private fun ConfirmationDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(stringResource(MR.strings.action_cancel))
            }
        },
    )
}

private val AlternateSourceReaderRecoveryReason.resource
    get() = when (this) {
        AlternateSourceReaderRecoveryReason.ROUTE_UNAVAILABLE -> KMR.strings.alternate_source_reader_error_route_unavailable
        AlternateSourceReaderRecoveryReason.ROUTE_CHANGED -> KMR.strings.alternate_source_reader_error_route_changed
        AlternateSourceReaderRecoveryReason.CONFLICT -> KMR.strings.alternate_source_reader_error_conflict
        AlternateSourceReaderRecoveryReason.RETRIES_EXHAUSTED -> KMR.strings.alternate_source_reader_error_retries
        AlternateSourceReaderRecoveryReason.LOOP_STOPPED -> KMR.strings.alternate_source_reader_error_loop
        AlternateSourceReaderRecoveryReason.INVALID_SESSION -> KMR.strings.alternate_source_reader_error_invalid_session
        AlternateSourceReaderRecoveryReason.FAILED -> KMR.strings.alternate_source_reader_error_failed
        AlternateSourceReaderRecoveryReason.NEXT_CHAPTER_GONE -> KMR.strings.alternate_source_reader_error_next_gone
    }
