package exh.recs.evaluation

import android.content.Context
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import eu.kanade.tachiyomi.extension.util.InstalledExtensionIdentity
import eu.kanade.tachiyomi.extension.util.requestSharedExtensionUninstall
import eu.kanade.tachiyomi.source.SourceRuntimeFailureRegistry
import eu.kanade.tachiyomi.source.SourceRuntimeHealthIssue
import eu.kanade.tachiyomi.source.SourceRuntimeHealthReporter
import eu.kanade.tachiyomi.util.system.copyToClipboard
import eu.kanade.tachiyomi.util.system.isOnline
import eu.kanade.tachiyomi.util.system.isPackageInstalled
import exh.recs.KmkRecsReleaseNotes
import exh.recs.RecommendationSourceFilter
import exh.util.NonUndoableEvent
import exh.util.NonUndoableEventJournal
import exh.util.NonUndoableEventType
import exh.util.installAndRecordUserInitiated
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.taste.interactor.ClearSourceEvaluationProbeMarker
import tachiyomi.domain.taste.interactor.ClearSourceEvaluationUnsafe
import tachiyomi.domain.taste.interactor.ClearSourceEvaluations
import tachiyomi.domain.taste.interactor.ClearUnsafeExtensionPackages
import tachiyomi.domain.taste.interactor.DeleteSourceEvaluationUnsafe
import tachiyomi.domain.taste.interactor.DeleteUnsafeExtensionPackage
import tachiyomi.domain.taste.interactor.GetSourceEvaluationProbeMarker
import tachiyomi.domain.taste.interactor.GetSourceEvaluationUnsafeSources
import tachiyomi.domain.taste.interactor.GetSourceEvaluations
import tachiyomi.domain.taste.interactor.GetTasteProfile
import tachiyomi.domain.taste.interactor.GetUnsafeExtensionPackages
import tachiyomi.domain.taste.interactor.MarkSourceEvaluationUnsafe
import tachiyomi.domain.taste.interactor.UpsertUnsafeExtensionPackage
import tachiyomi.domain.taste.model.SourceEvaluation
import tachiyomi.domain.taste.model.SourceEvaluationUnsafeSource
import tachiyomi.domain.taste.model.SourceRecommendationFit
import tachiyomi.domain.taste.model.TasteProfileConfidence
import tachiyomi.domain.taste.model.UnsafeExtensionPackage
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK -->

// KMK --> v0.7.18: typed screen error keys — avoids hardcoded English in State
sealed interface ScreenErrorKey {
    /** Device was offline when evaluation was attempted. */
    data object Offline : ScreenErrorKey
    data object InstallerUnavailable : ScreenErrorKey
    /** The candidate subscription flow threw during initialization. */
    data object NoSavedResults : ScreenErrorKey
    data object NoEligibleSources : ScreenErrorKey

    data class CandidateLoadFailed(val detail: String?) : ScreenErrorKey
    /** Crash-quarantine recovery: an extension was marked unsafe on this or a previous run. */
    data class CrashRecovery(val extensionName: String, val phase: String) : ScreenErrorKey
    // KMK --> v0.7.43: Source Evaluation and For You compatibility checks may not install
    // extensions at the same time; surface which job is already running.
    enum class ActiveJobKind { SOURCE_EVALUATION, RECOMMENDATION_QUALITY }
    data class JobConflict(val activeJob: ActiveJobKind) : ScreenErrorKey
    // KMK <--
    /** KMK v0.9.2: the installer changed while a consent or prompt warning was open, so nothing started. */
    data class InstallerChangedDuringApproval(val mode: SourceEvaluationInstallerPolicy.InstallerMode) : ScreenErrorKey
}
// KMK <--

class SourceEvaluationScreenModel(
    private val context: Context,
    private val basePreferences: BasePreferences = Injekt.get(),
    // KMK --> v0.7.6: for installed extension key set
    private val extensionManager: ExtensionManager = Injekt.get(),
    // KMK <--
    private val getSourceEvaluations: GetSourceEvaluations = Injekt.get(),
    private val clearSourceEvaluations: ClearSourceEvaluations = Injekt.get(),
    private val getSourceEvaluationCandidates: GetSourceEvaluationCandidates = Injekt.get(),
    // KMK --> v0.6.16: crash quarantine
    private val getSourceEvaluationProbeMarker: GetSourceEvaluationProbeMarker = Injekt.get(),
    private val clearSourceEvaluationProbeMarker: ClearSourceEvaluationProbeMarker = Injekt.get(),
    private val markSourceEvaluationUnsafe: MarkSourceEvaluationUnsafe = Injekt.get(),
    private val getSourceEvaluationUnsafeSources: GetSourceEvaluationUnsafeSources = Injekt.get(),
    private val deleteSourceEvaluationUnsafe: DeleteSourceEvaluationUnsafe = Injekt.get(),
    private val clearSourceEvaluationUnsafe: ClearSourceEvaluationUnsafe = Injekt.get(),
    // KMK <--
    // KMK --> v0.6.18: package-level load quarantine
    private val getUnsafeExtensionPackages: GetUnsafeExtensionPackages = Injekt.get(),
    private val deleteUnsafeExtensionPackage: DeleteUnsafeExtensionPackage = Injekt.get(),
    private val clearUnsafeExtensionPackages: ClearUnsafeExtensionPackages = Injekt.get(),
    // KMK <--
    // KMK --> v0.6.19: taste-profile confidence + background execution
    private val getTasteProfile: GetTasteProfile = Injekt.get(),
    // KMK <--
    // KMK --> v0.6.20: reassessment baseline + management
    private val getMangaTaste: tachiyomi.domain.taste.interactor.GetMangaTaste = Injekt.get(),
    private val clearMangaTaste: tachiyomi.domain.taste.interactor.ClearMangaTaste = Injekt.get(),
    private val sourcePreferences: eu.kanade.domain.source.service.SourcePreferences = Injekt.get(),
    // KMK --> v0.7.6: rec-quality probe results
    private val getSourceRecommendationFit: tachiyomi.domain.taste.interactor.GetSourceRecommendationFit = Injekt.get(),
    // KMK <--
    // KMK v0.8.10-fix5: user-confirmed "disable extension loading" writes here, same infrastructure
    // package-level crash-quarantine already uses.
    private val upsertUnsafeExtensionPackage: UpsertUnsafeExtensionPackage = Injekt.get(),
    private val evaluationJobGateway: SourceEvaluationJobGateway = WorkManagerSourceEvaluationJobGateway(context),
    private val isOnline: () -> Boolean = { context.isOnline() },
    private val isRecommendationQualityRunning: () -> Boolean = { SourceRecommendationQualityJob.isRunning(context) },
    private val clock: () -> Long = System::currentTimeMillis,
    private val readShizukuState: () -> ShizukuSetupHelper.State = { ShizukuSetupHelper.readState(context) },
    // KMK v0.9.2: the installer chosen in settings, shared with the other source-check pages
    private val installerModeStore: SourceEvaluationInstallerModeStore = SourceEvaluationInstallerModeStore.shared,
    // KMK <--
    // KMK <--
) : StateScreenModel<SourceEvaluationScreenModel.State>(State()) {

    data class CandidateDiagnostics(
        val totalEligible: Int = 0,
        val evaluatedHiddenCount: Int = 0,
        val explicitHiddenCount: Int = 0,
        val dislikedHiddenCount: Int = 0,
        // KMK --> v0.6.16: crash quarantine
        val unsafeHiddenCount: Int = 0,
        // KMK <--
    )

    data class State(
        val candidates: List<EvaluationCandidate> = emptyList(),
        val savedResultsCandidates: List<EvaluationCandidate> = emptyList(),
        val runAllCandidateCount: Int = 0,
        val evaluations: List<SourceEvaluation> = emptyList(),
        val queueState: SourceEvaluationQueueState = SourceEvaluationQueueState(),
        val options: SourceEvaluationOptions = SourceEvaluationOptions(),
        val installerPolicy: SourceEvaluationInstallerPolicy.PolicyResult? = null,
        val isLoadingCandidates: Boolean = true,
        val isLoadingExtensionCatalogue: Boolean = false,
        val candidateDiagnostics: CandidateDiagnostics = CandidateDiagnostics(),
        // KMK --> v0.6.11: real Shizuku state
        val shizukuState: ShizukuSetupHelper.State = ShizukuSetupHelper.State(
            installed = false,
            binderAlive = false,
            permissionGranted = false,
        ),
        // KMK <--
        // KMK --> v0.6.13: prompt-heavy warning dialog + privateAvailable for dialog actions
        val showPromptHeavyWarningDialog: Boolean = false,
        val privateAvailable: Boolean = false,
        // KMK <--
        // KMK --> v0.6.15: sort mode for past results, clear confirmation dialog
        val resultSortMode: SourceEvaluationResultList.SortMode = SourceEvaluationResultList.SortMode.BEST_FIT,
        val showClearEvaluationsDialog: Boolean = false,
        // KMK <--
        // KMK --> v0.6.16: crash quarantine
        // KMK --> v0.7.18: typed ScreenErrorKey replaces hardcoded String
        val screenError: ScreenErrorKey? = null,
        // KMK <--
        val unsafeSources: List<SourceEvaluationUnsafeSource> = emptyList(),
        val showClearUnsafeDialog: Boolean = false,
        val showUnsafeSourcesDialog: Boolean = false,
        // KMK <--
        // KMK --> v0.6.18: package-level load quarantine
        val blockedPackages: List<UnsafeExtensionPackage> = emptyList(),
        val showBlockedPackagesDialog: Boolean = false,
        val showClearBlockedPackagesDialog: Boolean = false,
        // KMK --> v0.7.18: which blocked packages have a newer available version (pkgName set)
        val blockedPackagesWithNewerAvailable: Set<String> = emptySet(),
        // KMK <--
        // KMK <--
        // KMK --> v0.7.18: true when available-extension list is empty after candidates loaded
        val repoUnavailableWarning: Boolean = false,
        // KMK <--
        // KMK --> v0.6.19: taste-profile confidence + Shizuku UX
        val tasteConfidence: TasteProfileConfidence = TasteProfileConfidence.EMPTY,
        val showShizukuSetup: Boolean = false,
        // KMK <--
        // KMK --> v0.6.20: reassessment baseline state
        val currentRatedCount: Int = 0,
        val reassessmentBaselineCount: Int = 0,
        // KMK <--
        // KMK v0.8.14: Phase E visual-fog reduction -- "skip evaluated"/"include explicit"/candidate
        // diagnostics and the installer-mode selector/Shizuku toggle are secondary setup detail, not
        // primary actions; collapsed behind disclosures by default so the first screen reads as
        // status + primary action. Batch size stays visible (it's a search anchor target and a common
        // first adjustment). See SourceEvaluationScreen's class doc / itemKeysInOrder.
        val showSetupOptions: Boolean = false,
        val showInstallerDetails: Boolean = false,
        // KMK --> v0.7.4: count of evaluated extensions that have a newer available version
        val updatedEvaluatedExtensionCount: Int = 0,
        // KMK <--
        // KMK v0.8.10-fix5: non-blocking source-runtime health warning + details dialog.
        val runtimeHealthIssues: List<SourceRuntimeHealthIssue> = emptyList(),
        val showRuntimeHealthDialog: Boolean = false,
        /** Package names with a matching available extension -- "Reinstall" is only valid for these. */
        val runtimeHealthReinstallablePackages: Set<String> = emptySet(),
        // KMK --> v0.7.6: continuation cursor + installed-source display filter + rec-quality
        val continuationCursor: SourceEvaluationCursor? = null,
        val canContinue: Boolean = false,
        val remainingCandidateCount: Int = 0,
        val showInstalled: Boolean = false,
        val installedExtensionKeys: Set<String> = emptySet(),
        // KMK v0.8.15-fix1: extension keys ("sig|pkg") currently present in the available-extensions
        // repository listing -- used to decide per-row Install eligibility (an extension can
        // disappear from a repo after being evaluated). See SourceEvaluationRowActionPolicy.
        val availableExtensionKeys: Set<String> = emptySet(),
        // KMK v0.8.15-fix1: pkgNames currently installing from a Source Evaluation row's Install
        // action, so the button can show progress and avoid duplicate taps.
        val installingPkgNames: Set<String> = emptySet(),
        val filteredEvaluations: List<SourceEvaluation> = emptyList(),
        val hiddenInstalledCount: Int = 0,
        val recommendationFitsByEvalKey: Map<String, SourceRecommendationFit> = emptyMap(),
        // KMK --> v0.7.13: compact diagnostics summary for rec-quality section
        val recQualityDiagnostics: SourceRecommendationQualityDiagnostics.Summary? = null,
        // KMK <--
        // KMK <--
        // KMK --> v0.7.7: rec-quality in-screen action progress
        // KMK --> v0.7.43: now driven by SourceRecommendationQualityJobState (background job),
        // not screenModelScope — see SourceRecommendationQualityJob / SourceRecommendationQualityRunner.
        val recQualityRunning: Boolean = false,
        val recQualityProgress: Int = 0,
        val recQualityTotal: Int = 0,
        val recQualityCurrentSourceName: String? = null,
        // KMK <--
        // KMK --> v0.7.45: non-installed probes skipped because Private installer was unavailable
        val recQualityNonInstalledSkippedCount: Int = 0,
        // KMK <--
        // KMK <--
        // KMK --> v0.7.11: pre-run consent dialog and pending action
        val showConsentDialog: Boolean = false,
        val pendingConsentAction: PendingConsentAction? = null,
        // KMK <--
        // KMK v0.9.2: the installer the open consent or prompt warning was shown for
        val approvalInstallerMode: SourceEvaluationInstallerPolicy.InstallerMode? = null,
        val approvalCurrentInstaller: BasePreferences.ExtensionInstaller? = null,
        // KMK v0.9.2: set by "Use for this run"; ends when that run starts or the reader stops using it
        val oneRunInstallerMode: SourceEvaluationInstallerPolicy.InstallerMode? = null,
        // KMK --> SEC-01 v0.7.16: leftover extension pkg name (process-death survivor, needs manual uninstall)
        val leftoverPkgName: String? = null,
        // KMK <--
        // KMK --> v0.7.31: C3 — true when profile changed notably since last eval run
        val profileChangedSinceLastEval: Boolean = false,
        // KMK <--
        // KMK --> v0.8.1-fix3: separate first-class stale/outdated reassessment queue, independent
        // of the unassessed queue's candidates/cursor/canContinue. See
        // SOURCE_EVALUATION_CONTINUATION_FIX_PLAN — "stale/outdated rows must remain actionable
        // until reassessed, not merely counted as already-evaluated-hidden."
        val staleCandidates: List<EvaluationCandidate> = emptyList(),
        val continuationCursorStale: SourceEvaluationCursor? = null,
        val canContinueStale: Boolean = false,
        val remainingStaleCandidateCount: Int = 0,
        val pendingInstallerWarningAction: PendingConsentAction? = null,
        val extensionActionFeedback: ExtensionActionFeedback? = null,
        // KMK <--
        // KMK v0.8.8: reconciles visible "Outdated" rows against actual reassessment-queue
        // eligibility — see SourceEvaluationOutdatedReconciliation.
        val outdatedReconciliation: SourceEvaluationOutdatedReconciliation.Result = SourceEvaluationOutdatedReconciliation.Result(emptySet(), emptySet()),
        // KMK v0.8.1-fix4: source/library-quality preference axis on Source Evaluation rows
        val qualityDislikedSourceKeys: Set<String> = emptySet(),
        val qualityExplicitSourceKeys: Set<String> = emptySet(),
        val showSourceQualityDisliked: Boolean = false,
        val hiddenSourceQualityCount: Int = 0,
    )

    // KMK --> v0.7.11: typed pending action for consent dialog — distinguishes WHY the dialog was opened
    // so that confirming "View evaluation warning" never accidentally starts evaluation.
    enum class PendingConsentAction {
        START_EVALUATION,
        RUN_ALL_ELIGIBLE,
        REASSESS_CURRENT_TASTE,
        REASSESS_UPDATED,
        CONTINUE_EVALUATION,
        STALE_REASSESSMENT,
        RESTART_STALE_REASSESSMENT,
        VIEW_ONLY,
    }
    enum class ExtensionActionKind { INSTALL, UPDATE, REINSTALL }

    data class ExtensionActionFeedback(
        val kind: ExtensionActionKind,
        val packageName: String,
        val signer: String?,
        val succeeded: Boolean,
    )

    // KMK <--

    // KMK --> v0.6.19: runner field replaced by SourceEvaluationJob (WorkManager)
    // KMK <--

    // KMK --> v0.6.12: last-emitted candidate pool for option-reactive filtering
    private val lastCandidatePool = MutableStateFlow<SourceEvaluationCandidateFilter.CandidatePoolResult?>(null)
    // KMK <--

    init {
        // The settings shortcut can open a source check before Browse has loaded any extension listings.
        screenModelScope.launch {
            if (!isOnline() || debugFixtureMode() != SourceEvaluationDebugFixtureMode.OFF) return@launch
            mutableState.update { it.copy(isLoadingExtensionCatalogue = true) }
            try {
                extensionManager.findAvailableExtensionsIfNeeded()
            } finally {
                mutableState.update { it.copy(isLoadingExtensionCatalogue = false) }
            }
        }
        // KMK --> v0.6.16/v0.6.17: crash recovery — screen-open fallback using shared startup helper.
        // Startup recovery in App.kt normally runs first; if the marker was already cleared there,
        // this call becomes DoNothing. Both paths share the same policy and reason strings.
        screenModelScope.launch {
            if (evaluationJobGateway.isRunning()) return@launch
            val result = SourceEvaluationStartupRecovery(
                getProbeMarker = getSourceEvaluationProbeMarker,
                clearProbeMarker = clearSourceEvaluationProbeMarker,
                markUnsafe = markSourceEvaluationUnsafe,
                getUnsafeSources = getSourceEvaluationUnsafeSources,
                getUnsafePackages = getUnsafeExtensionPackages,
                upsertUnsafePackage = upsertUnsafeExtensionPackage,
                extensionManager = extensionManager,
                sourcePreferences = sourcePreferences,
            ).run()
            if (result.markerRecovered && result.recoveredExtensionName != null) {
                // KMK --> v0.7.18: typed ScreenErrorKey.CrashRecovery
                val phase = result.recoveredPhase ?: "unknown"
                mutableState.update {
                    it.copy(screenError = ScreenErrorKey.CrashRecovery(result.recoveredExtensionName, phase))
                }
                // KMK <--
            }
        }
        // KMK <--

        // Observe stored evaluations
        // KMK --> v0.6.9: catch DB errors so the screen opens even if source_evaluation is absent
        getSourceEvaluations.subscribeAll()
            .catch { e ->
                logcat(LogPriority.ERROR) { "source_evaluation table unavailable in SourceEvaluationScreen" }
                emit(emptyList())
            }
            // KMK <--
            .onEach { evals ->
                // KMK --> v0.6.15: sanitize before storing (drops blank/duplicate evaluationKey rows)
                mutableState.update { it.copy(evaluations = SourceEvaluationResultList.sanitize(evals)) }
                // KMK <--
                // KMK --> v0.7.6: reapply display filter when evaluations change
                applyDisplayFilter()
                // KMK <--
            }
            .launchIn(screenModelScope)

        // KMK --> v0.6.16: observe unsafe sources for UI
        getSourceEvaluationUnsafeSources.subscribeAll()
            .catch { e ->
                logcat(LogPriority.ERROR) { "source_evaluation_unsafe_source table unavailable in SourceEvaluationScreen" }
                emit(emptyList())
            }
            .onEach { unsafe ->
                mutableState.update { it.copy(unsafeSources = unsafe) }
            }
            .launchIn(screenModelScope)
        // KMK <--

        // KMK --> v0.6.18: observe package-level blocked packages for UI
        getUnsafeExtensionPackages.subscribeAll()
            .catch { e ->
                logcat(LogPriority.ERROR) { "unsafe_extension_package table unavailable in SourceEvaluationScreen" }
                emit(emptyList())
            }
            .onEach { blocked ->
                // KMK --> v0.7.18: cross-reference with available extensions to flag packages with newer versions
                val availablePkgNames = extensionManager.availableExtensionsFlow.value.map { it.pkgName }.toSet()
                val withNewer = blocked.filter { it.pkgName in availablePkgNames }.map { it.pkgName }.toSet()
                // KMK <--
                mutableState.update { it.copy(blockedPackages = blocked, blockedPackagesWithNewerAvailable = withNewer) }
            }
            .launchIn(screenModelScope)
        // KMK <--

        // KMK --> v0.6.19: load taste-profile confidence for low-evidence warning
        screenModelScope.launch {
            try {
                val profile = getTasteProfile.await()
                mutableState.update { it.copy(tasteConfidence = TasteProfileConfidence.from(profile)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) { "KMK SourceEvaluation: failed to load taste profile for confidence check" }
            }
        }
        // KMK <--

        // KMK v0.8.10-fix5: observe process-lifetime source-runtime failures for the non-blocking
        // health warning.
        SourceRuntimeHealthReporter.issuesFlow(extensionManager)
            .onEach { issues ->
                val availablePkgNames = extensionManager.availableExtensionsFlow.value.map { it.pkgName }.toSet()
                val reinstallable = issues.mapNotNull { it.packageName }.filter { it in availablePkgNames }.toSet()
                mutableState.update {
                    it.copy(runtimeHealthIssues = issues, runtimeHealthReinstallablePackages = reinstallable)
                }
            }
            .launchIn(screenModelScope)
        // KMK <--

        // KMK --> v0.6.19: reconnect to any active background evaluation job
        evaluationJobGateway.queueState
            .onEach { jobQueueState ->
                mutableState.update { it.copy(queueState = jobQueueState ?: SourceEvaluationQueueState()) }
                // KMK --> v0.6.20: update reassessment baseline when evaluation completes
                if (jobQueueState?.status == SourceEvaluationQueueState.Status.Completed) {
                    updateReassessmentBaseline()
                    loadRecommendationFits()
                }
                if (jobQueueState?.isTerminal == true) {
                    updateContinuationCursor()
                }
                // KMK <--
            }
            .launchIn(screenModelScope)
        // KMK <--

        // KMK --> v0.7.43: reconnect to any active background For You compatibility job
        SourceRecommendationQualityJobState.activeQueueState
            .onEach { jobQueueState ->
                mutableState.update {
                    it.copy(
                        recQualityRunning = jobQueueState?.isRunning == true,
                        recQualityProgress = jobQueueState?.completedCount ?: 0,
                        recQualityTotal = jobQueueState?.totalCount ?: 0,
                        recQualityCurrentSourceName = jobQueueState?.currentSourceName,
                        recQualityNonInstalledSkippedCount = jobQueueState?.nonInstalledSkippedCount ?: 0,
                    )
                }
                if (jobQueueState?.isTerminal == true) {
                    loadRecommendationFits()
                }
            }
            .launchIn(screenModelScope)
        // KMK <--

        // KMK --> v0.7.6: load persisted cursor
        screenModelScope.launch {
            try {
                val raw = sourcePreferences.sourceEvaluationContinuationCursor().get()
                val cursor = SourceEvaluationContinuationPolicy.deserialize(raw)
                // KMK --> v0.8.1-fix3: load stale-queue cursor from its own preference slot
                val rawStale = sourcePreferences.sourceEvaluationContinuationCursorStale().get()
                val cursorStale = SourceEvaluationContinuationPolicy.deserialize(rawStale)
                mutableState.update { it.copy(continuationCursor = cursor, continuationCursorStale = cursorStale) }
                // KMK <--
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) { "KMK SourceEvaluation: failed to load cursor" }
            }
        }
        loadRecommendationFits()
        // KMK <--

        // KMK v0.8.1-fix4: live-update the source/library-quality axis and re-derive display state
        kotlinx.coroutines.flow.combine(
            sourcePreferences.dislikedSourceQualityKeys().changes(),
            sourcePreferences.explicitSourceQualityKeys().changes(),
        ) { dislikedRaw, explicitRaw ->
            exh.recs.sourceprefs.RecommendationSourcePreferenceStore.parse(dislikedRaw) to
                exh.recs.sourceprefs.RecommendationSourcePreferenceStore.parse(explicitRaw)
        }.onEach { (disliked, explicit) ->
            mutableState.update { it.copy(qualityDislikedSourceKeys = disliked, qualityExplicitSourceKeys = explicit) }
            applyDisplayFilter()
        }.launchIn(screenModelScope)
        // KMK <--

        sourcePreferences.sourceEvaluationLeftoverPkg().changes()
            .onEach { raw ->
                val first = SourceEvaluationLeftover.parse(raw).firstOrNull()
                mutableState.update { it.copy(leftoverPkgName = first?.packageName) }
            }
            .launchIn(screenModelScope)

        // KMK --> v0.7.7 follow-up: keep installedExtensionKeys in sync with extension installs/uninstalls
        extensionManager.installedExtensionsFlow
            .onEach { installed ->
                val keys = installed.map { "${it.signatureHash}|${it.pkgName}" }.toSet()
                mutableState.update { it.copy(installedExtensionKeys = keys) }
                applyDisplayFilter()
            }
            .launchIn(screenModelScope)

        // KMK v0.8.15-fix1: keep availableExtensionKeys in sync -- used for per-row Install
        // eligibility (SourceEvaluationRowActionPolicy).
        extensionManager.availableExtensionsFlow
            .onEach { available ->
                val keys = available.map { "${it.signatureHash}|${it.pkgName}" }.toSet()
                mutableState.update { it.copy(availableExtensionKeys = keys) }
            }
            .launchIn(screenModelScope)
        // KMK <--

        // KMK --> v0.6.20: load reassessment state
        screenModelScope.launch {
            try {
                val allTastes = getMangaTaste.awaitAll()
                val baseline = sourcePreferences.sourceEvaluationLastReassessmentRatingCount().get()
                // KMK --> v0.7.31: C3 — detect profile change since last eval run
                val lastRunCount = sourcePreferences.sourceEvaluationLastRunRatingCount().get()
                val profileChanged = lastRunCount >= 0 && kotlin.math.abs(allTastes.size - lastRunCount) >= 5
                // KMK <--
                mutableState.update {
                    it.copy(
                        currentRatedCount = allTastes.size,
                        reassessmentBaselineCount = baseline,
                        profileChangedSinceLastEval = profileChanged,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) { "KMK SourceEvaluation: failed to load reassessment state" }
            }
        }
        // KMK <--

        // KMK --> v0.6.12: load candidates from broad available extension pool
        getSourceEvaluationCandidates.subscribe()
            .catch { e ->
                logcat(LogPriority.ERROR) { "Failed to load source evaluation candidates" }
                if (debugFixtureMode() == SourceEvaluationDebugFixtureMode.OFF) {
                    mutableState.update {
                        it.copy(
                            candidates = emptyList(),
                            isLoadingCandidates = false,
                            // KMK --> v0.7.18
                            screenError = ScreenErrorKey.CandidateLoadFailed(SourceEvaluationProbeErrorClassifier.classifyToStorageKey(e)),
                            // KMK <--
                        )
                    }
                }
                emit(
                    SourceEvaluationCandidateFilter.CandidatePoolResult(
                        allEligible = emptyList(),
                        evaluationsByExtensionKey = emptyMap(),
                        explicitExtensionKeys = emptySet(),
                        dislikedHiddenCount = 0,
                        blockExplicit = false,
                    ),
                )
            }
            .onEach { pool ->
                val fixtureMode = debugFixtureMode()
                lastCandidatePool.value = SourceEvaluationDebugFixture.candidatePool(fixtureMode, pool)
                if (fixtureMode != SourceEvaluationDebugFixtureMode.OFF) {
                    mutableState.update { it.copy(screenError = null) }
                }
                applyOptionsAndUpdateState()
            }
            .launchIn(screenModelScope)
        // KMK <--

        // KMK v0.9.2: every source-check page uses the installer chosen on any of them, so choosing one on
        // Find new sources lets Check new sources start without being set up again.
        mutableState.update {
            it.copy(options = it.options.copy(installerMode = installerModeStore.mode.value))
        }
        installerModeStore.mode
            .onEach { mode -> if (state.value.options.installerMode != mode) followInstallerMode(mode) }
            .launchIn(screenModelScope)

        try {
            refreshInstallerPolicy()
        } catch (e: Exception) {
            logcat(LogPriority.ERROR) { "KMK SourceEvaluation: refreshInstallerPolicy failed in init" }
        }
    }

    fun setInstallerMode(mode: SourceEvaluationInstallerPolicy.InstallerMode) {
        // KMK --> v0.6.19: auto-manage Shizuku card visibility when mode changes
        val currentInstaller = basePreferences.extensionInstaller.get()
        val autoShowShizuku = mode == SourceEvaluationInstallerPolicy.InstallerMode.SHIZUKU ||
            (
                mode == SourceEvaluationInstallerPolicy.InstallerMode.CURRENT &&
                    currentInstaller == BasePreferences.ExtensionInstaller.SHIZUKU
                )
        mutableState.update { it.copy(showShizukuSetup = autoShowShizuku) }
        // KMK <--
        applySettingsInstallerMode(mode)
    }

    /**
     * KMK v0.9.2: every way of changing the installer in settings goes through here, so the consent rule is the same
     * for the selector, "Use Private instead", and "Stop using" falling back to Current. It also ends a one-run choice.
     */
    private fun applySettingsInstallerMode(mode: SourceEvaluationInstallerPolicy.InstallerMode) {
        resetConsentFor(mode)
        mutableState.update { it.copy(options = it.options.copy(installerMode = mode), oneRunInstallerMode = null) }
        installerModeStore.set(mode)
        refreshInstallerPolicy()
    }

    // KMK --> SEC-03 v0.7.16: reset consent when switching to a non-PRIVATE mode so the risk notice re-surfaces
    private fun resetConsentFor(mode: SourceEvaluationInstallerPolicy.InstallerMode) {
        if (mode != SourceEvaluationInstallerPolicy.InstallerMode.PRIVATE) {
            sourcePreferences.sourceEvaluationConsentGiven().set(false)
        }
    }
    // KMK <--

    /** KMK v0.9.2: after the run a one-run installer was chosen for has started, go back to the settings installer. */
    private fun endOneRunInstaller() {
        val oneRunMode = state.value.oneRunInstallerMode ?: return
        val settingsMode = installerModeStore.mode.value
        if (settingsMode != oneRunMode) resetConsentFor(settingsMode)
        mutableState.update {
            it.copy(options = it.options.copy(installerMode = settingsMode), oneRunInstallerMode = null)
        }
        refreshInstallerPolicy()
    }

    /** KMK v0.9.2: true, with a message, when the installer is no longer the one an approval was given for. */
    private fun currentInstallerFor(mode: SourceEvaluationInstallerPolicy.InstallerMode): BasePreferences.ExtensionInstaller? =
        basePreferences.extensionInstaller.get().takeIf { mode == SourceEvaluationInstallerPolicy.InstallerMode.CURRENT }

    private fun syncInstallerModeForAction(): SourceEvaluationInstallerPolicy.InstallerMode {
        val settingsMode = installerModeStore.mode.value
        val current = state.value
        return current.oneRunInstallerMode ?: settingsMode.also {
            if (current.options.installerMode != it) followInstallerMode(it)
        }
    }

    private fun installerChangedSince(approval: State): Boolean {
        val now = syncInstallerModeForAction()
        if (approval.approvalInstallerMode == now && approval.approvalCurrentInstaller == currentInstallerFor(now)) return false
        mutableState.update { it.copy(screenError = ScreenErrorKey.InstallerChangedDuringApproval(now)) }
        return true
    }

    // KMK --> v0.6.19: manual Shizuku card toggle
    fun showShizukuSetup() {
        mutableState.update { it.copy(showShizukuSetup = true) }
    }

    fun hideShizukuSetup() {
        mutableState.update { it.copy(showShizukuSetup = false) }
    }
    // KMK <--

    fun setBatchSize(size: Int) {
        mutableState.update { it.copy(options = it.options.copy(batchSize = size)) }
    }

    fun setSkipAlreadyEvaluated(skip: Boolean) {
        mutableState.update { it.copy(options = it.options.copy(skipAlreadyEvaluated = skip)) }
        applyOptionsAndUpdateState()
    }

    fun setIncludeExplicit(include: Boolean) {
        mutableState.update { it.copy(options = it.options.copy(includeExplicitCandidates = include)) }
        applyOptionsAndUpdateState()
    }

    fun setReEvaluateStale(reEval: Boolean) {
        mutableState.update { it.copy(options = it.options.copy(reEvaluateStale = reEval)) }
        applyOptionsAndUpdateState()
    }

    // KMK --> v0.7.4: start evaluation restricted to extensions updated since last evaluation
    fun startReassessUpdated() = requestEvaluation(PendingConsentAction.REASSESS_UPDATED)

    fun startEvaluation() = requestEvaluation(PendingConsentAction.START_EVALUATION)

    fun runAllEligible() = requestEvaluation(PendingConsentAction.RUN_ALL_ELIGIBLE)

    fun reassessCurrentTaste() = requestEvaluation(PendingConsentAction.REASSESS_CURRENT_TASTE)

    /** Retry the same kind of check as the last run, continuing where it stopped when that kind can continue. */
    fun retryEvaluation() {
        when (evaluationJobGateway.lastRunKind) {
            SourceEvaluationRunKind.NEW_SOURCES -> startEvaluation()
            SourceEvaluationRunKind.CONTINUED_NEW_SOURCES ->
                if (state.value.canContinue) continueEvaluation() else startEvaluation()
            SourceEvaluationRunKind.ALL_ELIGIBLE -> runAllEligible()
            SourceEvaluationRunKind.SAVED_RESULTS -> reassessCurrentTaste()
            SourceEvaluationRunKind.UPDATED_VERSIONS -> startReassessUpdated()
            SourceEvaluationRunKind.OUTDATED -> startOrContinueStaleReassessment()
            null -> when {
                state.value.queueState.runInBatches && state.value.queueState.reassessesSavedResults -> reassessCurrentTaste()
                state.value.queueState.runInBatches -> runAllEligible()
                else -> startEvaluation()
            }
        }
    }

    private fun requestEvaluation(action: PendingConsentAction, promptPermission: Boolean? = null) {
        val mode = syncInstallerModeForAction()
        val s = state.value
        val hasWork = when (action) {
            PendingConsentAction.START_EVALUATION -> s.candidates.isNotEmpty()
            PendingConsentAction.RUN_ALL_ELIGIBLE -> s.runAllCandidateCount > 0
            PendingConsentAction.REASSESS_CURRENT_TASTE -> s.savedResultsCandidates.isNotEmpty()
            PendingConsentAction.CONTINUE_EVALUATION -> s.canContinue
            PendingConsentAction.REASSESS_UPDATED -> s.updatedEvaluatedExtensionCount > 0
            PendingConsentAction.STALE_REASSESSMENT, PendingConsentAction.RESTART_STALE_REASSESSMENT -> s.staleCandidates.isNotEmpty()
            PendingConsentAction.VIEW_ONLY -> false
        }
        if (!s.queueState.isIdle || evaluationJobGateway.queueState.value?.isIdle == false) {
            if (action == PendingConsentAction.REASSESS_CURRENT_TASTE ||
                action == PendingConsentAction.RUN_ALL_ELIGIBLE ||
                action == PendingConsentAction.CONTINUE_EVALUATION
            ) {
                mutableState.update {
                    it.copy(screenError = ScreenErrorKey.JobConflict(ScreenErrorKey.ActiveJobKind.SOURCE_EVALUATION))
                }
            }
            return
        }
        if (!hasWork) {
            val noWork = when (action) {
                PendingConsentAction.REASSESS_CURRENT_TASTE -> ScreenErrorKey.NoSavedResults
                PendingConsentAction.RUN_ALL_ELIGIBLE,
                PendingConsentAction.CONTINUE_EVALUATION,
                -> ScreenErrorKey.NoEligibleSources
                else -> null
            }
            if (noWork != null) mutableState.update { it.copy(screenError = noWork) }
            return
        }
        if (SourceEvaluationConsentPolicy.isConsentRequired(sourcePreferences.sourceEvaluationConsentGiven().get())) {
            mutableState.update {
                it.copy(
                    showConsentDialog = true,
                    pendingConsentAction = action,
                    approvalInstallerMode = mode,
                    approvalCurrentInstaller = currentInstallerFor(mode),
                )
            }
            return
        }
        if (SourceEvaluationDebugFixture.requiresNetwork(debugFixtureMode()) && !isOnline()) {
            mutableState.update { it.copy(screenError = ScreenErrorKey.Offline) }
            return
        }
        refreshInstallerPolicy()
        val policy = state.value.installerPolicy
        if (policy != null && !policy.canStart) {
            mutableState.update { it.copy(screenError = ScreenErrorKey.InstallerUnavailable) }
            return
        }
        val promptCandidateCount = when (action) {
            PendingConsentAction.RUN_ALL_ELIGIBLE -> s.runAllCandidateCount
            PendingConsentAction.REASSESS_CURRENT_TASTE -> s.savedResultsCandidates.size
            else -> s.options.batchSize
        }
        if (promptPermission == null && policy?.requiresPromptWarning == true && promptCandidateCount > 1) {
            mutableState.update {
                it.copy(
                    showPromptHeavyWarningDialog = true,
                    pendingInstallerWarningAction = action,
                    approvalInstallerMode = mode,
                    approvalCurrentInstaller = currentInstallerFor(mode),
                )
            }
            return
        }

        // KMK --> v0.7.43/v0.7.44: Source Evaluation and For You compatibility checks both may
        // temporarily install/uninstall extensions and must not run at the same time. The decision
        // itself is a pure, tested policy (SourceRecommendationQualityJobConflictPolicyTest);
        // only the isRunning() reads here are Android/WorkManager-backed.
        val evaluationRunning = evaluationJobGateway.isRunning()
        val evaluationConflict = SourceRecommendationQualityJobConflictPolicy.conflictFor(
            starting = ScreenErrorKey.ActiveJobKind.SOURCE_EVALUATION,
            sourceEvaluationRunning = evaluationRunning,
            recommendationQualityRunning = isRecommendationQualityRunning(),
        )
        val conflict = evaluationConflict ?: ScreenErrorKey.ActiveJobKind.SOURCE_EVALUATION.takeIf { evaluationRunning }
        if (conflict != null) {
            mutableState.update { it.copy(screenError = ScreenErrorKey.JobConflict(conflict)) }
            return
        }
        // KMK <--
        val promptsAllowed = promptPermission == true
        val started = when (action) {
            PendingConsentAction.START_EVALUATION -> launchEvaluation(promptsAllowed)
            PendingConsentAction.RUN_ALL_ELIGIBLE -> launchEvaluation(promptsAllowed, runAll = true)
            PendingConsentAction.REASSESS_CURRENT_TASTE -> launchEvaluation(promptsAllowed, reassessSaved = true)
            PendingConsentAction.CONTINUE_EVALUATION -> launchEvaluation(promptsAllowed, isContinuation = true)
            PendingConsentAction.STALE_REASSESSMENT -> launchEvaluation(promptsAllowed, isContinuation = s.canContinueStale, staleRun = true)
            PendingConsentAction.RESTART_STALE_REASSESSMENT -> {
                sourcePreferences.sourceEvaluationContinuationCursorStale().set("")
                mutableState.update { it.copy(continuationCursorStale = null, canContinueStale = false) }
                launchEvaluation(promptsAllowed, staleRun = true)
            }
            PendingConsentAction.REASSESS_UPDATED -> {
                val previousOptions = state.value.options
                mutableState.update { it.copy(options = previousOptions.copy(onlyUpdatedEvaluated = true, skipAlreadyEvaluated = false)) }
                applyOptionsAndUpdateState()
                try {
                    state.value.candidates.isNotEmpty() && launchEvaluation(promptsAllowed)
                } finally {
                    mutableState.update { it.copy(options = previousOptions) }
                    applyOptionsAndUpdateState()
                }
            }
            PendingConsentAction.VIEW_ONLY -> false
        }
        if (started) endOneRunInstaller()
    }

    fun confirmAndStartWithPrompts() {
        val approval = state.value
        val action = approval.pendingInstallerWarningAction ?: return
        dismissPromptWarningDialog()
        // KMK v0.9.2: the warning was for another installer; the reader starts again and sees the right one
        if (installerChangedSince(approval)) return
        requestEvaluation(action, promptPermission = true)
    }

    fun switchToPrivateAndStart() {
        val action = state.value.pendingInstallerWarningAction ?: return
        dismissPromptWarningDialog()
        switchToPrivate()
        requestEvaluation(action)
    }

    /** Switch to Private installer without starting evaluation. Used from Shizuku card. */
    fun switchToPrivate() {
        mutableState.update { it.copy(showShizukuSetup = false) } // KMK --> v0.6.19
        applySettingsInstallerMode(SourceEvaluationInstallerPolicy.InstallerMode.PRIVATE)
    }

    /**
     * KMK v0.9.2: another source-check page changed the installer in settings to [mode]; consent was already reset
     * there. A one-run choice made on this page stays until its run starts.
     */
    private fun followInstallerMode(mode: SourceEvaluationInstallerPolicy.InstallerMode) {
        if (state.value.oneRunInstallerMode != null) return
        mutableState.update { it.copy(options = it.options.copy(installerMode = mode)) }
        refreshInstallerPolicy()
    }

    fun dismissPromptWarningDialog() {
        mutableState.update {
            it.copy(
                showPromptHeavyWarningDialog = false,
                pendingInstallerWarningAction = null,
                approvalInstallerMode = null,
                approvalCurrentInstaller = null,
            )
        }
    }

    // KMK --> v0.7.11: consent dialog actions

    /** Show the consent dialog in view-only mode — never starts evaluation. */
    fun showConsentWarning() {
        val mode = syncInstallerModeForAction()
        mutableState.update {
            it.copy(
                showConsentDialog = true,
                pendingConsentAction = PendingConsentAction.VIEW_ONLY,
                approvalInstallerMode = mode,
                approvalCurrentInstaller = currentInstallerFor(mode),
            )
        }
    }

    fun dismissConsent() {
        mutableState.update {
            it.copy(
                showConsentDialog = false,
                pendingConsentAction = null,
                approvalInstallerMode = null,
                approvalCurrentInstaller = null,
            )
        }
    }

    /**
     * User confirmed the pre-run consent.
     * Persists consent, then dispatches the original pending action.
     * VIEW_ONLY closes the dialog without starting any evaluation.
     */
    fun confirmConsent() {
        val approval = state.value
        val pendingAction = approval.pendingConsentAction ?: return
        dismissConsent()
        // KMK v0.9.2: consent given for one installer is not consent for another
        if (installerChangedSince(approval)) return
        sourcePreferences.sourceEvaluationConsentGiven().set(true)
        if (pendingAction != PendingConsentAction.VIEW_ONLY) {
            requestEvaluation(pendingAction)
        }
    }

    // KMK <--

    // KMK --> v0.8.1-fix3: staleRun selects the stale/outdated reassessment queue instead of the
    // normal unassessed queue — separate candidate list, cursor slot, and fingerprint, so neither
    // queue's continuation progress can clobber the other's. See SOURCE_EVALUATION_CONTINUATION_FIX_PLAN.
    private fun launchEvaluation(
        promptHeavyCleanupAllowed: Boolean,
        isContinuation: Boolean = false,
        staleRun: Boolean = false,
        runAll: Boolean = false,
        reassessSaved: Boolean = false,
    ): Boolean {
        val s = state.value
        // KMK --> v0.8.1-fix3: stale reassessment always treats candidates as already-evaluated-but-
        // stale, regardless of the user's persisted skipAlreadyEvaluated/reEvaluateStale toggles —
        // those toggles govern the *unassessed* queue only.
        val opts = if (staleRun) {
            s.options.copy(
                promptHeavyCleanupAllowed = promptHeavyCleanupAllowed,
                skipAlreadyEvaluated = false,
                reEvaluateStale = true,
                onlyUpdatedEvaluated = false,
            )
        } else {
            s.options.copy(
                promptHeavyCleanupAllowed = promptHeavyCleanupAllowed,
                runInBatches = runAll || reassessSaved,
            )
        }
        // KMK --> v0.7.6: slice via continuation policy before passing to runner
        val allCandidates = when {
            staleRun -> s.staleCandidates
            reassessSaved -> s.savedResultsCandidates
            else -> s.candidates
        }
        val recLanguages = RecommendationSourceFilter.normalizeLanguages(
            sourcePreferences.recommendationSourceLanguages().get(),
        )
        val blockExplicit = sourcePreferences.blockExplicitPornHentaiSources().get()
        val fingerprint = SourceEvaluationContinuationPolicy.buildFilterFingerprint(
            languages = recLanguages,
            includeExplicit = opts.includeExplicitCandidates,
            skipAlreadyEvaluated = opts.skipAlreadyEvaluated,
            reEvaluateStale = opts.reEvaluateStale,
            onlyUpdatedEvaluated = opts.onlyUpdatedEvaluated,
            blockExplicit = blockExplicit,
        ) + if (staleRun) "|queue=stale" else ""
        val cursor = if (isContinuation) {
            if (staleRun) s.continuationCursorStale else s.continuationCursor
        } else {
            null
        }
        val slice = when {
            runAll -> SourceEvaluationContinuationPolicy.remainingForFullRun(allCandidates, s.continuationCursor, fingerprint, clock())
            reassessSaved -> allCandidates
            else -> SourceEvaluationContinuationPolicy.sliceForRun(
                candidates = allCandidates,
                batchSize = opts.batchSize,
                cursor = cursor,
                currentFingerprint = fingerprint,
            )
        }
        if (slice.isEmpty()) {
            if (runAll || isContinuation) {
                applyOptionsAndUpdateState()
                mutableState.update { it.copy(screenError = ScreenErrorKey.NoEligibleSources) }
            }
            return false
        }
        // KMK <--
        // KMK --> v0.7.31: C3 — persist rated count so we can detect profile changes after this run
        if (SourceEvaluationDebugFixture.shouldPersistRunBaseline(debugFixtureMode())) {
            sourcePreferences.sourceEvaluationLastRunRatingCount().set(s.currentRatedCount)
            mutableState.update { it.copy(profileChangedSinceLastEval = false) }
        }
        // KMK <--
        // KMK --> v0.6.19: launch as WorkManager foreground job so evaluation continues after leaving screen
        evaluationJobGateway.start(
            candidates = slice,
            options = opts,
            continuationMetadata = SourceEvaluationContinuationMetadata(
                fingerprint = fingerprint,
                allCandidates = allCandidates,
                isStaleRun = staleRun,
                advancesCursor = !opts.onlyUpdatedEvaluated && !reassessSaved,
                runKind = when {
                    staleRun -> SourceEvaluationRunKind.OUTDATED
                    reassessSaved -> SourceEvaluationRunKind.SAVED_RESULTS
                    runAll -> SourceEvaluationRunKind.ALL_ELIGIBLE
                    opts.onlyUpdatedEvaluated -> SourceEvaluationRunKind.UPDATED_VERSIONS
                    isContinuation -> SourceEvaluationRunKind.CONTINUED_NEW_SOURCES
                    else -> SourceEvaluationRunKind.NEW_SOURCES
                },
            ),
        )
        // KMK <--
        return true
    }

    private fun debugFixtureMode(): SourceEvaluationDebugFixtureMode =
        SourceEvaluationDebugFixture.resolveMode(
            isDebugBuild = BuildConfig.DEBUG,
            preferenceValue = sourcePreferences.evaluationFixtureFailureMode().get(),
        )
    // KMK <--

    // KMK --> v0.8.1-fix3: start or continue the stale/outdated reassessment queue. Explicit and
    // separate from startEvaluation()/continueEvaluation() (which only ever operate on the
    // unassessed queue) — see plan requirement "restart/reassess-from-beginning explicit and
    // separate from continue".
    fun startOrContinueStaleReassessment() = requestEvaluation(PendingConsentAction.STALE_REASSESSMENT)

    /**
     * KMK v0.9.2: hide "Finished checking outdated results". The saved position of the finished outdated check is
     * cleared, which is what Start over does, so it is only allowed once no outdated result is left to check.
     */
    fun dismissStaleCompletion() {
        if (state.value.staleCandidates.isNotEmpty() || !state.value.queueState.isIdle) return
        sourcePreferences.sourceEvaluationContinuationCursorStale().set("")
        mutableState.update { it.copy(continuationCursorStale = null, canContinueStale = false) }
    }

    fun restartStaleReassessment() = requestEvaluation(PendingConsentAction.RESTART_STALE_REASSESSMENT)
    // KMK <--

    fun cancelEvaluation() {
        // KMK --> v0.6.19: cancel WorkManager job; onStopped() cancels the runner
        evaluationJobGateway.cancel()
        // KMK <--
    }

    // KMK --> SEC-02 v0.7.16: trigger system uninstall prompts for extensions left behind by Shizuku/Current-mode runs
    fun cleanupPromptRequiredExtensions() {
        if (!state.value.queueState.isIdle) return
        state.value.queueState.results
            .filter { it.cleanupStatus == SourceEvaluationQueueState.CleanupStatus.PromptRequired }
            .distinctBy { it.pkgName to it.signatureHash }
            .forEach { requestCleanup(it.pkgName, it.signatureHash) }
    }

    fun dismissLeftoverExtension() {
        if (!state.value.queueState.isIdle) return
        val target = SourceEvaluationLeftover.parse(sourcePreferences.sourceEvaluationLeftoverPkg().get()).firstOrNull() ?: return
        requestCleanup(target.packageName, target.signer)
    }

    private fun requestCleanup(packageName: String, signer: String) {
        val preference = sourcePreferences.sourceEvaluationLeftoverPkg()
        val target = SourceEvaluationLeftover.parse(preference.get()).firstOrNull {
            it.packageName == packageName && (it.signer.isEmpty() || signer == it.signer)
        }
        val rejectedInstall = target?.let {
            TemporaryEvaluationLoadGate.rejectedInstall(it.packageName, it.signer, it.versionCode)
        }
        if (target != null && (target.crashInstallUpdatedAt != null || rejectedInstall != null)) {
            // Quarantined leftovers are absent from the loaded extension list. Recheck the
            // exact shared installation before offering Android's explicit removal prompt.
            screenModelScope.launch {
                try {
                    fun identity() = ExtensionLoader.readSharedInstalledIdentity(context, packageName)

                    fun matches(installed: InstalledExtensionIdentity): Boolean =
                        installed == rejectedInstall || target.matchesCrashInstall(installed)

                    val installed = identity()
                    if (installed != null && matches(installed)) {
                        requestSharedExtensionUninstall(context, packageName)
                        val removed = withTimeoutOrNull(60_000L) {
                            while (true) {
                                val current = identity()
                                if (current != null && !matches(current)) break
                                if (current == null && !context.isPackageInstalled(packageName)) break
                                delay(500)
                            }
                            true
                        }
                        if (removed != true) return@launch
                    } else if (installed == null && context.isPackageInstalled(packageName)) {
                        return@launch
                    }
                    SourceEvaluationLeftover.remove(preference, target)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    logcat(LogPriority.WARN) { "KMK SourceEvaluation: recovered install cleanup failed" }
                }
            }
            return
        }
        val current = extensionManager.installedExtensionsFlow.value
        val expected = target ?: SourceEvaluationLeftover(packageName, signer)
        val installed = current.firstOrNull { expected.matches(it.pkgName, it.signatureHash, it.versionCode) }
        if (installed == null) {
            val replaced = current.any { it.pkgName == packageName }
            if (target != null && (replaced || !context.isPackageInstalled(packageName))) {
                SourceEvaluationLeftover.remove(preference, target)
            }
            return
        }
        extensionManager.uninstallExtension(installed)
        screenModelScope.launch {
            val removed = withTimeoutOrNull(60_000L) {
                extensionManager.installedExtensionsFlow.first { extensions ->
                    extensions.none { it.pkgName == packageName } &&
                        (!installed.isShared || !context.isPackageInstalled(packageName))
                }
            } != null
            if (!removed) return@launch

            target?.let { SourceEvaluationLeftover.remove(preference, it) }
            mutableState.update { current ->
                current.copy(
                    queueState = current.queueState.copy(
                        results = current.queueState.results.map {
                            if (it.pkgName == packageName && it.signatureHash == installed.signatureHash) {
                                it.copy(cleanupStatus = SourceEvaluationQueueState.CleanupStatus.NotNeeded)
                            } else {
                                it
                            }
                        },
                    ),
                )
            }
        }
    }
    // KMK <--

    fun resetEvaluation() {
        // KMK --> v0.6.19: clear job state singleton on reset
        evaluationJobGateway.reset()
        // KMK <--
        mutableState.update { it.copy(queueState = SourceEvaluationQueueState()) }
    }

    // KMK v0.8.10-fix5 -->
    /**
     * Source-runtime health diagnostics and recovery actions. Offers only actions that are possible
     * for the current issue and never silently uninstalls, reinstalls, or permanently blocks an
     * extension.
     */
    fun showRuntimeHealthDialog() {
        mutableState.update { it.copy(showRuntimeHealthDialog = true) }
    }

    fun dismissRuntimeHealthDialog() {
        mutableState.update { it.copy(showRuntimeHealthDialog = false) }
    }

    /** Clears the process-lifetime runtime failure for [sourceId] so the next request tries again. */
    fun retryRuntimeHealthSource(sourceId: Long) {
        SourceRuntimeFailureRegistry.clear(sourceId)
    }

    fun updateRuntimeHealthExtension(pkgName: String) =
        runExtensionAction(ExtensionActionKind.UPDATE, pkgName)

    fun installEvaluatedSource(pkgName: String, signatureHash: String) =
        runExtensionAction(ExtensionActionKind.INSTALL, pkgName, signatureHash)

    fun reinstallRuntimeHealthExtension(pkgName: String) =
        runExtensionAction(ExtensionActionKind.REINSTALL, pkgName)

    fun dismissExtensionActionFeedback() {
        mutableState.update { it.copy(extensionActionFeedback = null) }
    }

    fun retryExtensionAction() {
        val action = state.value.extensionActionFeedback ?: return
        runExtensionAction(action.kind, action.packageName, action.signer)
    }

    private fun runExtensionAction(kind: ExtensionActionKind, packageName: String, signer: String? = null) {
        val current = state.value
        if (packageName in current.installingPkgNames) return
        val installed = extensionManager.installedExtensionsFlow.value.find { it.pkgName == packageName }
        val expectedSigner = signer ?: installed?.signatureHash
        val available = extensionManager.availableExtensionsFlow.value.filter {
            it.pkgName == packageName && (expectedSigner == null || it.signatureHash == expectedSigner)
        }.singleOrNull()
        val eligible = when (kind) {
            ExtensionActionKind.UPDATE -> installed?.hasUpdate == true && installed.signatureHash == expectedSigner
            ExtensionActionKind.INSTALL ->
                installed == null &&
                    current.blockedPackages.none { it.pkgName == packageName } &&
                    current.unsafeSources.none { it.extensionPkgName == packageName && it.signatureHash == expectedSigner }
            ExtensionActionKind.REINSTALL -> installed == null || installed.signatureHash == expectedSigner
        }
        if (!eligible || available == null) {
            mutableState.update {
                it.copy(extensionActionFeedback = ExtensionActionFeedback(kind, packageName, expectedSigner, succeeded = false))
            }
            return
        }

        mutableState.update { it.copy(installingPkgNames = it.installingPkgNames + packageName, extensionActionFeedback = null) }
        screenModelScope.launch {
            val succeeded = try {
                val terminal = withTimeoutOrNull(90_000L) {
                    extensionManager.installAndRecordUserInitiated(
                        available,
                        if (kind == ExtensionActionKind.UPDATE) exh.util.PackageOperationKind.UPDATE else exh.util.PackageOperationKind.INSTALL,
                    ) { sourcePreferences.evaluationMode().get() }
                }
                if (terminal == null) extensionManager.cancelInstallUpdateExtension(available)
                terminal == InstallStep.Installed
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            } finally {
                mutableState.update { it.copy(installingPkgNames = it.installingPkgNames - packageName) }
            }
            mutableState.update {
                it.copy(extensionActionFeedback = ExtensionActionFeedback(kind, packageName, available.signatureHash, succeeded))
            }
        }
    }

    // KMK Confirmed Blocker Remediation Phase 5: previously fire-and-forget with no completion
    // signal at all, so uninstall was entirely unrepresented in Action History (a real, unsafe-by-
    // omission gap -- not a fake Undo, but a silent one). Now verifies removal via
    // extensionManager.installedExtensionsFlow before recording a non-undoable event -- see
    // exh.util.verifyAndRecordUninstall's doc for why the event is never recorded on the mere fact
    // that uninstall was requested.
    fun uninstallRuntimeHealthExtension(pkgName: String) {
        val installedExt = extensionManager.installedExtensionsFlow.value.find { it.pkgName == pkgName }
            ?: return
        extensionManager.uninstallExtension(installedExt)
        screenModelScope.launch {
            exh.util.verifyAndRecordUninstall(
                installedPackageNames = extensionManager.installedExtensionsFlow.map { installed -> installed.map { it.pkgName } },
                pkgName = pkgName,
                isEvaluationModeEnabled = { sourcePreferences.evaluationMode().get() },
                // KMK Confirmed Blocker Remediation Corrective Completion Plan V2 2026-07-29: typed
                // receipt identity for a future reinstall follow-up -- see ExtensionsScreenModel's
                // uninstallExtension() for the same pattern.
                signatureHash = installedExt.signatureHash,
                versionCode = installedExt.versionCode,
            )
        }
    }

    /** User-confirmed: blocks [pkgName] from loading again, using the existing unsafe-package store. */
    fun disableRuntimeHealthExtension(pkgName: String) {
        val installedExt = extensionManager.installedExtensionsFlow.value.find { it.pkgName == pkgName }
        screenModelScope.launch {
            val now = clock()
            upsertUnsafeExtensionPackage.await(
                UnsafeExtensionPackage(
                    pkgName = pkgName,
                    extensionName = installedExt?.name,
                    reason = "Repeated source-runtime failure (extension incompatible or missing a dependency)",
                    source = "manual",
                    removable = true,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        }
    }
    // KMK <--

    // KMK v0.8.10 -->
    /**
     * Called when the Source Evaluation screen is left (Composable dispose). If the run reached a
     * terminal status, this clears it exactly like [resetEvaluation] so the "Evaluation completed"
     * summary card does not persist stale across future visits -- see
     * [SourceEvaluationCompletionLifecyclePolicy]'s class doc. A still-Running/Cancelling job is left
     * completely untouched: it keeps reporting progress via the same background-job singleton as
     * before, exactly as v0.6.19 intended.
     */
    fun clearCompletionOnLeave() {
        val queue = evaluationJobGateway.queueState.value ?: return
        if (SourceEvaluationCompletionLifecyclePolicy.shouldClearOnLeave(queue.status) && !queue.hasWarnings) {
            resetEvaluation()
        }
    }
    // KMK <--

    // KMK --> v0.6.15: three-step clear (request → confirm/dismiss) to prevent accidental deletion
    fun requestClearAllEvaluations() {
        mutableState.update { it.copy(showClearEvaluationsDialog = true) }
    }

    fun dismissClearAllEvaluations() {
        mutableState.update { it.copy(showClearEvaluationsDialog = false) }
    }

    fun confirmClearAllEvaluations() {
        mutableState.update { it.copy(showClearEvaluationsDialog = false) }
        screenModelScope.launch {
            try {
                clearSourceEvaluations.await()
                recordDataClearedEventIfEligible()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR) { "KMK SourceEvaluation: clearEvaluations failed" }
            }
        }
    }
    // KMK <--

    // KMK --> v0.6.15: sort mode for past evaluation results
    fun setResultSortMode(mode: SourceEvaluationResultList.SortMode) {
        mutableState.update { it.copy(resultSortMode = mode) }
    }
    // KMK <--

    // KMK --> v0.7.6: continuation and display filter actions

    fun continueEvaluation() = requestEvaluation(PendingConsentAction.CONTINUE_EVALUATION)

    fun setShowInstalled(show: Boolean) {
        mutableState.update { it.copy(showInstalled = show) }
        applyDisplayFilter()
    }

    private fun applyDisplayFilter() {
        val s = state.value
        val result = SourceEvaluationDisplayFilter.filter(
            evaluations = s.evaluations,
            installedExtensionKeys = s.installedExtensionKeys,
            showInstalled = s.showInstalled,
            // KMK v0.8.1-fix4
            qualityDislikedExtensionKeys = s.qualityDislikedSourceKeys,
            showSourceQualityDisliked = s.showSourceQualityDisliked,
        )
        mutableState.update {
            it.copy(
                filteredEvaluations = result.visible,
                hiddenInstalledCount = result.hiddenInstalledCount,
                hiddenSourceQualityCount = result.hiddenSourceQualityCount, // KMK v0.8.1-fix4
            )
        }
    }

    // KMK v0.8.1-fix4: source/library-quality actions on Source Evaluation rows -- separate axis
    // from recommendation-behavior dislike. History is preserved (no row deletion); marked rows are
    // hidden from future candidate pools and, by default, from the past-results list (recoverable
    // via setShowSourceQualityDisliked(true)).

    fun setShowSourceQualityDisliked(show: Boolean) {
        mutableState.update { it.copy(showSourceQualityDisliked = show) }
        applyDisplayFilter()
    }

    private fun currentSourceQualityState(): exh.recs.sourceprefs.SourceQualityMarkPolicy.State =
        exh.recs.sourceprefs.SourceQualityMarkPolicy.State(
            liked = exh.recs.sourceprefs.RecommendationSourcePreferenceStore.parse(sourcePreferences.likedSourceQualityKeys().get()),
            disliked = exh.recs.sourceprefs.RecommendationSourcePreferenceStore.parse(sourcePreferences.dislikedSourceQualityKeys().get()),
            explicit = exh.recs.sourceprefs.RecommendationSourcePreferenceStore.parse(sourcePreferences.explicitSourceQualityKeys().get()),
        )

    private fun writeSourceQualityState(state: exh.recs.sourceprefs.SourceQualityMarkPolicy.State) {
        sourcePreferences.likedSourceQualityKeys().set(
            exh.recs.sourceprefs.RecommendationSourcePreferenceStore.serialize(state.liked),
        )
        sourcePreferences.dislikedSourceQualityKeys().set(
            exh.recs.sourceprefs.RecommendationSourcePreferenceStore.serialize(state.disliked),
        )
        sourcePreferences.explicitSourceQualityKeys().set(
            exh.recs.sourceprefs.RecommendationSourcePreferenceStore.serialize(state.explicit),
        )
    }

    private fun journalSourceQualityChange(
        previous: exh.recs.sourceprefs.SourceQualityMarkPolicy.State,
        next: exh.recs.sourceprefs.SourceQualityMarkPolicy.State,
        identityKey: String,
    ) {
        if (previous == next) return
        exh.util.PreferenceUndoJournal.record(
            exh.util.PreferenceUndoEntry(
                id = exh.util.PreferenceUndoEntry.newId(),
                timestamp = clock(),
                actionType = exh.util.PreferenceJournalActionType.SOURCE_QUALITY_MARK,
                identityKey = identityKey,
                previousValue = previous,
                expectedPostValue = next,
                readCurrent = ::currentSourceQualityState,
                restore = ::writeSourceQualityState,
            ),
        )
    }

    private fun applySourceQualityMark(evaluation: SourceEvaluation, poor: Boolean) {
        val key = "a|${evaluation.extensionKey}"
        val likedPref = sourcePreferences.likedSourceQualityKeys()
        val dislikedPref = sourcePreferences.dislikedSourceQualityKeys()
        val explicitPref = sourcePreferences.explicitSourceQualityKeys()
        val current = exh.recs.sourceprefs.SourceQualityMarkPolicy.State(
            liked = exh.recs.sourceprefs.RecommendationSourcePreferenceStore.parse(likedPref.get()),
            disliked = exh.recs.sourceprefs.RecommendationSourcePreferenceStore.parse(dislikedPref.get()),
            explicit = exh.recs.sourceprefs.RecommendationSourcePreferenceStore.parse(explicitPref.get()),
        )
        val next = if (poor) {
            exh.recs.sourceprefs.SourceQualityMarkPolicy.markPoor(current, key)
        } else {
            exh.recs.sourceprefs.SourceQualityMarkPolicy.markExplicit(current, key)
        }
        likedPref.set(exh.recs.sourceprefs.RecommendationSourcePreferenceStore.serialize(next.liked))
        dislikedPref.set(exh.recs.sourceprefs.RecommendationSourcePreferenceStore.serialize(next.disliked))
        explicitPref.set(exh.recs.sourceprefs.RecommendationSourcePreferenceStore.serialize(next.explicit))
        journalSourceQualityChange(current, next, key)
        mutableState.update { it.copy(qualityDislikedSourceKeys = next.disliked, qualityExplicitSourceKeys = next.explicit) }
        applyDisplayFilter()
        applyOptionsAndUpdateState()
    }

    fun markSourceQualityPoor(evaluation: SourceEvaluation) = applySourceQualityMark(evaluation, poor = true)

    fun markSourceQualityExplicit(evaluation: SourceEvaluation) = applySourceQualityMark(evaluation, poor = false)

    fun clearSourceQualityMark(evaluation: SourceEvaluation, extensionWide: Boolean) {
        val likedPref = sourcePreferences.likedSourceQualityKeys()
        val dislikedPref = sourcePreferences.dislikedSourceQualityKeys()
        val explicitPref = sourcePreferences.explicitSourceQualityKeys()
        val current = exh.recs.sourceprefs.SourceQualityMarkPolicy.State(
            liked = exh.recs.sourceprefs.RecommendationSourcePreferenceStore.parse(likedPref.get()),
            disliked = exh.recs.sourceprefs.RecommendationSourcePreferenceStore.parse(dislikedPref.get()),
            explicit = exh.recs.sourceprefs.RecommendationSourcePreferenceStore.parse(explicitPref.get()),
        )
        val key = exh.recs.sourceprefs.RecommendationSourcePreferenceStore.availableKey(
            evaluation.signatureHash,
            evaluation.extensionPkgName,
            if (extensionWide) null else evaluation.sourceId,
        )
        val next = exh.recs.sourceprefs.SourceQualityMarkPolicy.clear(current, key)
        if (next == current) return
        likedPref.set(exh.recs.sourceprefs.RecommendationSourcePreferenceStore.serialize(next.liked))
        dislikedPref.set(exh.recs.sourceprefs.RecommendationSourcePreferenceStore.serialize(next.disliked))
        explicitPref.set(exh.recs.sourceprefs.RecommendationSourcePreferenceStore.serialize(next.explicit))
        journalSourceQualityChange(current, next, key)
        mutableState.update { it.copy(qualityDislikedSourceKeys = next.disliked, qualityExplicitSourceKeys = next.explicit) }
        applyDisplayFilter()
        applyOptionsAndUpdateState()
    }
    // KMK <--

    // KMK --> v0.7.6: load rec-quality fits into state for display
    private fun loadRecommendationFits() {
        screenModelScope.launch {
            try {
                val fits = getSourceRecommendationFit.awaitAll()
                val fitsByKey = fits.associateBy { it.evaluationKey }
                // KMK --> v0.7.13: compute diagnostics summary whenever fits are refreshed
                val diagnostics = SourceRecommendationQualityDiagnostics.compute(
                    state.value.evaluations,
                    fitsByKey,
                )
                // KMK <--
                mutableState.update {
                    it.copy(
                        recommendationFitsByEvalKey = fitsByKey,
                        recQualityDiagnostics = diagnostics,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) { "KMK SourceEvaluation: failed to load recommendation fits" }
            }
        }
    }
    // KMK <--

    // KMK --> v0.7.7: evaluate recommendation quality for promising sources from this screen
    // KMK --> v0.7.42-fix2: reCheckAll now targets missing + outdated + checked (all eligible rows),
    // matching the plan's "Recheck all is the only action targeting all eligible rows" requirement —
    // previously it targeted missing + checked only, silently skipping outdated rows because the
    // pre-fix2 queue conflated missing and outdated into one bucket.
    fun evaluateRecommendationQualityForPromising(reCheckAll: Boolean = false) {
        val s = state.value
        val queue = SourceRecommendationQualityQueue.compute(s.evaluations, s.recommendationFitsByEvalKey)
        val targets = if (reCheckAll) {
            queue.missingPromising + queue.outdatedPromising + queue.checkedPromising
        } else {
            queue.missingPromising
        }
        startRecQualityJob(targets)
    }
    // KMK <--

    // KMK --> v0.7.42-fix2: targeted recheck for stale-only fits — distinct from the normal "missing
    // only" check and from "Recheck all". Never touches missing or current rows.
    fun recheckOutdatedRecommendationQuality() {
        val s = state.value
        val queue = SourceRecommendationQualityQueue.compute(s.evaluations, s.recommendationFitsByEvalKey)
        startRecQualityJob(queue.outdatedPromising)
    }
    // KMK <--

    // KMK --> v0.7.43: enqueue SourceRecommendationQualityJob (WorkManager) instead of running the
    // probe loop in screenModelScope, so the check survives navigating away from this screen. Guards
    // concurrency (recQualityRunning), empty targets, and conflict with a running full Source
    // Evaluation job (both may temporarily install extensions and must not overlap).
    private fun startRecQualityJob(targets: List<SourceEvaluation>) {
        if (state.value.recQualityRunning) return
        if (targets.isEmpty()) return
        val qualityConflict = SourceRecommendationQualityJobConflictPolicy.conflictFor(
            starting = ScreenErrorKey.ActiveJobKind.RECOMMENDATION_QUALITY,
            sourceEvaluationRunning = evaluationJobGateway.isRunning(),
            recommendationQualityRunning = false,
        )
        if (qualityConflict != null) {
            mutableState.update { it.copy(screenError = ScreenErrorKey.JobConflict(qualityConflict)) }
            return
        }

        SourceRecommendationQualityJobState.pendingTargets = targets
        SourceRecommendationQualityJobState.activeQueueState.value = SourceRecommendationQualityQueueState(
            status = SourceRecommendationQualityQueueState.Status.Running,
            totalCount = targets.size,
        )
        SourceRecommendationQualityJob.start(context, state.value.options.installerMode)
    }
    // KMK <--

    // KMK --> v0.7.43: cancel a running background For You compatibility check
    fun cancelRecommendationQualityCheck() {
        SourceRecommendationQualityJob.cancel(context)
        SourceRecommendationQualityJobState.activeQueueState.value =
            SourceRecommendationQualityJobState.activeQueueState.value
                ?.copy(status = SourceRecommendationQualityQueueState.Status.Cancelled)
                ?: SourceRecommendationQualityQueueState(status = SourceRecommendationQualityQueueState.Status.Cancelled)
    }
    // KMK <--

    private fun updateContinuationCursor() {
        screenModelScope.launch {
            try {
                val s = state.value
                val completedKeys = evaluationJobGateway.lastCompletedCandidateKeys
                if (completedKeys.isEmpty()) return@launch
                val continuationMetadata = evaluationJobGateway.continuationMetadata ?: return@launch
                if (!continuationMetadata.advancesCursor) return@launch
                val fingerprint = continuationMetadata.fingerprint
                // KMK --> v0.8.1-fix3: route to the stale-queue cursor slot when this run was a
                // stale/outdated reassessment batch, so it never overwrites the unassessed cursor.
                val staleRun = continuationMetadata.isStaleRun
                val allCandidates = continuationMetadata.allCandidates
                val priorCursor = if (staleRun) s.continuationCursorStale else s.continuationCursor
                val newCursor = SourceEvaluationContinuationPolicy.advanceCursor(
                    current = priorCursor,
                    completedKeys = completedKeys,
                    allCandidates = allCandidates,
                    currentFingerprint = fingerprint,
                )
                val serialized = SourceEvaluationContinuationPolicy.serialize(newCursor)
                if (staleRun) {
                    sourcePreferences.sourceEvaluationContinuationCursorStale().set(serialized)
                } else {
                    sourcePreferences.sourceEvaluationContinuationCursor().set(serialized)
                }

                val recLanguages = RecommendationSourceFilter.normalizeLanguages(
                    sourcePreferences.recommendationSourceLanguages().get(),
                )
                val blockExplicit = sourcePreferences.blockExplicitPornHentaiSources().get()
                val currentFingerprint = if (staleRun) {
                    fingerprint
                } else {
                    SourceEvaluationContinuationPolicy.buildFilterFingerprint(
                        languages = recLanguages,
                        includeExplicit = s.options.includeExplicitCandidates,
                        skipAlreadyEvaluated = s.options.skipAlreadyEvaluated,
                        reEvaluateStale = s.options.reEvaluateStale,
                        onlyUpdatedEvaluated = s.options.onlyUpdatedEvaluated,
                        blockExplicit = blockExplicit,
                    )
                }
                mutableState.update {
                    val currentCandidates = if (staleRun) it.staleCandidates else it.candidates
                    val canContinue = SourceEvaluationContinuationPolicy.canContinue(
                        candidates = currentCandidates,
                        cursor = newCursor,
                        currentFingerprint = currentFingerprint,
                        now = clock(),
                    )
                    val remaining = SourceEvaluationContinuationPolicy.remainingCount(
                        candidates = currentCandidates,
                        cursor = newCursor,
                        currentFingerprint = currentFingerprint,
                        now = clock(),
                    )
                    if (staleRun) {
                        it.copy(
                            continuationCursorStale = newCursor,
                            canContinueStale = canContinue,
                            remainingStaleCandidateCount = remaining,
                        )
                    } else {
                        it.copy(
                            continuationCursor = newCursor,
                            canContinue = canContinue,
                            remainingCandidateCount = remaining,
                            runAllCandidateCount = SourceEvaluationContinuationPolicy.remainingForFullRun(
                                it.candidates,
                                newCursor,
                                currentFingerprint,
                                clock(),
                            ).size,
                        )
                    }
                }
                // KMK <--
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) { "KMK SourceEvaluation: failed to update cursor" }
            }
        }
    }
    // KMK <--

    // KMK --> v0.6.20: reassessment + management controls

    private fun updateReassessmentBaseline() {
        screenModelScope.launch {
            try {
                val allTastes = getMangaTaste.awaitAll()
                val now = clock()
                sourcePreferences.sourceEvaluationLastReassessmentRatingCount().set(allTastes.size)
                sourcePreferences.sourceEvaluationLastReassessmentAt().set(now)
                mutableState.update {
                    it.copy(
                        currentRatedCount = allTastes.size,
                        reassessmentBaselineCount = allTastes.size,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) { "KMK SourceEvaluation: failed to update reassessment baseline" }
            }
        }
    }

    // KMK v0.8.14 -->
    fun toggleSetupOptions() {
        mutableState.update { it.copy(showSetupOptions = !it.showSetupOptions) }
    }

    fun toggleInstallerDetails() {
        mutableState.update { it.copy(showInstallerDetails = !it.showInstallerDetails) }
    }
    // KMK <--

    // KMK --> v0.6.16: crash quarantine screen actions

    fun clearScreenError() {
        mutableState.update { it.copy(screenError = null) } // KMK v0.7.18
    }

    fun showUnsafeSourcesDialog() {
        mutableState.update { it.copy(showUnsafeSourcesDialog = true) }
    }

    fun dismissUnsafeSourcesDialog() {
        mutableState.update { it.copy(showUnsafeSourcesDialog = false) }
    }

    fun requestClearUnsafeSources() {
        mutableState.update { it.copy(showClearUnsafeDialog = true) }
    }

    fun dismissClearUnsafeDialog() {
        mutableState.update { it.copy(showClearUnsafeDialog = false) }
    }

    fun confirmClearUnsafeSources() {
        mutableState.update { it.copy(showClearUnsafeDialog = false, showUnsafeSourcesDialog = false) }
        screenModelScope.launch {
            try {
                clearSourceEvaluationUnsafe.await()
                recordDataClearedEventIfEligible()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR) { "KMK SourceEvaluation: clearUnsafe failed" }
            }
        }
    }

    fun deleteUnsafeSource(key: String) {
        screenModelScope.launch {
            try {
                deleteSourceEvaluationUnsafe.await(key)
                recordDataClearedEventIfEligible()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR) { "KMK SourceEvaluation: deleteUnsafe failed" }
            }
        }
    }

    // KMK --> v0.6.18: package-level blocked extension actions

    fun showBlockedPackagesDialog() {
        mutableState.update { it.copy(showBlockedPackagesDialog = true) }
    }

    fun dismissBlockedPackagesDialog() {
        mutableState.update { it.copy(showBlockedPackagesDialog = false) }
    }

    fun requestClearBlockedPackages() {
        mutableState.update { it.copy(showClearBlockedPackagesDialog = true) }
    }

    fun dismissClearBlockedPackagesDialog() {
        mutableState.update { it.copy(showClearBlockedPackagesDialog = false) }
    }

    fun confirmClearBlockedPackages() {
        mutableState.update { it.copy(showClearBlockedPackagesDialog = false, showBlockedPackagesDialog = false) }
        screenModelScope.launch {
            try {
                clearUnsafeExtensionPackages.await()
                recordDataClearedEventIfEligible()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR) { "KMK SourceEvaluation: clearBlockedPackages failed" }
            }
        }
    }

    fun allowBlockedPackage(pkgName: String) {
        screenModelScope.launch {
            try {
                deleteUnsafeExtensionPackage.await(pkgName)
                recordDataClearedEventIfEligible()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR) { "KMK SourceEvaluation: allowBlockedPackage failed" }
            }
        }
    }

    private fun recordDataClearedEventIfEligible() {
        if (SourceEvaluationHistoryPolicy.shouldRecordDataClearedEvent(
                operationSucceeded = true,
            )
        ) {
            NonUndoableEventJournal.record(
                NonUndoableEvent(
                    id = NonUndoableEvent.newId(),
                    timestamp = clock(),
                    eventType = NonUndoableEventType.SOURCE_EVALUATION_DATA_CLEARED,
                ),
            )
        }
    }
    // KMK <--

    fun copyDiagnosticsToClipboard() {
        val s = state.value
        val text = SourceEvaluationDiagnosticsBuilder.build(
            kmkVersion = KmkRecsReleaseNotes.VERSION_NAME,
            installerMode = s.options.installerMode.name,
            batchSize = s.options.batchSize,
            skipAlreadyEvaluated = s.options.skipAlreadyEvaluated,
            includeExplicit = s.options.includeExplicitCandidates,
            candidateCount = s.candidates.size,
            evalResultCount = s.evaluations.size,
            unsafeCount = s.unsafeSources.size,
            unsafeHiddenCount = s.candidateDiagnostics.unsafeHiddenCount,
            // KMK --> v0.6.18
            blockedPackageCount = s.blockedPackages.size,
            dcmIsStaticallyBlocked = eu.kanade.tachiyomi.extension.util.KnownUnsafeExtensionPackages.isKnownUnsafe(
                eu.kanade.tachiyomi.extension.util.KnownUnsafeExtensionPackages.DIGITAL_COMIC_MUSEUM.pkgName,
            ),
            // KMK <--
            queuePhase = s.queueState.currentPhase?.name ?: "Idle",
            currentExtension = s.queueState.currentExtensionName,
            currentSource = s.queueState.currentSourceName,
            shizukuInstalled = s.shizukuState.installed,
            shizukuBinderAlive = s.shizukuState.binderAlive,
            shizukuPermGranted = s.shizukuState.permissionGranted,
            lastError = s.queueState.errorMessage,
            lastProbeMarker = null,
            evaluationModeEnabled = sourcePreferences.evaluationMode().get(),
        )
        context.copyToClipboard("Source Evaluation Diagnostics", text)
    }

    // KMK <--

    // KMK --> v0.6.11: Shizuku temporary-use actions

    /**
     * Use Shizuku for the next check started on this page only. KMK v0.9.2: the installer in settings, which the other
     * pages share, is unchanged, and consent is asked again as for any non-Private installer.
     */
    fun useShizukuForEvaluation() {
        val shizuku = SourceEvaluationInstallerPolicy.InstallerMode.SHIZUKU
        mutableState.update { it.copy(options = it.options.copy(installerMode = shizuku), oneRunInstallerMode = shizuku) }
        resetConsentFor(shizuku)
        refreshInstallerPolicy()
    }

    /**
     * Switch Source Evaluation away from Shizuku to a safe fallback.
     * Prefers PRIVATE when available, otherwise CURRENT.
     * Does NOT change the global extension installer preference.
     */
    fun stopUsingShizukuForEvaluation() {
        // KMK v0.9.2: stopping a one-run choice just goes back to the installer in settings
        if (state.value.oneRunInstallerMode != null) {
            endOneRunInstaller()
            return
        }
        val privateAvailable = BasePreferences.ExtensionInstaller.PRIVATE in
            basePreferences.extensionInstaller.entries
        val fallback = ShizukuSetupHelper.stopUsingFallbackMode(privateAvailable)
        applySettingsInstallerMode(fallback)
    }

    /** Open the Shizuku download/setup page. */
    fun openShizukuSetup() {
        ShizukuSetupHelper.openDownload(context)
    }

    /**
     * Open the installed Shizuku app; falls back to setup/download page if not installed.
     */
    fun openShizukuApp() {
        val opened = ShizukuSetupHelper.openApp(context)
        if (!opened) ShizukuSetupHelper.openDownload(context)
    }

    /**
     * Launch Android's uninstall confirmation for Shizuku.
     * Does nothing if evaluation is currently running.
     * After the intent is dispatched, refresh Shizuku/policy state.
     */
    fun uninstallShizuku() {
        if (state.value.queueState.isRunning) return
        ShizukuSetupHelper.openUninstall(context)
        // Refresh after dispatch; actual uninstall outcome is unknown until user returns
        refreshInstallerPolicy()
    }

    /** Re-read Shizuku state and recompute policy. Call after returning from Shizuku setup. */
    fun refreshShizukuState() {
        refreshInstallerPolicy()
    }

    // KMK <--

    // KMK --> v0.6.12: apply option-based candidate filters reactively
    private fun applyOptionsAndUpdateState() {
        val pool = lastCandidatePool.value ?: return
        val opts = state.value.options
        val now = clock()
        val result = SourceEvaluationCandidateFilter.applyOptions(
            pool = pool,
            includeExplicit = opts.includeExplicitCandidates,
            skipAlreadyEvaluated = opts.skipAlreadyEvaluated,
            reEvaluateStale = opts.reEvaluateStale,
            now = now,
            // KMK --> v0.7.4
            onlyUpdatedEvaluated = opts.onlyUpdatedEvaluated,
            // KMK <--
        )
        // KMK --> v0.7.4: compute how many eligible evaluated extensions have a newer available version
        val updatedCount = SourceEvaluationCandidateFilter.applyOptions(
            pool = pool,
            includeExplicit = opts.includeExplicitCandidates,
            skipAlreadyEvaluated = false,
            reEvaluateStale = false,
            now = now,
            onlyUpdatedEvaluated = true,
        ).candidates.size
        // KMK <--
        // KMK --> v0.7.6: compute canContinue and remaining count
        val recLanguages = RecommendationSourceFilter.normalizeLanguages(
            sourcePreferences.recommendationSourceLanguages().get(),
        )
        val blockExplicit = sourcePreferences.blockExplicitPornHentaiSources().get()
        val fingerprint = SourceEvaluationContinuationPolicy.buildFilterFingerprint(
            languages = recLanguages,
            includeExplicit = opts.includeExplicitCandidates,
            skipAlreadyEvaluated = opts.skipAlreadyEvaluated,
            reEvaluateStale = opts.reEvaluateStale,
            onlyUpdatedEvaluated = opts.onlyUpdatedEvaluated,
            blockExplicit = blockExplicit,
        )
        val currentCursor = state.value.continuationCursor
        val canContinue = SourceEvaluationContinuationPolicy.canContinue(result.candidates, currentCursor, fingerprint)
        val remaining = SourceEvaluationContinuationPolicy.remainingCount(result.candidates, currentCursor, fingerprint)
        // KMK <--

        // KMK --> v0.8.1-fix3: compute the stale/outdated reassessment queue independently of the
        // unassessed-queue options above — see SourceEvaluationCandidateQueuePolicy doc.
        // KMK v0.8.15-fix1: actionable-only -- see SourceEvaluationCandidateQueuePolicy.staleCandidates
        // doc for the root-cause this closes.
        val staleCandidates = SourceEvaluationCandidateQueuePolicy.staleCandidates(
            pool,
            now,
            includeExplicit = opts.includeExplicitCandidates,
        )
        val staleFingerprint = SourceEvaluationContinuationPolicy.buildFilterFingerprint(
            languages = recLanguages,
            includeExplicit = opts.includeExplicitCandidates,
            skipAlreadyEvaluated = false,
            reEvaluateStale = true,
            onlyUpdatedEvaluated = false,
            blockExplicit = blockExplicit,
        ) + "|queue=stale"
        val currentCursorStale = state.value.continuationCursorStale
        val canContinueStale = SourceEvaluationContinuationPolicy.canContinue(staleCandidates, currentCursorStale, staleFingerprint)
        val remainingStale = SourceEvaluationContinuationPolicy.remainingCount(staleCandidates, currentCursorStale, staleFingerprint)
        // KMK <--

        // KMK v0.8.8: root-cause fix for "visible Outdated rows but Continue reassessing outdated
        // reports zero candidates" — see SourceEvaluationOutdatedReconciliation's class doc for the
        // full traced pipeline and confirmed cause. Reconciles the display-only "Outdated" row
        // classification against actual candidate-pool eligibility so the UI can explain a
        // zero-candidate outdated queue truthfully instead of it looking like a silent failure.
        val outdatedReconciliation = SourceEvaluationOutdatedReconciliation.reconcile(
            allEvaluations = state.value.evaluations,
            pool = pool,
            now = now,
            includeExplicit = opts.includeExplicitCandidates,
        )

        // KMK --> v0.7.18: warn when candidates empty AND available extensions list is also empty
        val repoUnavailable = result.candidates.isEmpty() &&
            pool.allEligible.isEmpty() &&
            extensionManager.availableExtensionsFlow.value.isEmpty()
        // KMK <--

        mutableState.update { s ->
            s.copy(
                candidates = result.candidates,
                savedResultsCandidates = SourceEvaluationCandidateFilter.savedResultsCandidates(
                    pool,
                    opts.includeExplicitCandidates,
                    now,
                ),
                runAllCandidateCount = SourceEvaluationContinuationPolicy.remainingForFullRun(
                    result.candidates,
                    currentCursor,
                    fingerprint,
                    now,
                ).size,
                isLoadingCandidates = false,
                candidateDiagnostics = CandidateDiagnostics(
                    totalEligible = pool.allEligible.size,
                    evaluatedHiddenCount = result.evaluatedHiddenCount,
                    explicitHiddenCount = result.explicitHiddenCount,
                    dislikedHiddenCount = pool.dislikedHiddenCount,
                    // KMK --> v0.6.16: crash quarantine
                    unsafeHiddenCount = pool.unsafeHiddenCount,
                    // KMK <--
                ),
                // KMK --> v0.7.4
                updatedEvaluatedExtensionCount = updatedCount,
                // KMK <--
                // KMK --> v0.7.6: continuation state
                canContinue = canContinue,
                remainingCandidateCount = remaining,
                // KMK <--
                // KMK --> v0.8.1-fix3: stale/outdated reassessment queue state
                staleCandidates = staleCandidates,
                canContinueStale = canContinueStale,
                remainingStaleCandidateCount = remainingStale,
                // KMK <--
                // KMK v0.8.8
                outdatedReconciliation = outdatedReconciliation,
                // KMK --> v0.7.18
                repoUnavailableWarning = repoUnavailable && s.screenError == null,
                // KMK <--
            )
        }
        // KMK --> v0.7.6: reapply display filter when candidates/evaluations change
        applyDisplayFilter()
        // KMK <--
    }
    // KMK <--

    private fun refreshInstallerPolicy() {
        val mode = state.value.options.installerMode
        val currentInstaller = basePreferences.extensionInstaller.get()
        val privateAvailable = BasePreferences.ExtensionInstaller.PRIVATE in
            basePreferences.extensionInstaller.entries

        // KMK --> v0.6.11: read real Shizuku state instead of hardcoded false values
        val shizukuState = readShizukuState()
        // KMK <--

        val policy = SourceEvaluationInstallerPolicy.validate(
            mode = mode,
            currentGlobalInstaller = currentInstaller,
            privateAvailable = privateAvailable,
            shizukuInstalled = shizukuState.installed,
            shizukuBinderAlive = shizukuState.binderAlive,
            shizukuPermissionGranted = shizukuState.permissionGranted,
        )
        // KMK --> v0.6.13: expose privateAvailable for dialog actions and Shizuku card
        // KMK --> v0.6.19: auto-show Shizuku card when SHIZUKU mode or CURRENT+global Shizuku
        val autoShowShizuku = mode == SourceEvaluationInstallerPolicy.InstallerMode.SHIZUKU ||
            (
                mode == SourceEvaluationInstallerPolicy.InstallerMode.CURRENT &&
                    currentInstaller == BasePreferences.ExtensionInstaller.SHIZUKU
                )
        mutableState.update { s ->
            s.copy(
                installerPolicy = policy,
                shizukuState = shizukuState,
                privateAvailable = privateAvailable,
                showShizukuSetup = s.showShizukuSetup || autoShowShizuku,
            )
        }
        // KMK <--
    }
}
// KMK <--
