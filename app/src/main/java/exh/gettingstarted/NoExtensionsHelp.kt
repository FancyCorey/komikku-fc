package exh.gettingstarted

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

// KMK v0.9.0 -->
/** Shown under Browse → Extensions while nothing is installed or offered yet. */
@Composable
internal fun NoExtensionsHelp(onOpenGuide: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(MaterialTheme.padding.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            Text(stringResource(KMR.strings.extensions_empty_help), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onOpenGuide) { Text(stringResource(KMR.strings.getting_started_title)) }
        }
    }
}
// KMK <--
