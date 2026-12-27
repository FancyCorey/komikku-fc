package eu.kanade.presentation.browse

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GetApp
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.browse.components.BaseBrowseItem
import eu.kanade.presentation.browse.components.ExtensionIcon
import eu.kanade.presentation.browse.components.extensionsNotLoaded
import eu.kanade.presentation.components.WarningBanner
import eu.kanade.presentation.manga.components.DotSeparatorNoSpaceText
import eu.kanade.presentation.more.settings.screen.browse.ExtensionStoresScreen
import eu.kanade.presentation.util.animateItemFastScroll
import eu.kanade.presentation.util.rememberRequestPackageInstallsPermissionState
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.extension.model.storeCaption
import eu.kanade.tachiyomi.ui.browse.extension.ExtensionUiModel
import eu.kanade.tachiyomi.ui.browse.extension.ExtensionsScreenModel
import eu.kanade.tachiyomi.util.system.LocaleHelper
import eu.kanade.tachiyomi.util.system.launchRequestPackageInstallsPermission
import exh.recs.discovery.NonInstalledSourceSuggestion
import exh.recs.discovery.buildDismissalKey
import exh.recs.evaluation.SourceEvaluationScreen
import exh.recs.sourceprefs.RecommendationSourcePreference
import exh.recs.sourceprefs.RecommendationSourcePreferenceStore
import exh.recs.sourceprefs.SourceNotInterestedMenuItem
import exh.recs.sourceprefs.SourceReactionMenuItems
import exh.recs.sourceprefs.SourceReactions
import exh.recs.sourceprefs.reactionLabel
import exh.util.EvaluationModeFormatter
import exh.util.RecommendationSourcePreferenceUndoState
import exh.util.rememberEvaluationModeEnabled
import kotlinx.collections.immutable.persistentListOf
import mihon.domain.extension.model.ExtensionCatalogueStatus
import mihon.domain.extension.model.ExtensionStore
import mihon.domain.extension.model.KOMIKKU_SIGNATURE
import tachiyomi.domain.taste.model.SourceEvaluationVerdict
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.components.Scroller.STICKY_HEADER_KEY_PREFIX
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.components.material.topSmallPaddingValues
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.icons.FlagEmoji
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.theme.header
import tachiyomi.presentation.core.util.plus
import tachiyomi.presentation.core.util.secondaryItemAlpha
import androidx.compose.ui.res.stringResource as androidStringResource

@Composable
fun ExtensionScreen(
    state: ExtensionsScreenModel.State,
    catalogueStatus: ExtensionCatalogueStatus?,
    contentPadding: PaddingValues,
    searchQuery: String?,
    onLongClickItem: (Extension) -> Unit,
    onClickItemCancel: (Extension) -> Unit,
    onOpenWebView: (Extension.Available) -> Unit,
    onInstallExtension: (Extension.Available) -> Unit,
    onUninstallExtension: (Extension) -> Unit,
    onUpdateExtension: (Extension.Installed) -> Unit,
    onTrustExtension: (Extension.Untrusted) -> Unit,
    onOpenExtension: (Extension.Installed) -> Unit,
    onClickUpdateAll: () -> Unit,
    onRefresh: () -> Unit,
    // KMK -->
    onToggleExtensionSelected: (Extension) -> Unit = {},
    onSelectExtension: (Extension) -> Unit = {},
    onRequestUninstallSelected: () -> Unit = {},
    onRequestExportSelected: () -> Unit = {},
    onExitSelectionMode: () -> Unit = {},
    onReactToSuggestion: (NonInstalledSourceSuggestion, RecommendationSourcePreference) -> Unit = { _, _ -> },
    onNotInterested: (NonInstalledSourceSuggestion) -> Unit = {},
    onReactToExtensionSource: (Extension, Long?, RecommendationSourcePreference) -> Unit = { _, _, _ -> },
    onExtensionSuggestionHidden: (String, Boolean) -> Unit = { _, _ -> },
    // KMK <--
) {
    val navigator = LocalNavigator.currentOrThrow

    PullRefresh(
        refreshing = state.isRefreshing,
        onRefresh = onRefresh,
        enabled = !state.isLoading,
    ) {
        when {
            state.isLoading -> LoadingScreen(Modifier.padding(contentPadding))
            state.isEmpty -> {
                val msg = if (!searchQuery.isNullOrEmpty()) {
                    MR.strings.no_results_found
                } else {
                    MR.strings.empty_screen
                }
                EmptyScreen(
                    msg,
                    modifier = Modifier.padding(contentPadding),
                    actions = persistentListOf(
                        EmptyScreenAction(
                            stringRes = MR.strings.extensionStores,
                            icon = Icons.Outlined.Settings,
                            onClick = { navigator.push(ExtensionStoresScreen()) },
                        ),
                    ),
                )
            }
            else -> {
                ExtensionContent(
                    state = state,
                    catalogueStatus = catalogueStatus,
                    onRefresh = onRefresh,
                    contentPadding = contentPadding,
                    onLongClickItem = onLongClickItem,
                    onClickItemCancel = onClickItemCancel,
                    onOpenWebView = onOpenWebView,
                    onInstallExtension = onInstallExtension,
                    onUninstallExtension = onUninstallExtension,
                    onUpdateExtension = onUpdateExtension,
                    onTrustExtension = onTrustExtension,
                    onOpenExtension = onOpenExtension,
                    onClickUpdateAll = onClickUpdateAll,
                    // KMK -->
                    onToggleExtensionSelected = onToggleExtensionSelected,
                    onSelectExtension = onSelectExtension,
                    onRequestUninstallSelected = onRequestUninstallSelected,
                    onRequestExportSelected = onRequestExportSelected,
                    onExitSelectionMode = onExitSelectionMode,
                    onReactToSuggestion = onReactToSuggestion,
                    onNotInterested = onNotInterested,
                    onReactToExtensionSource = onReactToExtensionSource,
                    onExtensionSuggestionHidden = onExtensionSuggestionHidden,
                    // KMK <--
                )
            }
        }
    }
}

@Composable
private fun ExtensionContent(
    state: ExtensionsScreenModel.State,
    catalogueStatus: ExtensionCatalogueStatus?,
    onRefresh: () -> Unit,
    contentPadding: PaddingValues,
    onLongClickItem: (Extension) -> Unit,
    onClickItemCancel: (Extension) -> Unit,
    onOpenWebView: (Extension.Available) -> Unit,
    onInstallExtension: (Extension.Available) -> Unit,
    onUninstallExtension: (Extension) -> Unit,
    onUpdateExtension: (Extension.Installed) -> Unit,
    onTrustExtension: (Extension.Untrusted) -> Unit,
    onOpenExtension: (Extension.Installed) -> Unit,
    onClickUpdateAll: () -> Unit,
    // KMK -->
    onToggleExtensionSelected: (Extension) -> Unit = {},
    onSelectExtension: (Extension) -> Unit = {},
    onRequestUninstallSelected: () -> Unit = {},
    onRequestExportSelected: () -> Unit = {},
    onExitSelectionMode: () -> Unit = {},
    onReactToSuggestion: (NonInstalledSourceSuggestion, RecommendationSourcePreference) -> Unit = { _, _ -> },
    onNotInterested: (NonInstalledSourceSuggestion) -> Unit = {},
    onReactToExtensionSource: (Extension, Long?, RecommendationSourcePreference) -> Unit = { _, _, _ -> },
    onExtensionSuggestionHidden: (String, Boolean) -> Unit = { _, _ -> },
    // KMK <--
) {
    val context = LocalContext.current
    var trustState by remember { mutableStateOf<Extension.Untrusted?>(null) }
    val installGranted = rememberRequestPackageInstallsPermissionState(initialValue = true)
    // KMK -->
    val navigator = LocalNavigator.current
    val uninstallCount = remember(state.items, state.selectedExtensionKeys) { state.selectedUninstallTargets.size }
    val selectedCount = remember(state.items, state.selectedExtensionKeys) {
        state.items.values.flatten().count { item ->
            (item.extension is Extension.Installed || item.extension is Extension.Untrusted) &&
                "${item.extension.pkgName}_${item.extension.signatureHash}" in state.selectedExtensionKeys
        }
    }
    // KMK <--

    FastScrollLazyColumn(
        contentPadding = contentPadding + topSmallPaddingValues,
    ) {
        // KMK -->
        // Stays at the top while scrolling, so the buttons are always there for what's ticked
        if (state.isExtensionSelectionMode) {
            stickyHeader(key = "${STICKY_HEADER_KEY_PREFIX}extension-selection-controls") {
                Surface(modifier = Modifier.fillMaxWidth()) {
                    FlowRow(
                        modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.extraSmall),
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    ) {
                        Button(
                            onClick = onRequestUninstallSelected,
                            enabled = uninstallCount > 0 && !state.isBulkUninstallingExtensions,
                        ) {
                            Text(stringResource(KMR.strings.extension_uninstall_selected, uninstallCount))
                        }
                        // KMK v0.8.18: manual extension APK export shares this selection
                        OutlinedButton(
                            onClick = onRequestExportSelected,
                            enabled = selectedCount > 0 && !state.isBulkUninstallingExtensions,
                        ) {
                            Text(stringResource(KMR.strings.extension_export_selected_action))
                        }
                        OutlinedButton(
                            onClick = onExitSelectionMode,
                            enabled = !state.isBulkUninstallingExtensions,
                        ) {
                            Text(stringResource(KMR.strings.extension_cancel_selection))
                        }
                    }
                }
            }
        }
        // KMK <--
        if (catalogueStatus == ExtensionCatalogueStatus.FAILED) {
            item(key = "catalogue_load_failed") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(KMR.strings.extension_catalogue_load_failed),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRefresh, enabled = !state.isRefreshing) {
                        Text(stringResource(MR.strings.action_retry))
                    }
                }
            }
        }
        if (!installGranted && state.installer?.requiresSystemPermission == true) {
            item(key = "extension-permissions-warning") {
                WarningBanner(
                    textRes = MR.strings.ext_permission_install_apps_warning,
                    modifier = Modifier.clickable {
                        context.launchRequestPackageInstallsPermission()
                    },
                )
            }
        }

        // KMK -->
        if (state.searchQuery.isNullOrBlank() && !state.isExtensionSelectionMode) {
            // Uninstalls it, like for any other installed extension
            extensionsNotLoaded(state.notLoaded, onUninstall = onLongClickItem)
        }
        val untrustedCount = state.items.values.sumOf { list -> list.count { it.extension is Extension.Untrusted } }
        // KMK <--
        state.items.forEach { (header, items) ->
            if (header == ExtensionUiModel.Header.Resource(KMR.strings.extensions_page_more)) {
                when (catalogueStatus) {
                    null, ExtensionCatalogueStatus.FAILED -> return@forEach
                    ExtensionCatalogueStatus.LOADED -> {
                        item(key = "catalogue_empty") {
                            Text(
                                text = stringResource(KMR.strings.extension_catalogue_empty),
                                modifier = Modifier.padding(MaterialTheme.padding.medium),
                            )
                        }
                        return@forEach
                    }
                    ExtensionCatalogueStatus.NO_ENABLED_STORES -> Unit
                }
            }
            // KMK -->: several untrusted extensions can be reviewed and trusted together
            if (
                untrustedCount >= exh.extension.BulkTrustPolicy.MIN_FOR_REVIEW &&
                header is ExtensionUiModel.Header.Resource &&
                header.textRes == MR.strings.ext_installed
            ) {
                item(key = "extension-bulk-trust") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = MaterialTheme.padding.medium, end = MaterialTheme.padding.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = pluralStringResource(KMR.plurals.ext_bulk_trust_banner, untrustedCount, untrustedCount),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { navigator?.push(exh.extension.BulkTrustReviewScreen()) }) {
                            Text(stringResource(KMR.strings.ext_bulk_trust_review_all))
                        }
                    }
                }
            }
            // KMK <--
            item(
                contentType = "header",
                key = "extensionHeader-${header.hashCode()}",
            ) {
                when (header) {
                    is ExtensionUiModel.Header.Resource -> {
                        val action: @Composable RowScope.() -> Unit =
                            when (header.textRes) {
                                MR.strings.ext_updates_pending -> {
                                    {
                                        Button(onClick = { onClickUpdateAll() }) {
                                            Text(
                                                text = stringResource(MR.strings.ext_update_all),
                                                style = LocalTextStyle.current.copy(
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                ),
                                            )
                                        }
                                    }
                                }
                                // KMK -->
                                // KMK: Keep source suggestions visible alongside refresh actions.
                                KMR.strings.rec_hub_suggested_sources -> if (state.hasSuggestions) {
                                    {
                                        TextButton(
                                            onClick = {
                                                navigator?.push(exh.recs.settings.RecommendationNonInstalledDiscoverySettingsScreen(fromExtensions = true))
                                            },
                                        ) {
                                            Text(stringResource(KMR.strings.extensions_suggested_see_all))
                                        }
                                    }
                                } else {
                                    {}
                                }
                                KMR.strings.extensions_page_more -> {
                                    {
                                        Button(onClick = { navigator?.push(ExtensionStoresScreen()) }) {
                                            Text(
                                                text = stringResource(MR.strings.action_add_repo),
                                                style = LocalTextStyle.current.copy(
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                ),
                                            )
                                        }
                                    }
                                }
                                // KMK <--
                                else -> {
                                    {}
                                }
                            }
                        ExtensionHeader(
                            textRes = header.textRes,
                            modifier = Modifier
                                // KMK -->
                                .padding(end = MaterialTheme.padding.small)
                                // KMK <--
                                .animateItemFastScroll(),
                            action = action,
                        )
                        // KMK v0.9.0 -->: a new reader with no extensions learns why and where to start
                        if (header.textRes == KMR.strings.extensions_page_more && state.items.values.all { it.isEmpty() }) {
                            exh.gettingstarted.NoExtensionsHelp(
                                onOpenGuide = { navigator?.push(exh.gettingstarted.GettingStartedScreen()) },
                                modifier = Modifier.padding(MaterialTheme.padding.medium),
                            )
                        }
                        // KMK <--
                    }
                    is ExtensionUiModel.Header.Text -> {
                        ExtensionHeader(
                            text = header.text,
                            modifier = Modifier.animateItemFastScroll(),
                        )
                    }
                }
            }

            // KMK <--

            items(
                items = items,
                contentType = { "item" },
                key = { item ->
                    when {
                        // KMK: a suggested row repeats its extension further down
                        item.suggestedVerdict != null -> "extension-suggested-${item.extension.pkgName}_${item.extension.signatureHash}"
                        else -> when (item.extension) {
                            is Extension.Untrusted -> "extension-untrusted-${item.hashCode()}"
                            is Extension.Installed -> "extension-installed-${item.hashCode()}"
                            is Extension.Available -> "extension-available-${item.hashCode()}"
                        }
                    }
                },
            ) { item ->
                // KMK -->
                val selectable = state.isExtensionSelectionMode &&
                    (item.extension is Extension.Installed || item.extension is Extension.Untrusted) &&
                    item.installStep.isCompleted()
                val selected = "${item.extension.pkgName}_${item.extension.signatureHash}" in state.selectedExtensionKeys
                // KMK <--
                ExtensionItem(
                    modifier = Modifier.animateItemFastScroll(),
                    item = item,
                    onClickItem = {
                        when (it) {
                            is Extension.Available -> onInstallExtension(it)
                            is Extension.Installed -> onOpenExtension(it)
                            is Extension.Untrusted -> {
                                trustState = it
                            }
                        }
                    },
                    // KMK: press and hold an installed one, then tap others, to uninstall or export them together
                    onLongClickItem = {
                        when {
                            it is Extension.Available -> onLongClickItem(it)
                            state.isExtensionSelectionMode -> if (selectable) onToggleExtensionSelected(it)
                            else -> onSelectExtension(it)
                        }
                    },
                    onClickItemSecondaryAction = {
                        when (it) {
                            is Extension.Available -> onOpenWebView(it)
                            is Extension.Installed -> onOpenExtension(it)
                            else -> {}
                        }
                    },
                    onClickItemCancel = onClickItemCancel,
                    onClickItemAction = {
                        when (it) {
                            is Extension.Available -> onInstallExtension(it)
                            is Extension.Installed -> {
                                if (it.hasUpdate) {
                                    onUpdateExtension(it)
                                } else {
                                    onOpenExtension(it)
                                }
                            }
                            is Extension.Untrusted -> {
                                trustState = it
                            }
                        }
                    },
                    // KMK -->
                    selectionMode = state.isExtensionSelectionMode,
                    selectable = selectable,
                    selected = selected,
                    onToggleSelected = { onToggleExtensionSelected(item.extension) },
                    reaction = item.suggestion?.let { suggestion ->
                        SourceReactions.reactionOf(
                            state.sourceReactions,
                            RecommendationSourcePreferenceStore.availableKey(
                                suggestion.extension.signatureHash,
                                suggestion.extension.pkgName,
                                suggestion.source?.id,
                            ),
                        )
                    },
                    onReact = { reaction -> item.suggestion?.let { onReactToSuggestion(it, reaction) } },
                    onNotInterested = { item.suggestion?.let(onNotInterested) },
                    ratingMenu = if (item.suggestion == null && !selectable && item.extension !is Extension.Untrusted) {
                        {
                            ExtensionCatalogueRatingMenu(
                                item.extension,
                                state.sourceReactions,
                                state.dismissedSuggestions,
                                onReact = { id, reaction -> onReactToExtensionSource(item.extension, id, reaction) },
                                onSetHidden = onExtensionSuggestionHidden,
                            )
                        }
                    } else {
                        null
                    },
                    // KMK <--
                )
            }
            if (
                header == ExtensionUiModel.Header.Resource(KMR.strings.rec_hub_suggested_sources) &&
                state.searchQuery.isNullOrBlank() && !state.nsfwOnly && !state.isExtensionSelectionMode
            ) {
                item(key = "extensions-suggestion-evaluation") {
                    val freshness = state.suggestionFreshness
                    Column(Modifier.padding(horizontal = MaterialTheme.padding.medium)) {
                        if (freshness != null) {
                            Text(
                                text = if (freshness.needsReevaluation) {
                                    stringResource(KMR.strings.source_evaluation_refresh_suggestions_stale)
                                } else {
                                    androidStringResource(R.string.kmk_suggestion_rating_threshold, freshness.changed, freshness.threshold)
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                            TextButton(onClick = { navigator?.push(SourceEvaluationScreen(anchor = "two_checks")) }) {
                                Text(androidStringResource(R.string.kmk_suggestion_evaluate))
                            }
                            if (items.isNotEmpty() || freshness != null) {
                                TextButton(
                                    onClick = {
                                        navigator?.push(SourceEvaluationScreen(anchor = "two_checks", openRefresh = true))
                                    },
                                ) {
                                    Text(androidStringResource(R.string.kmk_suggestion_reevaluate))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (trustState != null) {
        ExtensionTrustDialog(
            onClickConfirm = {
                onTrustExtension(trustState!!)
                trustState = null
            },
            onClickDismiss = {
                onUninstallExtension(trustState!!)
                trustState = null
            },
            onDismissRequest = {
                trustState = null
            },
        )
    }
}

@Composable
private fun ExtensionItem(
    item: ExtensionUiModel.Item,
    onClickItem: (Extension) -> Unit,
    onLongClickItem: (Extension) -> Unit,
    onClickItemCancel: (Extension) -> Unit,
    onClickItemAction: (Extension) -> Unit,
    onClickItemSecondaryAction: (Extension) -> Unit,
    modifier: Modifier = Modifier,
    // KMK -->
    selectionMode: Boolean = false,
    selectable: Boolean = false,
    selected: Boolean = false,
    onToggleSelected: () -> Unit = {},
    /** Set only on a Suggested for you row, which then offers Love, Like, Dislike and Not interested. */
    reaction: RecommendationSourcePreference? = null,
    onReact: (RecommendationSourcePreference) -> Unit = {},
    onNotInterested: () -> Unit = {},
    ratingMenu: (@Composable () -> Unit)? = null,
    // KMK <--
) {
    val (extension, installStep) = item
    // KMK -->
    val effectiveOnClick: (Extension) -> Unit = if (selectionMode && selectable) {
        { onToggleSelected() }
    } else {
        onClickItem
    }
    // KMK <--
    BaseBrowseItem(
        modifier = modifier
            .combinedClickable(
                onClick = { effectiveOnClick(extension) },
                onLongClick = { onLongClickItem(extension) },
            ),
        onClickItem = { effectiveOnClick(extension) },
        onLongClickItem = { onLongClickItem(extension) },
        icon = {
            // KMK -->
            if (selectionMode && selectable) {
                Box(
                    modifier = Modifier.size(40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = { onToggleSelected() },
                    )
                }
            } else {
                // KMK <--
                Box(
                    modifier = Modifier
                        .size(40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val idle = installStep.isCompleted()
                    if (!idle) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(40.dp),
                            strokeWidth = 2.dp,
                        )
                    }

                    val padding by animateDpAsState(
                        targetValue = if (idle) 0.dp else 8.dp,
                        label = "iconPadding",
                    )
                    ExtensionIcon(
                        extension = extension,
                        modifier = Modifier
                            .matchParentSize()
                            .padding(padding),
                    )
                }
                // KMK -->
            }
            // KMK <--
        },
        action = {
            // KMK -->
            if (!selectionMode) {
                // KMK <--
                ExtensionItemActions(
                    extension = extension,
                    installStep = installStep,
                    onClickItemCancel = onClickItemCancel,
                    onClickItemAction = onClickItemAction,
                    onClickItemSecondaryAction = onClickItemSecondaryAction,
                )
                // KMK -->
                if (reaction != null) {
                    SuggestedExtensionMenu(
                        name = if (rememberEvaluationModeEnabled()) {
                            EvaluationModeFormatter.sourceLabel(extension.pkgName)
                        } else {
                            extension.name
                        },
                        reaction = reaction,
                        onReact = onReact,
                        onNotInterested = onNotInterested,
                    )
                } else {
                    ratingMenu?.invoke()
                }
            }
            // KMK <--
        },
    ) {
        ExtensionItemContent(
            extension = extension,
            installStep = installStep,
            modifier = Modifier.weight(1f),
            // KMK -->
            suggestedVerdict = item.suggestedVerdict,
            reaction = reaction,
            // KMK <--
        )
    }
}

@Composable
private fun ExtensionCatalogueRatingMenu(
    extension: Extension,
    reactions: RecommendationSourcePreferenceUndoState,
    dismissed: Set<String>,
    onReact: (Long?, RecommendationSourcePreference) -> Unit,
    onSetHidden: (String, Boolean) -> Unit,
) {
    val maskSourceNames = rememberEvaluationModeEnabled()
    val sources = remember(extension, maskSourceNames) {
        when (extension) {
            is Extension.Installed -> extension.sources.map { Triple(it.id, it.name, it.lang) }
            is Extension.Available -> extension.sources.map { Triple(it.id, it.name, it.lang) }
            is Extension.Untrusted -> emptyList()
        }.distinctBy { it.first }
    }
    var expanded by remember { mutableStateOf(false) }
    var selectedId by remember { mutableStateOf<Long?>(null) }
    Box {
        IconButton(onClick = {
            selectedId = sources.singleOrNull()?.first
            expanded = true
        }) {
            Icon(
                imageVector = Icons.Outlined.MoreVert,
                contentDescription = stringResource(
                    KMR.strings.source_reaction_more_options,
                    if (maskSourceNames) EvaluationModeFormatter.sourceLabel(extension.pkgName) else extension.name,
                ),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            val id = selectedId
            if (id == null && sources.size > 1) {
                sources.forEach { (sourceId, name, language) ->
                    DropdownMenuItem(
                        text = {
                            val label = if (maskSourceNames) EvaluationModeFormatter.sourceLabel(sourceId) else name
                            Text("$label · ${LocaleHelper.getSourceDisplayName(language, LocalContext.current)}")
                        },
                        onClick = { selectedId = sourceId },
                    )
                }
            } else {
                val keys = SourceReactions.availableKeys(extension.signatureHash, extension.pkgName, id)
                // For You can change or clear ratings directly by source ID.
                val reaction = SourceReactions.reactionOf(reactions, keys.last())
                SourceReactionMenuItems(reaction, installed = extension is Extension.Installed) { choice ->
                    expanded = false
                    onReact(id, choice)
                }
                val key = buildDismissalKey(extension.signatureHash, extension.pkgName, id)
                if (key in dismissed) {
                    DropdownMenuItem(
                        text = { Text(androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.kmk_extension_show_in_suggestions)) },
                        onClick = {
                            expanded = false
                            onSetHidden(key, false)
                        },
                    )
                } else {
                    SourceNotInterestedMenuItem {
                        expanded = false
                        onSetHidden(key, true)
                    }
                }
            }
        }
    }
}

// KMK -->
/** The ⋮ menu of a Suggested for you row: Love, Like, Dislike, then Not interested. */
@Composable
private fun SuggestedExtensionMenu(
    name: String,
    reaction: RecommendationSourcePreference,
    onReact: (RecommendationSourcePreference) -> Unit,
    onNotInterested: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.Outlined.MoreVert,
                contentDescription = stringResource(KMR.strings.source_reaction_more_options, name),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            SourceReactionMenuItems(
                reaction = reaction,
                installed = false,
                onReact = {
                    expanded = false
                    onReact(it)
                },
            )
            SourceNotInterestedMenuItem(
                onClick = {
                    expanded = false
                    onNotInterested()
                },
            )
        }
    }
}
// KMK <--

@Composable
private fun ExtensionItemContent(
    extension: Extension,
    installStep: InstallStep,
    modifier: Modifier = Modifier,
    // KMK -->
    suggestedVerdict: SourceEvaluationVerdict? = null,
    reaction: RecommendationSourcePreference? = null,
    // KMK <--
) {
    // KMK --> v0.8.19: evaluation mode name/repo obfuscation
    val evaluationModeEnabled = rememberEvaluationModeEnabled()
    // KMK <--
    Column(
        modifier = modifier.padding(start = MaterialTheme.padding.medium),
    ) {
        Text(
            // KMK -->
            text = if (evaluationModeEnabled) {
                EvaluationModeFormatter.sourceLabel(extension.pkgName)
            } else {
                extension.name
            },
            // KMK <--
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
        )

        // Won't look good but it's not like we can ellipsize overflowing content
        FlowRow(
            modifier = Modifier.secondaryItemAlpha(),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
        ) {
            ProvideTextStyle(value = MaterialTheme.typography.bodySmall) {
                var hasAlreadyShownAnElement by remember { mutableStateOf(false) }
                // KMK -->: why a suggested extension is listed, in the words Find new sources uses
                when (suggestedVerdict) {
                    SourceEvaluationVerdict.STRONG_FIT -> KMR.strings.source_evaluation_verdict_strong_fit
                    SourceEvaluationVerdict.WORTH_TRYING -> KMR.strings.source_evaluation_verdict_worth_trying
                    else -> null
                }?.let {
                    hasAlreadyShownAnElement = true
                    Text(text = stringResource(it), color = MaterialTheme.colorScheme.primary)
                }
                reaction?.let(::reactionLabel)?.let {
                    hasAlreadyShownAnElement = true
                    Text(text = stringResource(it))
                }
                // KMK <--
                // KMK -->
                extension.lang?.let {
                    if (it.isNotEmpty()) {
                        // KMK <--
                        hasAlreadyShownAnElement = true
                        Text(
                            text = /* KMK --> */FlagEmoji.getEmojiLangFlag(it) + " " + /* KMK <-- */
                                LocaleHelper.getSourceDisplayName(it, LocalContext.current),
                        )
                    }
                }

                if (extension.versionName.isNotEmpty()) {
                    if (hasAlreadyShownAnElement) DotSeparatorNoSpaceText()
                    hasAlreadyShownAnElement = true
                    Text(
                        text = extension.versionName,
                    )
                }

                // KMK -->
                val alias = if (evaluationModeEnabled) EvaluationModeFormatter::repoLabel else null
                Text(extension.storeCaption(alias))
                // KMK <--

                val warning = when {
                    extension is Extension.Untrusted -> MR.strings.ext_untrusted
                    extension is Extension.Installed && extension.isObsolete -> MR.strings.ext_obsolete
                    // SY -->
                    extension is Extension.Installed && extension.isRedundant -> SYMR.strings.ext_redundant
                    // SY <--
                    extension.isNsfw -> MR.strings.ext_nsfw_short
                    else -> null
                }
                if (warning != null) {
                    if (hasAlreadyShownAnElement) DotSeparatorNoSpaceText()
                    hasAlreadyShownAnElement = true
                    Text(
                        text = stringResource(warning).uppercase(),
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (extension is Extension.Installed && !extension.isShared) {
                    if (hasAlreadyShownAnElement) DotSeparatorNoSpaceText()
                    Text(
                        text = stringResource(MR.strings.ext_installer_private),
                    )
                }

                if (!installStep.isCompleted()) {
                    DotSeparatorNoSpaceText()
                    Text(
                        text = when (installStep) {
                            InstallStep.Pending -> stringResource(MR.strings.ext_pending)
                            InstallStep.Downloading -> stringResource(MR.strings.ext_downloading)
                            InstallStep.Installing -> stringResource(MR.strings.ext_installing)
                            else -> error("Must not show non-install process text")
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ExtensionItemActions(
    extension: Extension,
    installStep: InstallStep,
    modifier: Modifier = Modifier,
    onClickItemCancel: (Extension) -> Unit = {},
    onClickItemAction: (Extension) -> Unit = {},
    onClickItemSecondaryAction: (Extension) -> Unit = {},
) {
    val isIdle = installStep.isCompleted()

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
    ) {
        when {
            !isIdle -> {
                IconButton(onClick = { onClickItemCancel(extension) }) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(MR.strings.action_cancel),
                    )
                }
            }
            installStep == InstallStep.Error -> {
                IconButton(onClick = { onClickItemAction(extension) }) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(MR.strings.action_retry),
                    )
                }
            }
            installStep == InstallStep.Idle -> {
                when (extension) {
                    is Extension.Installed -> {
                        IconButton(onClick = { onClickItemSecondaryAction(extension) }) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = stringResource(MR.strings.action_settings),
                            )
                        }

                        if (extension.hasUpdate) {
                            IconButton(onClick = { onClickItemAction(extension) }) {
                                Icon(
                                    imageVector = Icons.Outlined.GetApp,
                                    contentDescription = stringResource(MR.strings.ext_update),
                                )
                            }
                        }
                    }
                    is Extension.Untrusted -> {
                        IconButton(onClick = { onClickItemAction(extension) }) {
                            Icon(
                                imageVector = Icons.Outlined.VerifiedUser,
                                contentDescription = stringResource(MR.strings.ext_trust),
                            )
                        }
                    }
                    is Extension.Available -> {
                        if (extension.sources.isNotEmpty()) {
                            IconButton(
                                onClick = { onClickItemSecondaryAction(extension) },
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Public,
                                    contentDescription = stringResource(MR.strings.action_open_in_web_view),
                                )
                            }
                        }

                        IconButton(onClick = { onClickItemAction(extension) }) {
                            Icon(
                                imageVector = Icons.Outlined.GetApp,
                                contentDescription = stringResource(MR.strings.ext_install),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtensionHeader(
    textRes: StringResource,
    modifier: Modifier = Modifier,
    action: @Composable RowScope.() -> Unit = {},
) {
    ExtensionHeader(
        text = stringResource(textRes),
        modifier = modifier,
        action = action,
    )
}

@Composable
private fun ExtensionHeader(
    text: String,
    modifier: Modifier = Modifier,
    action: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier.padding(horizontal = MaterialTheme.padding.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            modifier = Modifier
                .padding(vertical = 8.dp)
                .weight(1f),
            style = MaterialTheme.typography.header,
        )
        action()
    }
}

@Composable
private fun ExtensionTrustDialog(
    onClickConfirm: () -> Unit,
    onClickDismiss: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    AlertDialog(
        title = {
            Text(text = stringResource(MR.strings.untrusted_extension))
        },
        text = {
            Text(text = stringResource(MR.strings.untrusted_extension_message))
        },
        confirmButton = {
            TextButton(onClick = onClickConfirm) {
                Text(text = stringResource(MR.strings.ext_trust))
            }
        },
        dismissButton = {
            TextButton(onClick = onClickDismiss) {
                Text(text = stringResource(MR.strings.ext_uninstall))
            }
        },
        onDismissRequest = onDismissRequest,
    )
}

// KMK -->
@PreviewLightDark
@Composable
private fun ExtensionItemContentPreview() {
    val previewStore = mihon.domain.extension.model.ExtensionStore(
        indexUrl = "",
        name = "Repository",
        badgeLabel = "Repository",
        signingKey = "900000",
        contact = mihon.domain.extension.model.ExtensionStore.Contact(website = "", discord = null),
        isLegacy = false,
        extensionListUrl = null,
    )
    val extAvail = Extension.Available(
        name = "Tachiyomi",
        pkgName = "com.tachiyomi.test",
        versionName = "1.2.3",
        lang = "en",
        versionCode = 1,
        libVersion = 1.0,
        isNsfw = true,
        signatureHash = "900000",
        storeName = "Repository",
        sources = emptyList(),
        apkUrl = "",
        iconUrl = "",
        store = previewStore,
    )
    val extInstalled = Extension.Installed(
        name = "Tachiyomi",
        pkgName = "com.tachiyomi.test",
        versionName = "1.2.3",
        lang = "en",
        versionCode = 1,
        libVersion = 1.0,
        isNsfw = true,
        signatureHash = "900000",
        storeName = "Repository",
        sources = emptyList(),
        store = previewStore,
        pkgFactory = null,
        icon = null,
        hasUpdate = false,
        isObsolete = false,
        isShared = false,
        isRedundant = false,
    )
    val extUntrusted = Extension.Untrusted(
        name = "Tachiyomi",
        pkgName = "com.tachiyomi.test",
        versionName = "1.2.3",
        lang = "en",
        versionCode = 1,
        libVersion = 1.0,
        isNsfw = true,
        signatureHash = "900000",
        storeName = "Repository",
    )
    Column {
        ExtensionItemContent(
            extension = extAvail.copy(
                storeName = "Repository extensions minion multiple languages various sources",
            ),
            installStep = InstallStep.Idle,
        )
        ExtensionItemContent(extension = extAvail, installStep = InstallStep.Installing)
        ExtensionItemContent(extension = extInstalled, installStep = InstallStep.Idle)
        ExtensionItemContent(
            extension = extInstalled.copy(
                isObsolete = true,
            ),
            installStep = InstallStep.Idle,
        )
        ExtensionItemContent(
            extension = extInstalled.copy(
                isRedundant = true,
            ),
            installStep = InstallStep.Idle,
        )
        ExtensionItemContent(extension = extUntrusted, installStep = InstallStep.Idle)
    }
}
// KMK <--
