package exh.gettingstarted

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import mihon.domain.extension.interactor.GetExtensionStoreCountAsFlow
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK v0.9.0 -->
/** What the reader has done so far on the way to a first manga. */
internal data class GetStartedProgress(val storeAdded: Boolean, val extensionInstalled: Boolean) {
    val done: Int get() = listOf(storeAdded, extensionInstalled).count { it }
}

/** Reads the live progress for [GetStartedCard] from the app. Fails open to "not done" so the card still guides. */
@Composable
internal fun rememberGetStartedProgress(): GetStartedProgress {
    val stores = remember {
        runCatching { Injekt.get<GetExtensionStoreCountAsFlow>()().map { it > 0 } }.getOrElse { flowOf(false) }
    }
    val installed = remember {
        runCatching { Injekt.get<ExtensionManager>().installedExtensionsFlow.map { it.isNotEmpty() } }.getOrElse { flowOf(false) }
    }
    val storeAdded by stores.collectAsState(initial = false)
    val extensionInstalled by installed.collectAsState(initial = false)
    return GetStartedProgress(storeAdded, extensionInstalled)
}

/** The empty library's next steps. Hidden for good with Hide; the library still offers How to get manga afterwards. */
@Composable
internal fun GetStartedCard(
    progress: GetStartedProgress,
    onHide: () -> Unit,
    onOpenStores: () -> Unit,
    onOpenExtensions: () -> Unit,
    onOpenBrowse: () -> Unit,
    onOpenGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        Column(
            Modifier.padding(MaterialTheme.padding.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(KMR.strings.get_started_card_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        pluralStringResource(KMR.plurals.get_started_card_progress, progress.done, progress.done, STEP_COUNT),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onHide) { Text(stringResource(KMR.strings.get_started_card_hide)) }
            }
            val current = when {
                !progress.storeAdded -> 1
                !progress.extensionInstalled -> 2
                else -> 3
            }
            CardStep(1, stringResource(KMR.strings.get_started_step_store), done = progress.storeAdded, current = current == 1) {
                OutlinedButton(onClick = onOpenStores) { Text(stringResource(KMR.strings.getting_started_open_stores)) }
            }
            CardStep(2, stringResource(KMR.strings.get_started_step_extension), done = progress.extensionInstalled, current = current == 2) {
                OutlinedButton(onClick = onOpenExtensions) { Text(stringResource(KMR.strings.getting_started_open_extensions)) }
            }
            CardStep(3, stringResource(KMR.strings.get_started_step_manga), done = false, current = current == 3) {
                OutlinedButton(onClick = onOpenBrowse) { Text(stringResource(KMR.strings.get_started_open_browse)) }
            }
            TextButton(onClick = onOpenGuide, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(KMR.strings.getting_started_title))
            }
        }
    }
}

private const val STEP_COUNT = 3

@Composable
private fun CardStep(number: Int, label: String, done: Boolean, current: Boolean, action: @Composable () -> Unit) {
    val description = stringResource(if (done) KMR.strings.get_started_step_done else KMR.strings.get_started_step_todo, label)
    Row(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
        verticalAlignment = Alignment.Top,
    ) {
        Surface(
            shape = CircleShape,
            color = if (done) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(24.dp).clearAndSetSemantics { },
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (done) {
                    Icon(Icons.Outlined.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(16.dp))
                } else {
                    Text(number.toString(), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { contentDescription = description },
            )
            // Only the next step offers its action, so there is one obvious thing to do.
            if (current) action()
        }
    }
}

/** Whether the reader hid the card, kept across launches. */
@Composable
internal fun rememberGetStartedHidden(): Pair<Boolean, () -> Unit> {
    val preference = remember { Injekt.get<SourcePreferences>().getStartedCardHidden() }
    val hidden by preference.collectAsState()
    return hidden to { preference.set(true) }
}
// KMK <--
