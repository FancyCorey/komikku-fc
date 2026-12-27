package eu.kanade.presentation.manga.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import kotlinx.collections.immutable.ImmutableList
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.ScrollbarLazyColumn
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.secondaryItemAlpha

/** KMK: the chapters the user hid in this manga. It closes by itself once none are left. */
@Composable
fun HiddenChaptersDialog(
    chapters: ImmutableList<Chapter>,
    onDismissRequest: () -> Unit,
    onShow: (List<Chapter>) -> Unit,
) {
    LaunchedEffect(chapters.isEmpty()) {
        if (chapters.isEmpty()) onDismissRequest()
    }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(KMR.strings.chapters_hidden_title)) },
        text = {
            Column {
                Text(stringResource(KMR.strings.chapters_hidden_summary))
                ScrollbarLazyColumn(modifier = Modifier.padding(top = MaterialTheme.padding.small)) {
                    items(chapters, key = { it.id }) { chapter ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onShow(listOf(chapter)) }
                                .padding(vertical = MaterialTheme.padding.small),
                        ) {
                            Text(chapter.name, style = MaterialTheme.typography.bodyLarge)
                            chapter.scanlator?.takeIf { it.isNotBlank() }?.let {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.secondaryItemAlpha(),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) { Text(stringResource(MR.strings.action_close)) }
        },
        dismissButton = {
            TextButton(onClick = { onShow(chapters) }) {
                Text(stringResource(KMR.strings.chapters_hidden_show_all))
            }
        },
    )
}
