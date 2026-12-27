package eu.kanade.tachiyomi.ui.browse.extension

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import dev.icerock.moko.resources.StringResource
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.extension.interactor.GetExtensionsByType
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.SEARCH_DEBOUNCE_MILLIS
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.ExtensionNotLoaded
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.extension.util.ExtensionApkExporter
import eu.kanade.tachiyomi.source.getHomeUrlOrNull
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.library.debounceAfterFirst
import eu.kanade.tachiyomi.util.export.SafArtifactOutcome
import eu.kanade.tachiyomi.util.export.SafExportCoordinator
import eu.kanade.tachiyomi.util.system.LocaleHelper
import eu.kanade.tachiyomi.util.system.toast
import exh.recs.KmkRecsReleaseNotes
import exh.recs.SuggestedExtensions
import exh.recs.discovery.GetNonInstalledSourceSuggestions
import exh.recs.discovery.NonInstalledSourceSuggestion
import exh.recs.discovery.NonInstalledSourceSuggestionStore
import exh.recs.evaluation.SuggestionFreshnessPolicy
import exh.recs.sourceprefs.RecommendationSourcePreference
import exh.recs.sourceprefs.SourceReactions
import exh.util.NonUndoableEventType
import exh.util.PackageOperationKind
import exh.util.RecommendationSourcePreferenceUndoState
import exh.util.recordPackageOperationReceipt
import exh.util.recordUserInitiatedInstall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.model.SourceEvaluationVerdict
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import tachiyomi.core.common.i18n.pluralStringResource as contextPluralStringResource
import tachiyomi.core.common.i18n.stringResource as contextStringResource

class ExtensionsScreenModel(
    private val preferences: SourcePreferences = Injekt.get(),
    basePreferences: BasePreferences = Injekt.get(),
    private val extensionManager: ExtensionManager = Injekt.get(),
    private val getExtensions: GetExtensionsByType = Injekt.get(),
    // KMK Confirmed Blocker Remediation Corrective Completion Plan V2 2026-07-29: every background
    // operation in this class previously used the top-level launchIO {} extension, which is hardcoded
    // to the real Dispatchers.IO with no way for a test to redirect it (unlike Dispatchers.Main, which
    // kotlinx-coroutines-test can swap via Dispatchers.setMain()). Injecting the dispatcher here --
    // defaulting to the exact same Dispatchers.IO in production -- lets tests substitute a deterministic
    // TestDispatcher while every real caller keeps identical behavior.
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    // KMK -->: the same suggestions Recommendation settings lists; absent where they aren't set up, such as in tests
    private val getSuggestions: GetNonInstalledSourceSuggestions? =
        runCatching { Injekt.get<GetNonInstalledSourceSuggestions>() }.getOrNull(),
    // KMK <--
) : StateScreenModel<ExtensionsScreenModel.State>(State()) {

    private val currentDownloads = MutableStateFlow<Map<String, InstallStep>>(hashMapOf())
    internal val catalogueStatus get() = extensionManager.catalogueStatus

    // KMK: Love, Like and Dislike, saved the same way as on Suggested for you
    private val sourceReactions = SourceReactions(preferences)

    // screenModelScope-owned, not Composable-`remember`-owned -- the bulk extension export route
    // (previously its own ad hoc `bulkExportCleanupUri`/`bulkExportCleanupKind` `remember` state in
    // ExtensionsTab.kt) now shares the same lifecycle-safe coordinator/dialog every other export route
    // in the app uses.
    // Keep successful-artifact cleanup isolated to debug fixture builds; release exports remain
    // non-removable through the app after a verified successful write.
    internal var selectedExtensionsForExport: List<Extension.Installed> = emptyList()
    val bulkExportCoordinator = SafExportCoordinator(allowSuccessfulRemoval = BuildConfig.DEBUG)

    /**
     * [selected] is captured at confirmation before the picker opens and kept on this model until
     * the result arrives. [operationId] must come from a prior successful
     * [SafExportCoordinator.beginOperation] call made by the caller before the picker was launched.
     * Returns `false` if [operationId] could not be registered so the caller can fall back to a
     * truthful cleanup path for [uri] instead of silently discarding it.
     */
    fun exportSelectedExtensions(context: Context, operationId: String, uri: Uri, selected: List<Extension.Installed>): Boolean {
        if (!bulkExportCoordinator.registerUri(operationId, uri)) return false
        screenModelScope.launch {
            try {
                bulkExportCoordinator.performWrite(operationId) {
                    if (selected.isEmpty()) {
                        SafArtifactOutcome.PARTIAL_OR_EMPTY
                    } else {
                        val result = ExtensionApkExporter.exportMultiple(
                            context = context,
                            extensions = selected,
                            destUri = uri,
                            appVersion = eu.kanade.tachiyomi.BuildConfig.VERSION_NAME,
                            kmkVersion = KmkRecsReleaseNotes.VERSION_NAME,
                        )
                        val outcome = result.fold(
                            onSuccess = { summary ->
                                if (summary.exportedCount > 0) SafArtifactOutcome.SUCCESS else SafArtifactOutcome.PARTIAL_OR_EMPTY
                            },
                            onFailure = { SafArtifactOutcome.FAILED },
                        )
                        withUIContext {
                            result.fold(
                                onSuccess = { summary ->
                                    val message = if (summary.skippedPkgNames.isEmpty()) {
                                        context.contextPluralStringResource(KMR.plurals.extension_export_multi_success, count = summary.exportedCount, summary.exportedCount)
                                    } else {
                                        context.contextStringResource(
                                            KMR.strings.extension_export_multi_partial,
                                            context.contextPluralStringResource(
                                                KMR.plurals.extension_export_exported_extension_fragment,
                                                count = summary.exportedCount,
                                                summary.exportedCount,
                                            ),
                                            context.contextPluralStringResource(
                                                KMR.plurals.extension_export_missing_file_fragment,
                                                count = summary.skippedPkgNames.size,
                                                summary.skippedPkgNames.size,
                                            ),
                                        )
                                    }
                                    context.toast(message)
                                },
                                onFailure = { context.toast(context.contextStringResource(KMR.strings.extension_export_failed)) },
                            )
                        }
                        outcome
                    }
                }
            } finally {
                exitExtensionSelectionMode()
            }
        }
        return true
    }

    init {
        runCatching { Injekt.get<GetMangaTaste>() }.getOrNull()?.let { getMangaTaste ->
            combine(
                getMangaTaste.subscribeAll().map { it.size }.distinctUntilChanged(),
                SuggestionFreshnessPolicy.observeBaseline(preferences),
            ) { ratedNow, baseline ->
                baseline?.let {
                    SuggestionFreshness(
                        threshold = SuggestionFreshnessPolicy.threshold(it),
                        needsReevaluation = SuggestionFreshnessPolicy.needsReevaluation(ratedNow, it),
                        changed = SuggestionFreshnessPolicy.changeCount(ratedNow, it),
                    )
                }
            }
                .catch { emit(null) }
                .onEach { freshness -> mutableState.update { it.copy(suggestionFreshness = freshness) } }
                .launchIn(screenModelScope)
        }

        val context = Injekt.get<Application>()
        val extensionMapper: (Map<String, InstallStep>) -> ((Extension) -> ExtensionUiModel.Item) = { map ->
            {
                ExtensionUiModel.Item(
                    it,
                    map[
                        it.pkgName +
                            // KMK -->
                            "_${it.signatureHash}",
                        // KMK <--
                    ] ?: InstallStep.Idle,
                )
            }
        }

        screenModelScope.launch(ioDispatcher) {
            combine(
                state.map { it.searchQuery }
                    .distinctUntilChanged()
                    .debounceAfterFirst(SEARCH_DEBOUNCE_MILLIS)
                    .map { searchQueryPredicate(it ?: "") },
                // KMK -->
                state.map { it.nsfwOnly }
                    .distinctUntilChanged()
                    .debounceAfterFirst(SEARCH_DEBOUNCE_MILLIS),
                // KMK <--
                // KMK -->
                combine(currentDownloads, suggestions()) { downloads, suggestions -> downloads to suggestions },
                // KMK <--
                getExtensions.subscribe(),
            ) { predicate, nsfwOnly, (downloads, suggestions), (_updates, _installed, _available, _untrusted) ->
                // KMK: Distinguish an empty suggestion list from a stale one.
                buildMap<ExtensionUiModel.Header, List<ExtensionUiModel.Item>> {
                    val updates = _updates.filter(predicate).map(extensionMapper(downloads))
                        // KMK -->
                        .filter { !nsfwOnly || it.extension.isNsfw }
                    // KMK <--
                    if (updates.isNotEmpty()) {
                        put(ExtensionUiModel.Header.Resource(MR.strings.ext_updates_pending), updates)
                    }

                    // KMK -->: extensions Find new sources rated well, kept out of a search or the NSFW-only filter
                    if (state.value.searchQuery.isNullOrBlank() && !nsfwOnly) {
                        val suggested = SuggestedExtensions.pick(_available, suggestions)
                            .map { pick ->
                                extensionMapper(downloads)(pick.row).copy(suggestedVerdict = pick.verdict, suggestion = pick.suggestion)
                            }
                        if (_available.isNotEmpty()) {
                            put(ExtensionUiModel.Header.Resource(KMR.strings.rec_hub_suggested_sources), suggested)
                        }
                    }
                    // KMK <--

                    val installed = _installed.filter(predicate).map(extensionMapper(downloads))
                        // KMK -->
                        .filter { !nsfwOnly || it.extension.isNsfw }
                    // KMK <--
                    val untrusted = _untrusted.filter(predicate).map(extensionMapper(downloads))
                        // KMK -->
                        .filter { !nsfwOnly || it.extension.isNsfw }
                    // KMK <--
                    if (installed.isNotEmpty() || untrusted.isNotEmpty()) {
                        put(ExtensionUiModel.Header.Resource(MR.strings.ext_installed), installed + untrusted)
                    }

                    val languagesWithExtensions = _available
                        .filter(predicate)
                        // KMK -->
                        .filter { !nsfwOnly || it.isNsfw }
                        // KMK <--
                        .groupBy { it.lang }
                        .toSortedMap(LocaleHelper.comparator)
                        .map { (lang, exts) ->
                            ExtensionUiModel.Header.Text(LocaleHelper.getSourceDisplayName(lang, context)) to
                                exts.map(extensionMapper(downloads))
                        }
                    if (languagesWithExtensions.isNotEmpty()) {
                        putAll(languagesWithExtensions)
                    }

                    // KMK -->
                    // Show "More..." header if no available extensions
                    if (_available.isEmpty()) {
                        put(ExtensionUiModel.Header.Resource(KMR.strings.extensions_page_more), emptyList())
                    }
                    // KMK <--
                } to suggestions.any(SuggestedExtensions::isEligible)
            }
                .collectLatest { (items, hasSuggestions) ->
                    mutableState.update { state ->
                        state.copy(
                            isLoading = false,
                            hasSuggestions = hasSuggestions,
                            items = items,
                        )
                    }
                }
        }

        findAvailableExtensions()

        // KMK -->
        extensionManager.notLoadedExtensionsFlow
            .onEach { found ->
                val sorted = found.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.extension.name })
                mutableState.update { it.copy(notLoaded = sorted) }
            }
            .launchIn(screenModelScope)
        combine(
            preferences.lovedRecommendationSourceKeys().changes(),
            preferences.likedRecommendationSourceKeys().changes(),
            preferences.dislikedRecommendationSourceKeys().changes(),
        ) { _, _, _ -> sourceReactions.current() }
            .onEach { reactions -> mutableState.update { it.copy(sourceReactions = reactions) } }
            .launchIn(screenModelScope)
        preferences.dismissedNonInstalledRecommendationSources().changes()
            .onEach { raw ->
                val dismissed = NonInstalledSourceSuggestionStore.parse(raw)
                mutableState.update { it.copy(dismissedSuggestions = dismissed) }
            }
            .launchIn(screenModelScope)
        // KMK <--

        preferences.extensionUpdatesCount.changes()
            .onEach { mutableState.update { state -> state.copy(updates = it) } }
            .launchIn(screenModelScope)

        basePreferences.extensionInstaller.changes()
            .onEach { mutableState.update { state -> state.copy(installer = it) } }
            .launchIn(screenModelScope)
    }

    fun searchQueryPredicate(query: String): (Extension) -> Boolean {
        val subqueries = query.split(",")
            .map { it.trim() }
            .filterNot { it.isBlank() }

        if (subqueries.isEmpty()) return { true }

        return { extension ->
            subqueries.any { subquery ->
                if (extension.name.contains(subquery, ignoreCase = true)) return@any true

                when (extension) {
                    is Extension.Installed -> extension.sources.any { source ->
                        source.name.contains(subquery, ignoreCase = true) ||
                            // KMK -->
                            // An extension that fails to give its URL would crash the app
                            (source as? HttpSource)?.getHomeUrlOrNull()
                                ?.contains(subquery, ignoreCase = true) == true ||
                            // KMK <--
                            source.id == subquery.toLongOrNull()
                    }

                    is Extension.Available -> extension.sources.any {
                        it.name.contains(subquery, ignoreCase = true) ||
                            it.baseUrl.contains(subquery, ignoreCase = true) ||
                            it.id == subquery.toLongOrNull()
                    }

                    else -> false
                }
            }
        }
    }

    fun search(query: String?) {
        mutableState.update {
            it.copy(searchQuery = query)
        }
    }

    fun updateAllExtensions() {
        screenModelScope.launch(ioDispatcher) {
            state.value.items.values.flatten()
                .map { it.extension }
                .filterIsInstance<Extension.Installed>()
                .filter { it.hasUpdate }
                .forEach(::updateExtension)
        }
    }

    fun installExtension(extension: Extension.Available) {
        screenModelScope.launch(ioDispatcher) {
            // KMK Confirmed Blocker Remediation Corrective Completion Plan V2 2026-07-29: one shared id
            // for both the visibility-only NonUndoableEvent and the private PackageOperationReceipt --
            // EvaluationModeActionHistoryScreen correlates the two by this id to decide whether a
            // follow-up action can be offered for this row.
            val receiptId = exh.util.NonUndoableEvent.newId()
            extensionManager.installExtension(extension)
                .recordUserInitiatedInstall(id = receiptId) { preferences.evaluationMode().get() }
                .recordPackageOperationReceipt(
                    kind = PackageOperationKind.INSTALL,
                    packageName = extension.pkgName,
                    signatureHash = extension.signatureHash,
                    versionCode = extension.versionCode,
                    artifactUri = extension.apkUrl,
                    id = receiptId,
                ) { preferences.evaluationMode().get() }
                .collectToInstallUpdate(extension)
        }
    }

    // KMK Confirmed Blocker Remediation Corrective Completion Plan V2 2026-07-29: previously reused
    // recordUserInitiatedInstall()'s default EXTENSION_INSTALLED event type unmodified, so every
    // update from this screen was misrecorded in Action History as a fresh install rather than an
    // update. Now passes EXTENSION_UPDATED explicitly.
    fun updateExtension(extension: Extension.Installed) {
        screenModelScope.launch(ioDispatcher) {
            val availableExt = extensionManager.getAvailableExtension(extension)
            val receiptId = exh.util.NonUndoableEvent.newId()
            extensionManager.updateExtension(extension)
                .recordUserInitiatedInstall(eventType = NonUndoableEventType.EXTENSION_UPDATED, id = receiptId) {
                    preferences.evaluationMode().get()
                }
                .recordPackageOperationReceipt(
                    kind = PackageOperationKind.UPDATE,
                    packageName = extension.pkgName,
                    signatureHash = availableExt?.signatureHash ?: extension.signatureHash,
                    versionCode = availableExt?.versionCode,
                    artifactUri = availableExt?.apkUrl,
                    id = receiptId,
                ) { preferences.evaluationMode().get() }
                .collectToInstallUpdate(extension)
        }
    }

    fun cancelInstallUpdateExtension(extension: Extension) {
        extensionManager.cancelInstallUpdateExtension(extension)
        removeDownloadState(extension)
    }

    private fun addDownloadState(extension: Extension, installStep: InstallStep) {
        currentDownloads.update {
            it + Pair(
                extension.pkgName +
                    // KMK -->
                    "_${extension.signatureHash}",
                // KMK <--
                installStep,
            )
        }
    }

    private fun removeDownloadState(extension: Extension) {
        currentDownloads.update {
            it - (
                extension.pkgName +
                    // KMK -->
                    "_${extension.signatureHash}"
                // KMK <--
                )
        }
    }

    private suspend fun Flow<InstallStep>.collectToInstallUpdate(extension: Extension) =
        this
            .onEach { installStep -> addDownloadState(extension, installStep) }
            .takeWhile { installStep -> installStep != InstallStep.Installed }
            .onCompletion { removeDownloadState(extension) }
            .collect()

    // KMK Confirmed Blocker Remediation Corrective Pass 2026-07-29: previously called
    // extensionManager.uninstallExtension() (fire-and-forget, no completion signal -- see
    // ExtensionManager.uninstallExtension()'s own doc) and recorded nothing at all. This is the
    // main Browse > Extensions uninstall path, distinct from SourceEvaluationScreenModel's
    // runtime-health uninstall which already used exh.util.verifyAndRecordUninstall -- that fix
    // never covered this call site. Reuses the same verified-removal-before-recording contract.
    fun uninstallExtension(extension: Extension) {
        extensionManager.uninstallExtension(extension)
        screenModelScope.launch(ioDispatcher) {
            exh.util.verifyAndRecordUninstall(
                installedPackageNames = extensionManager.installedExtensionsFlow.map { installed -> installed.map { it.pkgName } },
                pkgName = extension.pkgName,
                isEvaluationModeEnabled = { preferences.evaluationMode().get() },
                // KMK Confirmed Blocker Remediation Corrective Completion Plan V2 2026-07-29: signature/
                // version recorded so a later reinstall follow-up can confirm the currently-available
                // catalogue entry (resolved live, not stored here) still matches what was uninstalled.
                signatureHash = extension.signatureHash,
                versionCode = extension.versionCode,
            )
        }
    }

    fun findAvailableExtensions() {
        screenModelScope.launch {
            if (mutableState.getAndUpdate { it.copy(isRefreshing = true) }.isRefreshing) return@launch

            try {
                withContext(ioDispatcher) { extensionManager.findAvailableExtensions() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "Extension catalogue refresh failed" }
            } finally {
                mutableState.update { it.copy(isRefreshing = false) }
            }
        }
    }

    fun trustExtension(extension: Extension.Untrusted) {
        screenModelScope.launch {
            extensionManager.trust(extension)
        }
    }

    // KMK -->
    fun toggleNsfwOnly() {
        mutableState.update {
            it.copy(nsfwOnly = !it.nsfwOnly)
        }
    }

    // KMK -->
    fun reactionTo(suggestion: NonInstalledSourceSuggestion): RecommendationSourcePreference =
        SourceReactions.reactionOf(state.value.sourceReactions, suggestionKeys(suggestion).first())

    /**
     * Sets the reader's reaction to a suggested extension, the same way Suggested for you does. Returns how to undo it,
     * or null when nothing changed.
     */
    fun react(suggestion: NonInstalledSourceSuggestion, reaction: RecommendationSourcePreference): (() -> Unit)? =
        react(suggestion.extension, suggestion.source?.id, reaction)

    fun react(extension: Extension, sourceId: Long?, reaction: RecommendationSourcePreference): (() -> Unit)? {
        val previous = sourceReactions.current()
        val keys = SourceReactions.availableKeys(extension.signatureHash, extension.pkgName, sourceId)
        if (!sourceReactions.set(keys, reaction)) return null
        return { sourceReactions.write(previous) }
    }

    /** A dismissal affects the suggestion list, so the same entry remains available in the catalogue. */
    fun notInterested(suggestion: NonInstalledSourceSuggestion): () -> Unit =
        setSuggestionHidden(suggestion.dismissalKey, true)

    fun setSuggestionHidden(key: String, hidden: Boolean): () -> Unit {
        val pref = preferences.dismissedNonInstalledRecommendationSources()
        val previous = pref.get()
        val dismissed = NonInstalledSourceSuggestionStore.parse(previous)
        pref.set(NonInstalledSourceSuggestionStore.serialize(if (hidden) dismissed + key else dismissed - key))
        return { pref.set(previous) }
    }

    private fun suggestionKeys(suggestion: NonInstalledSourceSuggestion) = SourceReactions.availableKeys(
        suggestion.extension.signatureHash,
        suggestion.extension.pkgName,
        suggestion.source?.id,
    )

    /** Uninstalled extensions suggested for the reader's taste; empty when unavailable. */
    private fun suggestions(): Flow<List<NonInstalledSourceSuggestion>> =
        (getSuggestions?.subscribe() ?: flowOf(emptyList())).catch { emit(emptyList()) }
    // KMK <--

    fun enterExtensionSelectionMode() {
        mutableState.update { it.copy(isExtensionSelectionMode = true) }
    }

    /** Press and hold: starts selecting, with [extension] already ticked. */
    fun startSelectingWith(extension: Extension) {
        enterExtensionSelectionMode()
        if (extension.selectionKey() !in state.value.selectedExtensionKeys) toggleExtensionSelected(extension)
    }

    fun exitExtensionSelectionMode() {
        mutableState.update { it.copy(isExtensionSelectionMode = false, selectedExtensionKeys = emptySet()) }
    }

    fun toggleExtensionSelected(extension: Extension) {
        if (extension !is Extension.Installed && extension !is Extension.Untrusted) return
        val key = extension.selectionKey()
        mutableState.update { s ->
            val keys = s.selectedExtensionKeys
            val selected = if (key in keys) keys - key else keys + key
            // Like in the library, unticking the last one leaves selecting
            s.copy(selectedExtensionKeys = selected, isExtensionSelectionMode = s.isExtensionSelectionMode && selected.isNotEmpty())
        }
    }

    fun uninstallSelectedExtensions(confirmed: List<Extension> = state.value.selectedUninstallTargets) {
        val current = state.value
        if (current.isBulkUninstallingExtensions) return
        val confirmedVersions = confirmed.associate { it.selectionKey() to it.versionCode }
        val toUninstall = current.selectedUninstallTargets.filter {
            confirmedVersions[it.selectionKey()] == it.versionCode
        }
        if (toUninstall.isEmpty()) return
        mutableState.update { it.copy(isBulkUninstallingExtensions = true) }
        screenModelScope.launch(ioDispatcher) {
            val submittedKeys = mutableSetOf<String>()
            try {
                for (extension in toUninstall) {
                    uninstallExtension(extension)
                    submittedKeys += extension.selectionKey()
                    // Small delay between uninstall intents to avoid rapid-fire Android prompt stacking.
                    // Android may show one confirmation dialog per extension.
                    delay(300L)
                }
            } finally {
                mutableState.update {
                    val remaining = it.selectedExtensionKeys - submittedKeys
                    it.copy(
                        isBulkUninstallingExtensions = false,
                        isExtensionSelectionMode = remaining.isNotEmpty(),
                        selectedExtensionKeys = remaining,
                    )
                }
            }
        }
    }
    // KMK <--

    @Immutable
    data class SuggestionFreshness(val threshold: Int, val needsReevaluation: Boolean, val changed: Int = 0)

    @Immutable
    data class State(
        val isLoading: Boolean = true,
        val isRefreshing: Boolean = false,
        val items: ItemGroups = mutableMapOf(),
        val updates: Int = 0,
        val installer: BasePreferences.ExtensionInstaller? = null,
        val searchQuery: String? = null,
        // KMK -->
        val nsfwOnly: Boolean = false,
        val isExtensionSelectionMode: Boolean = false,
        val selectedExtensionKeys: Set<String> = emptySet(),
        val isBulkUninstallingExtensions: Boolean = false,
        /** The reader's Love, Like and Dislike, for the Suggested for you rows. */
        val sourceReactions: RecommendationSourcePreferenceUndoState = RecommendationSourcePreferenceUndoState(emptySet(), emptySet()),
        val dismissedSuggestions: Set<String> = emptySet(),
        val suggestionFreshness: SuggestionFreshness? = null,
        val hasSuggestions: Boolean = false,
        val notLoaded: List<ExtensionNotLoaded> = emptyList(),
        // KMK <--
    ) {
        val isEmpty = items.isEmpty() && /* KMK --> */ notLoaded.isEmpty() /* KMK <-- */

        internal val selectedUninstallTargets: List<Extension>
            get() = items.values.asSequence().flatten()
                .filter { item ->
                    (item.extension is Extension.Installed || item.extension is Extension.Untrusted) &&
                        item.extension.selectionKey() in selectedExtensionKeys &&
                        item.installStep.isCompleted()
                }
                .map { it.extension }
                .distinctBy { it.selectionKey() }
                .toList()
    }
}

private fun Extension.selectionKey(): String = pkgName + "_$signatureHash"

typealias ItemGroups = Map<ExtensionUiModel.Header, List<ExtensionUiModel.Item>>

object ExtensionUiModel {
    sealed interface Header {
        data class Resource(val textRes: StringResource) : Header
        data class Text(val text: String) : Header
    }

    data class Item(
        val extension: Extension,
        val installStep: InstallStep,
        // KMK: set on a "Suggested for you" row, which repeats an extension listed again under its language
        val suggestedVerdict: SourceEvaluationVerdict? = null,
        // KMK: the suggestion behind a "Suggested for you" row, which the reader can react to
        val suggestion: NonInstalledSourceSuggestion? = null,
    )
}
