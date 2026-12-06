package exh.extension

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.browse.components.ExtensionIcon
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import kotlinx.coroutines.launch
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK -->

/**
 * Reviews every untrusted extension on one page. The Trust button is the last item in the list, so it is reached only
 * after scrolling past every extension, and it trusts only what was shown here.
 */
class BulkTrustReviewScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val extensionManager = remember { Injekt.get<ExtensionManager>() }
        val current by extensionManager.untrustedExtensionsFlow.collectAsState()
        val scope = rememberCoroutineScope()

        var reviewed by remember { mutableStateOf(current) }
        var ticked by remember { mutableStateOf(current.mapTo(mutableSetOf(), BulkTrustPolicy::identity).toSet()) }
        var listChanged by remember { mutableStateOf(false) }
        var trusting by remember { mutableStateOf(false) }
        val commonKey = remember(reviewed) { BulkTrustPolicy.commonKey(reviewed) }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = pluralStringResource(KMR.plurals.ext_bulk_trust_title, reviewed.size, reviewed.size),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            LazyColumn(contentPadding = contentPadding) {
                item(key = "intro") {
                    Text(
                        text = stringResource(KMR.strings.ext_bulk_trust_intro),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(MaterialTheme.padding.medium),
                    )
                    HorizontalDivider()
                }
                items(reviewed, key = BulkTrustPolicy::identity) { extension ->
                    val id = BulkTrustPolicy.identity(extension)
                    BulkTrustRow(
                        extension = extension,
                        checked = id in ticked,
                        differentKey = commonKey != null && extension.signatureHash != commonKey,
                        onCheckedChange = { ticked = if (it) ticked + id else ticked - id },
                    )
                }
                item(key = "confirm") {
                    HorizontalDivider()
                    Column(
                        modifier = Modifier.padding(MaterialTheme.padding.medium),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    ) {
                        if (listChanged) {
                            Text(
                                text = stringResource(KMR.strings.ext_bulk_trust_list_changed),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Button(
                            onClick = {
                                val decision = BulkTrustPolicy.decide(reviewed, ticked, current)
                                if (decision.listChanged) {
                                    // Show the list as it is now: earlier choices stay, new or changed entries start ticked
                                    val shownBefore = reviewed.mapTo(mutableSetOf(), BulkTrustPolicy::identity)
                                    val ids = current.map(BulkTrustPolicy::identity)
                                    ticked = ids.filter { it in ticked || it !in shownBefore }.toSet()
                                    reviewed = current
                                    listChanged = true
                                } else {
                                    trusting = true
                                    scope.launch {
                                        decision.toTrust.forEach { extensionManager.trust(it) }
                                        navigator.pop()
                                    }
                                }
                            },
                            enabled = ticked.isNotEmpty() && !trusting,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                if (ticked.isEmpty()) {
                                    stringResource(KMR.strings.ext_bulk_trust_nothing_selected)
                                } else {
                                    pluralStringResource(KMR.plurals.ext_bulk_trust_confirm, ticked.size, ticked.size)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BulkTrustRow(
    extension: Extension.Untrusted,
    checked: Boolean,
    differentKey: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        ExtensionIcon(extension = extension, modifier = Modifier.size(40.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = buildString {
                    append(extension.name)
                    append("  ")
                    append(extension.versionName)
                    if (extension.isNsfw) append(" · 18+")
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = extension.pkgName,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(KMR.strings.ext_bulk_trust_signing_key, BulkTrustPolicy.shortKey(extension.signatureHash)),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (differentKey) {
                Text(
                    text = stringResource(KMR.strings.ext_bulk_trust_different_key),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

// KMK <--
