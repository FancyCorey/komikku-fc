package eu.kanade.presentation.crash

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.PreviewLightDark
import eu.kanade.presentation.theme.TachiyomiPreviewTheme
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.InfoScreen

@Composable
fun CrashScreen(
    exception: Throwable?,
    exportCrashLogs: (suspend (Throwable?) -> Unit)? = null,
    onRestartClick: () -> Unit,
) {
    var detailsVisible by remember { mutableStateOf(false) }
    val requestCrashLogShare = rememberCrashLogShareAction(exception, exportCrashLogs)

    InfoScreen(
        icon = Icons.Outlined.BugReport,
        headingText = stringResource(MR.strings.crash_screen_title),
        // KMK: FC has no support channel, so the crash screen asks for the log with the report instead.
        subtitleText = stringResource(KMR.strings.kmk_crash_screen_description, stringResource(MR.strings.app_name)),
        acceptText = stringResource(MR.strings.pref_dump_crash_logs),
        onAcceptClick = requestCrashLogShare,
        rejectText = stringResource(MR.strings.crash_screen_restart_application),
        onRejectClick = onRestartClick,
    ) {
        TextButton(onClick = { detailsVisible = !detailsVisible }) {
            Text(
                stringResource(
                    if (detailsVisible) MR.strings.crash_screen_hide_details else MR.strings.crash_screen_show_details,
                ),
            )
        }
        if (detailsVisible) {
            Box(
                modifier = Modifier
                    .padding(vertical = MaterialTheme.padding.small)
                    .clip(MaterialTheme.shapes.small)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Text(
                    text = exception?.message ?: stringResource(MR.strings.crash_screen_details_unavailable),
                    modifier = Modifier.padding(all = MaterialTheme.padding.small),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@PreviewLightDark
@Composable
private fun CrashScreenPreview() {
    TachiyomiPreviewTheme {
        CrashScreen(exception = RuntimeException("Dummy")) {}
    }
}
