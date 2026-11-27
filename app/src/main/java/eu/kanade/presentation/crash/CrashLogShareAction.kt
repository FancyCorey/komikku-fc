package eu.kanade.presentation.crash

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import eu.kanade.tachiyomi.util.CrashLogUtil
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

@Composable
internal fun rememberCrashLogShareAction(
    exception: Throwable? = null,
    exportCrashLogs: (suspend (Throwable?) -> Unit)? = null,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // An open prompt is transient. Recreating the screen requires a new request.
    var showConfirmation by remember { mutableStateOf(false) }

    if (showConfirmation) {
        AlertDialog(
            onDismissRequest = { showConfirmation = false },
            title = { Text(stringResource(MR.strings.crash_screen_share_warning_title)) },
            text = { Text(stringResource(MR.strings.crash_screen_share_warning_message)) },
            dismissButton = {
                TextButton(onClick = { showConfirmation = false }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (showConfirmation) {
                            showConfirmation = false
                            scope.launch {
                                if (exportCrashLogs != null) {
                                    exportCrashLogs(exception)
                                } else {
                                    CrashLogUtil(context).dumpLogs(exception)
                                }
                            }
                        }
                    },
                ) {
                    Text(stringResource(MR.strings.crash_screen_share_warning_confirm))
                }
            },
        )
    }

    return { showConfirmation = true }
}
