package eu.kanade.tachiyomi.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource

// KMK: Keep navigation usable even when there is no viewer or chapter yet.
@Composable
internal fun ReaderOpeningOverlay(
    failure: ReaderInitialChapterLoadFailurePolicy.Category?,
    retry: () -> Unit,
    alternate: (() -> Unit)?,
    back: () -> Unit,
) {
    BackHandler(onBack = back)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        if (failure == null) {
            CircularProgressIndicator()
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
        }
        TextButton(onClick = back) { Text(stringResource(KMR.strings.reader_open_back)) }
    }
}
