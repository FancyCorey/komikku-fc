package eu.kanade.presentation.more.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.TachiyomiPreviewTheme
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

internal class GuidesStep(
    private val onRestoreBackup: () -> Unit,
    // KMK v0.9.0: finishes setup and opens the in-app How to get manga guide
    private val onShowGuide: (() -> Unit)? = null,
) : OnboardingStep {

    override val isComplete: Boolean = true

    @Composable
    override fun Content() {
        val handler = LocalUriHandler.current

        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            // KMK -->
            val showGuide = onShowGuide
            if (showGuide != null) {
                Text(stringResource(KMR.strings.onboarding_guides_new_user_kmk, stringResource(MR.strings.app_name)))
                Button(modifier = Modifier.fillMaxWidth(), onClick = showGuide) {
                    Text(stringResource(KMR.strings.onboarding_show_me_how))
                }
            } else {
                // KMK <--
                Text(stringResource(MR.strings.onboarding_guides_new_user, stringResource(MR.strings.app_name)))
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { handler.openUri(GETTING_STARTED_URL) },
                ) {
                    Text(stringResource(MR.strings.getting_started_guide))
                }
                // KMK -->
            }
            // KMK <--

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )

            Text(stringResource(MR.strings.onboarding_guides_returning_user, stringResource(MR.strings.app_name)))
            Button(
                modifier = Modifier.fillMaxWidth(),
                onClick = onRestoreBackup,
            ) {
                Text(stringResource(MR.strings.pref_restore_backup))
            }
            // KMK -->
            if (onShowGuide != null) {
                Text(
                    stringResource(KMR.strings.onboarding_guides_skip_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            // KMK <--
        }
    }
}

const val GETTING_STARTED_URL = "https://komikku-app.github.io/docs/guides/getting-started"

@PreviewLightDark
@Composable
private fun GuidesStepPreview() {
    TachiyomiPreviewTheme {
        GuidesStep(
            onRestoreBackup = {},
        ).Content()
    }
}
