package eu.kanade.presentation.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.util.formatChapterNumber
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderAheadChecker
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderAvailability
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
    onDifferentManga: () -> Unit = onDismiss,
    onConfirmProvisional: () -> Unit,
    onConfirmSkip: () -> Unit,
    onRetry: () -> Unit,
    // KMK: opens the settings that control when and how this offer appears
    onOpenSettings: (() -> Unit)? = null,
    // KMK: where the extensions of saved sources can be installed again
    onOpenExtensions: (() -> Unit)? = null,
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
            subtitle = listOfNotNull(
                presentation.currentSourceLabel?.let {
                    stringResource(KMR.strings.alternate_source_reader_current_source, it)
                },
                when {
                    presentation.checkingLater -> stringResource(KMR.strings.alternate_check_later)
                    presentation.laterCoverage == null -> null
                    (presentation.content as? AlternateSourceReaderLoadState.Content)?.items?.any { it.chaptersAhead > 0 } == true -> null
                    presentation.laterCoverage == AlternateSourceReaderAheadChecker.Coverage.COMPLETE -> stringResource(KMR.strings.alternate_none_later)
                    else -> stringResource(KMR.strings.alternate_partial_later)
                },
            ).joinToString("\n").ifEmpty { null },
            content = presentation.content,
            onDismiss = onDismiss,
            onSelect = onSelectSource,
            selectedToken = presentation.selectedToken,
            onConfirm = onConfirmSource,
            confirmLabel = stringResource(KMR.strings.alternate_source_reader_use_source),
            sourceChoices = true,
            extraAction = onSearchMore.takeUnless { presentation.continuation || presentation.searchedInstalledSources },
            inAppAction = onSearchInApp.takeUnless { presentation.continuation },
            compareAction = onCompareVersions.takeIf { presentation.content is AlternateSourceReaderLoadState.Content },
            retryAction = onRetry,
            settingsAction = onOpenSettings,
            missingSources = presentation.missingSources,
            extensionsAction = onOpenExtensions,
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
        is AlternateSourceReaderPresentation.ConfirmPair -> ConfirmPairDialog(presentation, onDismiss, onConfirmPair, onDifferentManga)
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
    onConfirm: () -> Unit,
    confirmLabel: String,
    sourceChoices: Boolean = false,
    extraAction: (() -> Unit)? = null,
    inAppAction: (() -> Unit)? = null,
    compareAction: (() -> Unit)? = null,
    retryAction: (() -> Unit)? = null,
    bringSelectedIntoView: Boolean = false,
    dismissLabel: String? = null,
    settingsAction: (() -> Unit)? = null,
    missingSources: List<String> = emptyList(),
    extensionsAction: (() -> Unit)? = null,
) {
    val selectedListState = rememberLazyListState()
    LaunchedEffect(bringSelectedIntoView, content) {
        if (bringSelectedIntoView) {
            val selectedContent =
                content as? AlternateSourceReaderLoadState.Content<AlternateSourceReaderCandidateRow>
            val selectedIndex = selectedContent
                ?.items
                ?.indexOfFirst { it.token == selectedToken }
                ?: -1
            if (selectedIndex >= 0 && selectedContent?.hasPartialFailure != true) {
                selectedListState.scrollToItem(selectedIndex)
            }
        }
    }

    val hasCandidates = content is AlternateSourceReaderLoadState.Content
    // Below the list, however long it is. On a small screen with large text they'd leave no room for it, so they come last in it.
    val searchStaysInView = LocalConfiguration.current.screenHeightDp / LocalDensity.current.fontScale >= 480
    val searchActions: @Composable () -> Unit = {
        Column {
            extraAction?.let { search ->
                TextButton(onClick = search) { Text(stringResource(KMR.strings.alternate_source_reader_search_more)) }
            }
            inAppAction?.let { search ->
                TextButton(onClick = search) { Text(stringResource(KMR.strings.alternate_source_reader_search_in_app)) }
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val compactTitle = LocalDensity.current.fontScale >= 1.5f
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = if (compactTitle) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f),
                    )
                    settingsAction?.let {
                        IconButton(onClick = it) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = stringResource(KMR.strings.kmk_alternate_source_settings),
                            )
                        }
                    }
                }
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val padding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                TextButton(
                    onClick = onDismiss,
                    modifier = if (hasCandidates) Modifier.weight(1f) else Modifier,
                    contentPadding = padding,
                ) {
                    Text(dismissLabel ?: stringResource(MR.strings.action_cancel), textAlign = TextAlign.Center)
                }
                if (hasCandidates) {
                    Button(
                        onClick = onConfirm,
                        enabled = selectedToken != null,
                        modifier = Modifier.weight(1f),
                        contentPadding = padding,
                    ) {
                        Text(confirmLabel, textAlign = TextAlign.Center)
                    }
                }
            }
        },
        text = {
            Column {
                compareAction?.let { compare ->
                    TextButton(onClick = compare) { Text(stringResource(KMR.strings.alternate_source_reader_compare_versions)) }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 420.dp).selectableGroup(),
                    state = selectedListState,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    when (content) {
                        AlternateSourceReaderLoadState.Loading -> item {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator()
                                Text(stringResource(KMR.strings.alternate_source_reader_loading))
                            }
                        }
                        // With saved sources that only need their extension, "none found" would be wrong. The note below says so.
                        AlternateSourceReaderLoadState.Empty -> if (missingSources.isEmpty()) {
                            item { Text(stringResource(KMR.strings.alternate_source_reader_empty)) }
                        }
                        is AlternateSourceReaderLoadState.Failed -> item {
                            Column {
                                Text(stringResource(content.reason.resource))
                                RetryButton(retryAction)
                            }
                        }
                        is AlternateSourceReaderLoadState.Content -> {
                            if (content.hasPartialFailure) {
                                item {
                                    Column {
                                        Text(
                                            text = stringResource(KMR.strings.alternate_source_reader_partial),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        RetryButton(retryAction)
                                    }
                                }
                            }
                            items(content.items, key = { it.token.value }) { row ->
                                CandidateRow(row, selectedToken, onSelect, sourceChoices = sourceChoices)
                            }
                        }
                    }
                    if (missingSources.isNotEmpty() && content != AlternateSourceReaderLoadState.Loading) {
                        item(key = "missing-sources") {
                            MissingSources(missingSources, onlyChoice = content == AlternateSourceReaderLoadState.Empty, extensionsAction)
                        }
                    }
                    if (!searchStaysInView) item(key = "search") { searchActions() }
                }
                if (searchStaysInView) searchActions()
            }
        },
    )
}

/** Saved sources without their extension: named once each, not offered as choices, with the way to get them back. */
@Composable
private fun MissingSources(names: List<String>, onlyChoice: Boolean, onOpenExtensions: (() -> Unit)?) {
    val named = names.filter(String::isNotBlank)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(
            text = if (onlyChoice) {
                stringResource(KMR.strings.alternate_source_reader_none_installed)
            } else {
                pluralStringResource(KMR.plurals.alternate_source_reader_missing_sources, names.size, names.size)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (named.isNotEmpty()) {
            Text(
                text = named.joinToString(", "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        onOpenExtensions?.let { open ->
            TextButton(onClick = open) { Text(stringResource(KMR.strings.alternate_source_reader_open_extensions)) }
        }
    }
}

@Composable
private fun RetryButton(onRetry: (() -> Unit)?) {
    if (onRetry != null) {
        TextButton(onClick = onRetry) { Text(stringResource(MR.strings.action_retry)) }
    }
}

/** Names both versions, so the question can be answered without remembering what was picked. */
@Composable
private fun ConfirmPairDialog(
    presentation: AlternateSourceReaderPresentation.ConfirmPair,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onDifferent: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(KMR.strings.alternate_source_reader_confirm_pair_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                presentation.reading?.let { VersionRow(stringResource(KMR.strings.alternate_source_reader_version_reading), it) }
                presentation.chosen?.let { VersionRow(stringResource(KMR.strings.alternate_source_reader_version_chosen), it) }
                Text(stringResource(KMR.strings.alternate_source_reader_confirm_pair_message))
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(stringResource(KMR.strings.wording_reader_confirm_manga))
            }
        },
        dismissButton = {
            TextButton(onClick = onDifferent, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(stringResource(KMR.strings.alternate_source_reader_pick_another))
            }
        },
    )
}

@Composable
private fun VersionRow(label: String, version: AlternateSourceReaderPresentation.Version) {
    Row(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MangaCover.Book(data = version.manga, modifier = Modifier.width(56.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(version.manga.title, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(version.sourceName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CandidateRow(
    row: AlternateSourceReaderCandidateRow,
    selectedToken: AlternateSourceReaderOpaqueToken?,
    onSelect: (AlternateSourceReaderOpaqueToken) -> Unit,
    sourceChoices: Boolean,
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
    val sourceName = row.secondaryLabel?.takeIf { sourceChoices && it.isNotBlank() }
    val supportingLabel = when {
        sourceName != null -> label
        sourceChoices && row.primaryLabel != null -> stringResource(KMR.strings.identity_review_source_unavailable)
        else -> row.secondaryLabel
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .selectable(
                selected = row.token == selectedToken,
                role = Role.RadioButton,
                onClick = { onSelect(row.token) },
            )
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = row.token == selectedToken,
            onClick = null,
        )
        Column(Modifier.weight(1f)) {
            Text(sourceName ?: label, style = MaterialTheme.typography.bodyLarge)
            supportingLabel?.takeIf { it.isNotBlank() && it != (sourceName ?: label) }?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when (row.availability) {
                AlternateSourceReaderAvailability.READY -> null
                AlternateSourceReaderAvailability.DOWNLOADED_ONLY -> KMR.strings.alternate_source_reader_downloaded_only
                AlternateSourceReaderAvailability.NOT_RESPONDING -> KMR.strings.alternate_source_reader_not_responding
            }?.let { note ->
                Text(
                    text = stringResource(note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            row.latestChapter?.let { latest ->
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
        AlternateSourceReaderRecoveryReason.SOURCE_NOT_INSTALLED -> KMR.strings.alternate_source_reader_error_not_installed
        AlternateSourceReaderRecoveryReason.SOURCE_NOT_RESPONDING -> KMR.strings.alternate_source_reader_error_not_responding
    }
