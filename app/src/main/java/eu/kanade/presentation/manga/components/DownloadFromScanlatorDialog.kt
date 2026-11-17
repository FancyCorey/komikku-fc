package eu.kanade.presentation.manga.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.data.download.ScanlatorBranchPolicy
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource

// KMK v0.9.0 -->
/** Download one scanlator's chapters of a manga that has several, and optionally keep to that scanlator. */
@Composable
fun DownloadFromScanlatorDialog(
    branches: List<ScanlatorBranchPolicy.Branch>,
    preselected: String?,
    onDismissRequest: () -> Unit,
    onDownload: (branch: String, unreadOnly: Boolean, useOnly: Boolean) -> Unit,
) {
    var selected by remember {
        mutableStateOf(preselected ?: branches.firstOrNull { it.unreadLeft > 0 }?.name ?: branches.first().name)
    }
    var unreadOnly by remember { mutableStateOf(true) }
    var useOnly by remember { mutableStateOf(false) }
    val chosen = branches.firstOrNull { it.name == selected }
    val left = chosen?.let { if (unreadOnly) it.unreadLeft else it.allLeft } ?: 0

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(KMR.strings.download_from_scanlator_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = unreadOnly,
                        onClick = { unreadOnly = true },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                    ) { Text(stringResource(KMR.strings.download_from_scanlator_unread)) }
                    SegmentedButton(
                        selected = !unreadOnly,
                        onClick = { unreadOnly = false },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                    ) { Text(stringResource(KMR.strings.download_from_scanlator_all)) }
                }
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(branches, key = { it.name }) { branch ->
                        val count = if (unreadOnly) branch.unreadLeft else branch.allLeft
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .selectable(selected = branch.name == selected, role = Role.RadioButton) {
                                    selected = branch.name
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = branch.name == selected, onClick = null)
                            Column(Modifier.padding(start = MaterialTheme.padding.small)) {
                                Text(branch.name.ifBlank { stringResource(KMR.strings.download_from_scanlator_unnamed) })
                                Text(
                                    text = if (count > 0) {
                                        pluralStringResource(KMR.plurals.download_from_scanlator_left, count, count)
                                    } else {
                                        stringResource(KMR.strings.download_from_scanlator_none)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .toggleable(value = useOnly, role = Role.Checkbox) { useOnly = it },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = useOnly, onCheckedChange = null)
                    Text(
                        stringResource(KMR.strings.download_from_scanlator_only),
                        Modifier.padding(start = MaterialTheme.padding.small),
                    )
                }
            }
        },
        confirmButton = {
            // with nothing left to download the button can still apply "Use only this scanlator"
            TextButton(onClick = { onDownload(selected, unreadOnly, useOnly) }, enabled = left > 0 || useOnly) {
                Text(stringResource(MR.strings.action_download))
            }
        },
        dismissButton = { TextButton(onClick = onDismissRequest) { Text(stringResource(MR.strings.action_cancel)) } },
    )
}
// KMK <--
