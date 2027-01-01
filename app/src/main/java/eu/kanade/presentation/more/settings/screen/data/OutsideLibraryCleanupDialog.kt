package eu.kanade.presentation.more.settings.screen.data

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.data.download.OutsideLibraryDownloads
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource

/** KMK: says what would be deleted before anything is. A null [found] is still being counted. */
@Composable
internal fun OutsideLibraryCleanupDialog(
    found: OutsideLibraryDownloads?,
    onConfirm: (OutsideLibraryDownloads) -> Unit,
    onDismiss: () -> Unit,
) {
    val nothing = found != null && found.downloads == 0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    found == null -> stringResource(KMR.strings.outside_cleanup_checking)
                    nothing -> stringResource(KMR.strings.outside_cleanup_nothing)
                    else -> pluralStringResource(KMR.plurals.outside_cleanup_title, found.downloads, found.downloads)
                },
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).semantics { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when {
                    found == null -> Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Text(stringResource(KMR.strings.outside_cleanup_checking_summary))
                    }
                    nothing -> Text(stringResource(KMR.strings.outside_cleanup_nothing_summary))
                    else -> {
                        Text(pluralStringResource(KMR.plurals.outside_cleanup_titles, found.titles, found.titles))
                        Text(stringResource(KMR.strings.outside_cleanup_kept))
                        Text(stringResource(KMR.strings.outside_cleanup_permanent))
                    }
                }
                if (found?.incomplete == true) Text(stringResource(KMR.strings.outside_cleanup_incomplete))
            }
        },
        confirmButton = {
            when {
                found == null -> Unit
                nothing -> TextButton(onClick = onDismiss) { Text(stringResource(MR.strings.action_ok)) }
                else -> TextButton(onClick = { onConfirm(found) }) {
                    Text(pluralStringResource(KMR.plurals.outside_cleanup_confirm, found.downloads, found.downloads))
                }
            }
        },
        dismissButton = if (nothing) {
            null
        } else {
            { TextButton(onClick = onDismiss) { Text(stringResource(MR.strings.action_cancel)) } }
        },
    )
}
