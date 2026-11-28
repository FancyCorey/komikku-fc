package eu.kanade.presentation.manga.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.util.formatChapterNumber
import eu.kanade.tachiyomi.data.download.ScanlatorBranchPolicy
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource

// KMK v0.9.0 -->
/**
 * Download one scanlator's chapters of a manga that has several, and optionally keep to that scanlator. The scanlator the
 * user reads comes first, then the others by what is left; the button says what it will do.
 */
@Composable
fun DownloadFromScanlatorDialog(
    branches: List<ScanlatorBranchPolicy.Branch>,
    preselected: String?,
    onlyBranch: String?,
    submitting: Boolean,
    errorMessage: String?,
    onDismissRequest: () -> Unit,
    onDownload: (branch: String, unreadOnly: Boolean, useOnly: Boolean) -> Unit,
) {
    var unreadOnly by remember { mutableStateOf(true) }
    var selected by remember {
        mutableStateOf(preselected ?: ScanlatorBranchPolicy.ordered(branches, unreadOnly = true).first().name)
    }
    // ticked when the manga already shows only one scanlator; unticking it shows them all again
    var useOnly by remember { mutableStateOf(onlyBranch != null) }
    val ordered = ScanlatorBranchPolicy.ordered(branches, unreadOnly)
    val chosen = branches.firstOrNull { it.name == selected }
    val left = chosen?.left(unreadOnly) ?: 0
    val unnamed = stringResource(KMR.strings.download_from_scanlator_unnamed)
    fun display(name: String) = name.ifBlank { unnamed }
    // the filter changes when the box differs from what the manga shows now
    val changesFilter = if (useOnly) onlyBranch != selected else onlyBranch != null
    val listState = rememberLazyListState()
    // scanlators below the list's last whole row, said in words instead of a row cut in half
    val moreBelow by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastWhole = info.visibleItemsInfo.lastOrNull { it.offset + it.size <= info.viewportEndOffset }?.index ?: -1
            (info.totalItemsCount - 1 - lastWhole).coerceAtLeast(0)
        }
    }

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismissRequest() },
        title = { Text(stringResource(KMR.strings.download_from_scanlator_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                if (onlyBranch != null) {
                    Text(
                        text = stringResource(KMR.strings.download_from_scanlator_showing_only, display(onlyBranch)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        enabled = !submitting,
                        selected = unreadOnly,
                        onClick = { unreadOnly = true },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                    ) { Text(stringResource(KMR.strings.download_from_scanlator_unread)) }
                    SegmentedButton(
                        enabled = !submitting,
                        selected = !unreadOnly,
                        onClick = { unreadOnly = false },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                    ) { Text(stringResource(KMR.strings.download_from_scanlator_all)) }
                }
                // whole rows only: the height is a number of rows, each row has a fixed height
                LazyColumn(Modifier.heightIn(max = ROW_HEIGHT * VISIBLE_ROWS + 1.dp), state = listState) {
                    items(ordered, key = { it.name }) { branch ->
                        BranchRow(
                            branch = branch,
                            name = display(branch.name),
                            unreadOnly = unreadOnly,
                            selected = branch.name == selected,
                            enabled = !submitting,
                            onSelect = { selected = branch.name },
                        )
                        if (branch.readByUser && ordered.size > 1) HorizontalDivider()
                    }
                }
                if (moreBelow > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = pluralStringResource(KMR.plurals.download_from_scanlator_more_below, moreBelow, moreBelow),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .toggleable(value = useOnly, enabled = !submitting, role = Role.Checkbox) { useOnly = it },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = useOnly, onCheckedChange = null, enabled = !submitting)
                    Column(Modifier.padding(start = MaterialTheme.padding.small)) {
                        Text(stringResource(KMR.strings.download_from_scanlator_only_named, display(selected)))
                        Text(
                            text = stringResource(KMR.strings.download_from_scanlator_only_summary),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                // one line, right above the buttons, for what the button does beyond its label, or why it can't
                val outcome = when {
                    chosen == null -> null
                    left > 0 && changesFilter && useOnly ->
                        pluralStringResource(KMR.plurals.download_from_scanlator_outcome_switch, left, left, display(selected))
                    left > 0 && changesFilter ->
                        pluralStringResource(KMR.plurals.download_from_scanlator_outcome_show_all, left, left, display(selected))
                    left == 0 && !changesFilter ->
                        stringResource(KMR.strings.download_from_scanlator_up_to_date_hint, display(chosen.name))
                    else -> null
                }
                if (errorMessage != null) {
                    Text(
                        text = errorMessage,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else if (outcome != null) {
                    Text(text = outcome, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onDownload(selected, unreadOnly, useOnly) },
                enabled = !submitting && (left > 0 || changesFilter),
            ) {
                Text(
                    when {
                        errorMessage != null -> stringResource(MR.strings.action_retry)
                        left > 0 -> pluralStringResource(KMR.plurals.download_from_scanlator_button, left, left)
                        changesFilter && useOnly -> stringResource(KMR.strings.download_from_scanlator_use_only, display(selected))
                        changesFilter -> stringResource(KMR.strings.download_from_scanlator_show_all)
                        else -> stringResource(MR.strings.action_download)
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest, enabled = !submitting) { Text(stringResource(MR.strings.action_cancel)) }
        },
    )
}

@Composable
private fun BranchRow(
    branch: ScanlatorBranchPolicy.Branch,
    name: String,
    unreadOnly: Boolean,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    val left = branch.left(unreadOnly)
    val range = branch.range(unreadOnly)
    val detail = if (left == 0) {
        stringResource(KMR.strings.download_from_scanlator_up_to_date)
    } else {
        listOfNotNull(
            if (unreadOnly) {
                pluralStringResource(KMR.plurals.download_from_scanlator_unread_left, left, left)
            } else {
                pluralStringResource(KMR.plurals.download_from_scanlator_left, left, left)
            },
            range?.let { stringResource(KMR.strings.download_from_scanlator_range, formatChapterNumber(it.start), formatChapterNumber(it.endInclusive)) },
        ).joinToString(" · ")
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column(Modifier.weight(1f).padding(start = MaterialTheme.padding.small)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    name,
                    color = if (left == 0 && !branch.readByUser) muted else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (branch.readByUser) {
                    Text(
                        text = stringResource(KMR.strings.download_from_scanlator_you_read),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = MaterialTheme.padding.small),
                    )
                }
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1)
        }
    }
}

private val ROW_HEIGHT = 60.dp
private const val VISIBLE_ROWS = 5
// KMK <--
