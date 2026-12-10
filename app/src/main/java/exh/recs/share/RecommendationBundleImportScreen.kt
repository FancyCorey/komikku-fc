package exh.recs.share

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.manga.CachedMangaBookCover
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.extension.model.Extension
import exh.util.EvaluationModeFormatter
import exh.util.rememberEvaluationModeEnabled
import mihon.domain.extension.model.label
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import java.text.SimpleDateFormat
import java.util.Date

@Composable
private fun LoadErrorKey.toLocalString(): String = when (this) {
    is LoadErrorKey.WrongSchema ->
        stringResource(KMR.strings.rec_bundle_load_error_wrong_schema, found)
    is LoadErrorKey.UnsupportedVersion ->
        stringResource(KMR.strings.rec_bundle_load_error_unsupported_version, found)
    LoadErrorKey.TooManyItems ->
        pluralStringResource(KMR.plurals.rec_bundle_load_error_too_many_items, count = RecommendationBundleValidator.MAX_ITEMS, RecommendationBundleValidator.MAX_ITEMS)
    LoadErrorKey.TooManySources ->
        pluralStringResource(KMR.plurals.rec_bundle_load_error_too_many_sources, count = RecommendationBundleValidator.MAX_SOURCES, RecommendationBundleValidator.MAX_SOURCES)
    LoadErrorKey.FileTooLarge ->
        stringResource(KMR.strings.rec_bundle_load_error_file_too_large)
    is LoadErrorKey.MalformedJson ->
        if (detail != null) {
            stringResource(KMR.strings.rec_bundle_load_error_malformed_json, detail)
        } else {
            stringResource(KMR.strings.rec_bundle_load_error_malformed_json_unknown)
        }
}

// KMK -->

class RecommendationBundleImportScreen(
    private val uriString: String,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val screenModel = rememberScreenModel { RecommendationBundleImportScreenModel(uriString, context) }
        val state by screenModel.state.collectAsState()

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(KMR.strings.rec_bundle_import_title),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            when (val s = state) {
                is RecommendationBundleImportScreenModel.State.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(contentPadding),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator()
                            Text(
                                text = stringResource(KMR.strings.rec_bundle_import_loading),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }

                is RecommendationBundleImportScreenModel.State.LoadError -> {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(contentPadding),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = s.error.toLocalString(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(MaterialTheme.padding.medium),
                        )
                    }
                }

                is RecommendationBundleImportScreenModel.State.Preview -> {
                    PreviewContent(
                        state = s,
                        screenModel = screenModel,
                        hideTechnicalNames = rememberEvaluationModeEnabled(),
                        contentPadding = contentPadding,
                    )
                }
            }
        }
    }

    @Composable
    internal fun PreviewContent(
        state: RecommendationBundleImportScreenModel.State.Preview,
        screenModel: RecommendationBundleImportScreenModel,
        hideTechnicalNames: Boolean,
        contentPadding: PaddingValues,
    ) {
        val missingExtensions = state.items.mapNotNull { (_, itemState) ->
            (itemState as? RecommendationImportItemState.MissingSource)?.availableExt
        }
        val ambiguousCandidates = state.items.flatMap { (_, itemState) ->
            (itemState as? RecommendationImportItemState.AmbiguousSource)?.candidates.orEmpty()
        }
        val ambiguousKeys = ambiguousCandidates.mapTo(mutableSetOf()) { it.bundleInstallKey }
        val pendingExtensions = state.pendingRegistrations.values.map { it.extension }
        val candidates = (missingExtensions + ambiguousCandidates + pendingExtensions).distinctBy { it.bundleInstallKey }
        val labels = candidates.associate { ext ->
            ext.bundleInstallKey to if (hideTechnicalNames) {
                EvaluationModeFormatter.sourceLabel(ext.pkgName) to EvaluationModeFormatter.repoLabel(ext.store.name)
            } else {
                ext.name to ext.store.label
            }
        }
        val candidatesByLabel = candidates.groupBy { labels.getValue(it.bundleInstallKey) }
            .mapValues { (_, rows) -> rows.sortedBy { it.bundleInstallKey } }

        Column(modifier = Modifier.fillMaxSize().padding(contentPadding)) {
            LazyColumn(modifier = Modifier.weight(1f)) {
                // Bundle info card
                item(key = "bundle_info") {
                    BundleInfoCard(state.bundle)
                }

                candidates.forEach { ext ->
                    val key = ext.bundleInstallKey
                    item(key = "install_$key") {
                        val label = labels.getValue(key)
                        val (name, repo) = label
                        val sameLabel = candidatesByLabel.getValue(label)
                        val versionLabels = if (hideTechnicalNames || sameLabel.size == 1) {
                            emptyMap()
                        } else {
                            sameLabel.associate { candidate ->
                                candidate.bundleInstallKey to candidate.displayVersion(sameLabel)
                            }
                        }
                        val versionLabel = versionLabels[key]
                        val showVersion = versionLabel != null && versionLabels.values.distinct().size > 1
                        val version = if (showVersion) {
                            stringResource(KMR.strings.rec_bundle_candidate_version, checkNotNull(versionLabel))
                        } else {
                            null
                        }
                        val sameVersionLabel = if (showVersion) {
                            sameLabel.filter { versionLabels[it.bundleInstallKey] == versionLabel }
                        } else {
                            sameLabel
                        }
                        val signer = ext.bundleInstallSigner
                        val discriminator = when {
                            sameVersionLabel.size == 1 -> null
                            hideTechnicalNames || signer == null || sameVersionLabel.count { it.bundleInstallSigner == signer } > 1 -> {
                                val option = sameVersionLabel.indexOfFirst { it.bundleInstallKey == key } + 1
                                stringResource(KMR.strings.rec_bundle_candidate_option, option)
                            }
                            else -> {
                                val otherSigners = sameVersionLabel.mapNotNull { it.bundleInstallSigner }.filter { it != signer }
                                val fingerprint = uniqueSignerPrefix(signer, otherSigners).chunked(4).joinToString(" ")
                                stringResource(KMR.strings.rec_bundle_candidate_signing_key, fingerprint)
                            }
                        }
                        val pending = state.pendingRegistrations[key]
                        InstallExtensionCard(
                            name = name,
                            repo = repo,
                            details = listOfNotNull(version, discriminator),
                            isBusy = state.installingExtensionKey == key,
                            enabled = state.installingExtensionKey == null && !state.isAdding &&
                                (pending != null || !state.hasPendingPackage(ext.pkgName)),
                            failed = state.failedInstallExtensionKey == key,
                            pending = pending,
                            onAction = if (pending != null) {
                                { screenModel.refreshInstalledSource(key) }
                            } else {
                                { screenModel.installMissingExtension(ext) }
                            },
                            labelRes = if (key in ambiguousKeys) {
                                KMR.strings.rec_bundle_ambiguous_source_prompt
                            } else {
                                KMR.strings.rec_bundle_missing_source_prompt
                            },
                        )
                    }
                }

                // Items
                itemsIndexed(
                    items = state.items,
                    key = { idx, entry -> "${idx}_${entry.bundleItem.sourceId}_${entry.bundleItem.url}" },
                ) { idx, entry ->
                    ImportItemRow(
                        entry = entry,
                        isSelected = idx in state.selectedIndices,
                        onToggle = { screenModel.toggleSelection(idx) },
                    )
                }
            }

            // Bottom action bar
            if (state.isAdding) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(MaterialTheme.padding.medium),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            } else if (state.selectableCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            if (state.selectedIndices.size == state.selectableCount) {
                                screenModel.deselectAll()
                            } else {
                                screenModel.selectAll()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (state.selectedIndices.size == state.selectableCount) {
                                stringResource(KMR.strings.action_deselect_all)
                            } else {
                                stringResource(KMR.strings.action_select_all)
                            },
                        )
                    }
                    Button(
                        onClick = screenModel::addSelected,
                        enabled = state.selectedIndices.isNotEmpty() && state.installingExtensionKey == null,
                        modifier = Modifier.weight(2f),
                    ) {
                        Text(
                            stringResource(KMR.strings.rec_bundle_import_add_selected, state.selectedIndices.size),
                        )
                    }
                }
            }
        }

        // Add summary dialog
        state.addSummary?.let { summary ->
            AlertDialog(
                onDismissRequest = screenModel::dismissSummary,
                title = { Text(stringResource(KMR.strings.rec_bundle_import_complete_title)) },
                text = {
                    Text(
                        stringResource(
                            KMR.strings.rec_bundle_import_complete_body,
                            summary.added,
                            summary.alreadyInLibrary,
                            summary.failed,
                        ) + if (summary.categoryFailures > 0) {
                            "\n" + androidx.compose.ui.res.stringResource(
                                eu.kanade.tachiyomi.R.string.kmk_bundle_unsaved_categories,
                                summary.categoryFailures,
                            )
                        } else {
                            ""
                        },
                    )
                },
                confirmButton = {
                    TextButton(onClick = screenModel::dismissSummary) {
                        Text(stringResource(tachiyomi.i18n.MR.strings.action_ok))
                    }
                },
            )
        }
    }

    @Composable
    private fun BundleInfoCard(bundle: RecommendationBundle) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        ) {
            Column(modifier = Modifier.padding(MaterialTheme.padding.medium), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = bundle.title, style = MaterialTheme.typography.titleMedium)
                val dateStr = SimpleDateFormat("yyyy-MM-dd", LocalConfiguration.current.locales[0]).format(Date(bundle.createdAt))
                Text(
                    text = stringResource(
                        KMR.strings.rec_bundle_import_bundle_info,
                        dateStr,
                        pluralStringResource(
                            KMR.plurals.rec_bundle_item_fragment,
                            count = bundle.items.size,
                            bundle.items.size,
                        ),
                        pluralStringResource(
                            KMR.plurals.rec_bundle_source_fragment,
                            count = bundle.requiredSources.size,
                            bundle.requiredSources.size,
                        ),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }

    @Composable
    private fun InstallExtensionCard(
        name: String,
        repo: String,
        details: List<String>,
        isBusy: Boolean,
        enabled: Boolean,
        failed: Boolean,
        pending: RecommendationBundleImportScreenModel.PendingRegistration?,
        onAction: () -> Unit,
        labelRes: StringResource,
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MaterialTheme.padding.medium, vertical = 4.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        ) {
            Row(
                modifier = Modifier.padding(MaterialTheme.padding.medium),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (pending == null) stringResource(labelRes, name) else name,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(text = repo, style = MaterialTheme.typography.bodySmall)
                    details.forEach {
                        Text(text = it, style = MaterialTheme.typography.bodySmall)
                    }
                    if (pending != null) {
                        Text(
                            text = stringResource(
                                if (pending.needsTrust) {
                                    KMR.strings.rec_bundle_source_needs_trust
                                } else {
                                    KMR.strings.rec_bundle_source_awaiting_registration
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                val action = when {
                    isBusy && pending == null -> stringResource(MR.strings.ext_installing)
                    pending != null -> stringResource(MR.strings.action_webview_refresh)
                    failed -> stringResource(MR.strings.action_retry)
                    else -> stringResource(KMR.strings.rec_bundle_install_extension)
                }
                val actionDescription = (listOf(action, name, repo) + details).joinToString(", ")
                val actionModifier = Modifier.semantics { contentDescription = actionDescription }
                if (isBusy) {
                    CircularProgressIndicator(modifier = actionModifier)
                } else {
                    OutlinedButton(onClick = onAction, enabled = enabled, modifier = actionModifier) {
                        Text(text = action, modifier = Modifier.clearAndSetSemantics {})
                    }
                }
            }
        }
    }

    @Composable
    private fun ImportItemRow(
        entry: ImportItemEntry,
        isSelected: Boolean,
        onToggle: () -> Unit,
    ) {
        val selectable = entry.itemState is RecommendationImportItemState.ReadyToAdd ||
            entry.itemState is RecommendationImportItemState.SourceInstalledNeedsResolve

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MaterialTheme.padding.medium, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { if (selectable) onToggle() },
                enabled = selectable,
            )
            CachedMangaBookCover(entry.localManga, modifier = Modifier.width(32.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = entry.bundleItem.title, style = MaterialTheme.typography.bodyMedium)
                entry.bundleItem.author?.let { author ->
                    Text(text = author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            ImportItemStateBadge(entry.itemState)
        }
    }

    @Composable
    private fun ImportItemStateBadge(itemState: RecommendationImportItemState) {
        val label = when (itemState) {
            is RecommendationImportItemState.ReadyToAdd ->
                stringResource(KMR.strings.rec_bundle_import_state_ready)
            is RecommendationImportItemState.AlreadyInLibrary ->
                stringResource(KMR.strings.rec_bundle_import_state_in_library)
            is RecommendationImportItemState.MissingSource ->
                stringResource(KMR.strings.rec_bundle_import_state_missing_source)
            is RecommendationImportItemState.AmbiguousSource ->
                stringResource(KMR.strings.rec_bundle_import_state_ambiguous_source)
            is RecommendationImportItemState.SourceInstalledNeedsResolve ->
                stringResource(KMR.strings.rec_bundle_import_state_resolving)
            is RecommendationImportItemState.NeedsManualMatch ->
                stringResource(KMR.strings.rec_bundle_import_state_needs_match)
            is RecommendationImportItemState.Unsupported ->
                stringResource(KMR.strings.rec_bundle_import_state_unsupported)
            is RecommendationImportItemState.Error ->
                stringResource(KMR.strings.rec_bundle_import_state_error)
        }

        SuggestionChip(
            onClick = {},
            label = { Text(text = label, style = MaterialTheme.typography.labelSmall) },
        )
    }
}

private fun Extension.Available.displayVersion(candidates: List<Extension.Available>): String {
    val name = versionName.ifBlank { versionCode.toString() }
    return if (candidates.any { it.versionName.ifBlank { it.versionCode.toString() } == name && it.versionCode != versionCode }) {
        "$name ($versionCode)"
    } else {
        name
    }
}

private fun uniqueSignerPrefix(signer: String, otherSigners: List<String>): String {
    val length = (8 until signer.length step 4).firstOrNull { length ->
        val prefix = signer.take(length)
        otherSigners.none { it.startsWith(prefix) }
    } ?: signer.length
    return signer.take(length)
}

// KMK <--
