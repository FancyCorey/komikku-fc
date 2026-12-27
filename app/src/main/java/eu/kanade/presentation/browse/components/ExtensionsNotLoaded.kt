package eu.kanade.presentation.browse.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.ExtensionNotLoaded
import exh.util.EvaluationModeFormatter
import exh.util.rememberEvaluationModeEnabled
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.theme.header
import tachiyomi.presentation.core.util.secondaryItemAlpha

/** KMK: installed extensions that can't be used, and why. Without this they only looked like they weren't installed. */
fun LazyListScope.extensionsNotLoaded(notLoaded: List<ExtensionNotLoaded>, onUninstall: (Extension) -> Unit) {
    if (notLoaded.isEmpty()) return
    item(key = "extensions-not-loaded", contentType = "header") {
        Text(
            text = stringResource(KMR.strings.ext_not_loaded),
            style = MaterialTheme.typography.header,
            modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium, vertical = 8.dp),
        )
    }
    items(notLoaded, key = { "extension-not-loaded-${it.extension.pkgName}" }, contentType = { "not-loaded" }) { (extension, problem) ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = MaterialTheme.padding.medium,
                    top = MaterialTheme.padding.small,
                    bottom = MaterialTheme.padding.small,
                    end = MaterialTheme.padding.small,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
        ) {
            ExtensionIcon(extension = extension, modifier = Modifier.size(40.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (rememberEvaluationModeEnabled()) {
                        EvaluationModeFormatter.sourceLabel(extension.pkgName)
                    } else {
                        extension.name
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(problem.explanation),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.secondaryItemAlpha(),
                )
            }
            TextButton(onClick = { onUninstall(extension) }) {
                Text(stringResource(MR.strings.ext_uninstall))
            }
        }
    }
}
