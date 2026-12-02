package exh.gettingstarted

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.more.settings.screen.browse.ExtensionStoresScreen
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.rememberRequestPackageInstallsPermissionState
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.util.system.launchRequestPackageInstallsPermission
import eu.kanade.tachiyomi.util.system.openInBrowser
import kotlinx.coroutines.launch
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

// KMK v0.9.0 -->
/** Komikku's own pages; Komikku FC links no extension or store. */
internal const val LOCAL_SOURCE_GUIDE_URL = "https://komikku-app.github.io/docs/guides/local-source/"
internal const val EXTENSIONS_FAQ_URL = "https://komikku-app.github.io/docs/faq/browse/extensions"

/**
 * How a new reader gets manga: Komikku FC hosts nothing, so it explains extension stores, installing an extension and the
 * local folder, with a button for each step. Works offline; only the deeper guides open Komikku's website.
 */
class GettingStartedScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val installGranted = rememberRequestPackageInstallsPermissionState(initialValue = true)
        GettingStartedContent(
            installGranted = installGranted,
            onBack = navigator::pop,
            onOpenStores = { navigator.push(ExtensionStoresScreen()) },
            onAllowInstalls = { context.launchRequestPackageInstallsPermission() },
            onOpenExtensions = {
                scope.launch {
                    navigator.popUntilRoot()
                    HomeScreen.openTab(HomeScreen.Tab.Browse(toExtensions = true))
                }
            },
            onOpenUrl = { context.openInBrowser(it) },
        )
    }
}

@Composable
internal fun GettingStartedContent(
    installGranted: Boolean,
    onBack: () -> Unit,
    onOpenStores: () -> Unit,
    onAllowInstalls: () -> Unit,
    onOpenExtensions: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = stringResource(KMR.strings.getting_started_title),
                navigateUp = onBack,
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
            ) {
                Text(
                    stringResource(KMR.strings.getting_started_intro),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                GuideCard(stringResource(KMR.strings.getting_started_extensions_heading)) {
                    GuideStep(1, stringResource(KMR.strings.getting_started_step_store)) {
                        StoreWarning()
                        OutlinedButton(onClick = onOpenStores) { Text(stringResource(KMR.strings.getting_started_open_stores)) }
                    }
                    GuideStep(2, stringResource(KMR.strings.getting_started_step_install)) {
                        if (!installGranted) {
                            Text(
                                stringResource(KMR.strings.getting_started_install_permission),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(onClick = onAllowInstalls) { Text(stringResource(KMR.strings.getting_started_allow_installs)) }
                        }
                        OutlinedButton(onClick = onOpenExtensions) { Text(stringResource(KMR.strings.getting_started_open_extensions)) }
                    }
                    GuideStep(3, stringResource(KMR.strings.getting_started_step_read))
                }
                GuideCard(stringResource(KMR.strings.getting_started_local_heading)) {
                    Text(
                        stringResource(KMR.strings.getting_started_local_body),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    ExternalLink(stringResource(KMR.strings.getting_started_local_guide)) { onOpenUrl(LOCAL_SOURCE_GUIDE_URL) }
                }
                ExternalLink(stringResource(KMR.strings.getting_started_more_help)) { onOpenUrl(EXTENSIONS_FAQ_URL) }
            }
        }
    }
}

@Composable
private fun GuideCard(title: String, content: @Composable () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(MaterialTheme.padding.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            content()
        }
    }
}

@Composable
private fun GuideStep(number: Int, text: String, actions: @Composable () -> Unit = {}) {
    Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(28.dp)) {
            androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                Text(
                    number.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            actions()
        }
    }
}

@Composable
private fun StoreWarning() {
    // A caution, not an error: neutral tint so it reads as advice (red is kept for failures)
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
        Row(
            Modifier.padding(MaterialTheme.padding.small),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                stringResource(KMR.strings.getting_started_store_warning),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ExternalLink(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Text(label)
        Icon(
            Icons.AutoMirrored.Outlined.OpenInNew,
            contentDescription = null,
            modifier = Modifier.padding(start = MaterialTheme.padding.extraSmall).size(16.dp),
        )
    }
}
// KMK <--
