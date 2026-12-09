package eu.kanade.presentation.history.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.PreviewLightDark
import eu.kanade.presentation.components.ClearDataConfirmationDialog
import eu.kanade.presentation.theme.TachiyomiPreviewTheme
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.LabeledCheckbox
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun HistoryDeleteDialog(
    entryCount: Int,
    onDismissRequest: () -> Unit,
    onDelete: (Boolean) -> Unit,
) {
    var removeEverything by rememberSaveable { mutableStateOf(false) }
    val description = if (removeEverything) {
        KMR.strings.history_clear_selected_all_chapters_description
    } else {
        KMR.strings.history_clear_selected_description
    }
    ClearDataConfirmationDialog(
        title = pluralStringResource(KMR.plurals.history_clear_selected_title, entryCount, entryCount),
        message = stringResource(description),
        onDismissRequest = onDismissRequest,
        onClear = { onDelete(removeEverything) },
        scopeOption = {
            LabeledCheckbox(
                label = stringResource(KMR.strings.history_clear_selected_all_chapters),
                checked = removeEverything,
                onCheckedChange = { removeEverything = it },
            )
        },
    )
}

@Composable
fun HistoryDeleteAllDialog(
    onDismissRequest: () -> Unit,
    onDelete: () -> Unit,
) {
    ClearDataConfirmationDialog(
        title = stringResource(KMR.strings.history_clear_all_title),
        message = stringResource(KMR.strings.history_clear_all_description),
        onDismissRequest = onDismissRequest,
        onClear = onDelete,
    )
}

@PreviewLightDark
@Composable
private fun HistoryDeleteDialogPreview() {
    TachiyomiPreviewTheme {
        HistoryDeleteDialog(
            entryCount = 1,
            onDismissRequest = {},
            onDelete = {},
        )
    }
}
