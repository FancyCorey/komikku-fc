package eu.kanade.tachiyomi.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource

// KMK: Keep navigation usable even when there is no viewer or chapter yet. While loading, this sits under the
// reader menus so they stay usable, and a tap shows or hides them. A failure covers the menus with its choices.
@Composable
internal fun ReaderOpeningOverlay(
    failure: ReaderInitialChapterLoadFailurePolicy.Category?,
    retry: () -> Unit,
    alternate: (() -> Unit)?,
    back: () -> Unit,
    onTap: () -> Unit = {},
) {
    BackHandler(onBack = back)
    val tapSource = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .then(
                if (failure == null) Modifier.clickable(interactionSource = tapSource, indication = null, onClick = onTap) else Modifier,
            )
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        if (failure == null) {
            CircularProgressIndicator()
            Text(
                text = stringResource(MR.strings.loading),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
        } else {
            Text(
                text = stringResource(failure.message),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Button(onClick = retry) { Text(stringResource(MR.strings.action_retry)) }
            if (alternate != null) {
                TextButton(onClick = alternate) { Text(stringResource(KMR.strings.reader_open_alternate)) }
            }
            TextButton(onClick = back) { Text(stringResource(KMR.strings.reader_open_back)) }
        }
    }
}
