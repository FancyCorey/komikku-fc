package exh.validation.route

import android.content.Context
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import exh.recs.evaluation.EvaluationCandidate
import exh.recs.evaluation.ScreenErrorKey
import exh.recs.evaluation.ShizukuSetupHelper
import exh.recs.evaluation.SourceEvaluationCandidateFilter
import exh.recs.evaluation.SourceEvaluationContinuationMetadata
import exh.recs.evaluation.SourceEvaluationContinuationPolicy
import exh.recs.evaluation.SourceEvaluationInstallerModeStore
import exh.recs.evaluation.SourceEvaluationInstallerPolicy
import exh.recs.evaluation.SourceEvaluationJobGateway
import exh.recs.evaluation.SourceEvaluationOptions
import exh.recs.evaluation.SourceEvaluationProgressLabelPolicy
import exh.recs.evaluation.SourceEvaluationQueueState
import exh.recs.evaluation.SourceEvaluationRunKind
import exh.recs.evaluation.SourceEvaluationRunnerContract
import exh.recs.evaluation.SourceEvaluationScreenModel
import exh.recs.evaluation.SourceEvaluationWorkerNotifier
import exh.recs.evaluation.collectSourceEvaluationBatches
import exh.recs.evaluation.runSourceEvaluationWork
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import mihon.domain.extension.model.ExtensionStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.taste.interactor.ClearSourceEvaluationProbeMarker
import tachiyomi.domain.taste.interactor.ClearSourceEvaluationUnsafe
import tachiyomi.domain.taste.interactor.ClearSourceEvaluations
import tachiyomi.domain.taste.interactor.ClearUnsafeExtensionPackages
import tachiyomi.domain.taste.interactor.DeleteSourceEvaluationUnsafe
import tachiyomi.domain.taste.interactor.DeleteUnsafeExtensionPackage
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.interactor.GetSourceEvaluationProbeMarker
import tachiyomi.domain.taste.interactor.GetSourceEvaluationUnsafeSources
import tachiyomi.domain.taste.interactor.GetSourceEvaluations
import tachiyomi.domain.taste.interactor.GetSourceRecommendationFit
import tachiyomi.domain.taste.interactor.GetTasteProfile
import tachiyomi.domain.taste.interactor.GetUnsafeExtensionPackages
import tachiyomi.domain.taste.interactor.MarkSourceEvaluationUnsafe
import tachiyomi.domain.taste.interactor.UpsertUnsafeExtensionPackage
import tachiyomi.domain.taste.model.SourceEvaluation
import tachiyomi.domain.taste.model.SourceEvaluationVerdict
import tachiyomi.domain.taste.model.TasteProfile

private val PRIVATE = SourceEvaluationInstallerPolicy.InstallerMode.PRIVATE
private val SHIZUKU = SourceEvaluationInstallerPolicy.InstallerMode.SHIZUKU

class SourceEvaluationHostRouteFixtureTest {
    @Test
    fun `opening the check directly loads the extension catalogue before reporting no results to refresh`() {
        HostRouteTestEnvironment().use { environment ->
            val releaseCatalogue = CompletableDeferred<Unit>()
            val fixture = fixture(
                environment,
                flowOf(pool()),
                configureExtensions = { manager ->
                    coEvery { manager.findAvailableExtensionsIfNeeded() } coAnswers { releaseCatalogue.await() }
                },
            )
            environment.advanceUntilIdle()

            assertFalse(fixture.model.state.value.isLoadingCandidates)
            assertTrue(fixture.model.state.value.isLoadingExtensionCatalogue)
            assertEquals(
                exh.recs.evaluation.RefreshSuggestionsRowState.LOADING,
                exh.recs.evaluation.refreshSuggestionsRowState(fixture.model.state.value),
            )

            releaseCatalogue.complete(Unit)
            environment.advanceUntilIdle()
            assertEquals(
                exh.recs.evaluation.RefreshSuggestionsRowState.NOTHING,
                exh.recs.evaluation.refreshSuggestionsRowState(fixture.model.state.value),
            )
        }
    }

    @Test
    fun `route remains loading until candidates arrive then reaches empty idle state`() {
        HostRouteTestEnvironment().use { environment ->
            val candidates = MutableSharedFlow<SourceEvaluationCandidateFilter.CandidatePoolResult>(replay = 1)
            val fixture = fixture(environment, candidates)

            environment.runCurrent()
            assertTrue(fixture.model.state.value.isLoadingCandidates)

            candidates.tryEmit(pool())
            environment.advanceUntilIdle()

            assertFalse(fixture.model.state.value.isLoadingCandidates)
            assertTrue(fixture.model.state.value.candidates.isEmpty())
            assertEquals(SourceEvaluationQueueState.Status.Idle, fixture.model.state.value.queueState.status)
        }
    }

    @Test
    fun `candidate load failure reaches typed terminal screen error`() {
        HostRouteTestEnvironment().use { environment ->
            val fixture = fixture(
                environment = environment,
                candidateFlow = flow { throw IllegalStateException("synthetic-candidate-failure") },
            )

            environment.advanceUntilIdle()

            assertFalse(fixture.model.state.value.isLoadingCandidates)
            assertTrue(fixture.model.state.value.screenError is ScreenErrorKey.CandidateLoadFailed)
            assertTrue(fixture.model.state.value.candidates.isEmpty())
        }
    }

    @Test
    fun `public start stages a bounded request and reports running progress`() {
        HostRouteTestEnvironment().use { environment ->
            val candidate = candidate("start")
            val fixture = fixture(environment, flowOf(pool(candidate)))
            environment.advanceUntilIdle()

            fixture.model.setBatchSize(1)
            fixture.model.startEvaluation()
            environment.advanceUntilIdle()

            assertEquals(1, fixture.gateway.starts.size)
            assertEquals(listOf(candidate), fixture.gateway.starts.single().candidates)
            assertEquals(SourceEvaluationQueueState.Status.Running, fixture.model.state.value.queueState.status)
            assertEquals(1, fixture.model.state.value.queueState.totalCount)
        }
    }

    @Test
    fun `current taste stages only eligible saved source IDs and leaves normal settings intact`() {
        HostRouteTestEnvironment().use { environment ->
            val saved = candidate("saved")
            val fresh = candidate("fresh")
            val blocked = candidate("blocked")
            val pool = pool(saved, fresh, blocked).copy(
                evaluationsByExtensionKey = mapOf(
                    SourceEvaluationContinuationPolicy.candidateKey(saved) to listOf(
                        mockk<SourceEvaluation>(relaxed = true) {
                            every { sourceId } returns 81L
                        },
                    ),
                    SourceEvaluationContinuationPolicy.candidateKey(blocked) to listOf(
                        mockk<SourceEvaluation>(relaxed = true) {
                            every { sourceId } returns 82L
                        },
                    ),
                ),
                explicitExtensionKeys = setOf(SourceEvaluationContinuationPolicy.candidateKey(blocked)),
                blockExplicit = true,
            )
            val fixture = fixture(environment, flowOf(pool))
            environment.advanceUntilIdle()
            val before = fixture.model.state.value
            assertEquals(listOf(fresh), before.candidates)
            fixture.model.reassessCurrentTaste()
            environment.advanceUntilIdle()
            val start = fixture.gateway.starts.single()
            assertEquals(listOf(saved.copy(savedSourceIds = setOf(81L))), start.candidates)
            assertTrue(start.options.runInBatches)
            assertFalse(start.metadata.advancesCursor)
            assertEquals(before.options, fixture.model.state.value.options)
            assertEquals(before.candidateDiagnostics, fixture.model.state.value.candidateDiagnostics)
        }
    }

    @Test
    fun `current taste reports no saved work without evaluating an unassessed candidate`() {
        HostRouteTestEnvironment().use { environment ->
            val fixture = fixture(environment, flowOf(pool(candidate("fresh"))))
            environment.advanceUntilIdle()
            fixture.model.reassessCurrentTaste()
            assertEquals(ScreenErrorKey.NoSavedResults, fixture.model.state.value.screenError)
            assertTrue(fixture.gateway.starts.isEmpty())
        }
    }

    @Test
    fun `full run is explicit and resumes only candidates without durable results`() {
        HostRouteTestEnvironment().use { environment ->
            val candidates = List(104) { candidate("source$it") }
            val fixture = fixture(environment, flowOf(pool(*candidates.toTypedArray())))
            environment.advanceUntilIdle()
            fixture.model.setBatchSize(100)
            assertTrue(fixture.gateway.starts.isEmpty())
            fixture.model.runAllEligible()
            environment.advanceUntilIdle()
            assertEquals(candidates, fixture.gateway.starts.single().candidates)
            assertEquals(100, fixture.gateway.starts.single().options.batchSize)
            assertTrue(fixture.gateway.starts.single().options.runInBatches)

            val first = fixture.gateway.starts.single().runId
            val durable = setOf(candidates[0], candidates[2]).map(SourceEvaluationContinuationPolicy::candidateKey).toSet()
            fixture.gateway.emit(first, SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Cancelled), durable)
            environment.advanceUntilIdle()
            fixture.model.runAllEligible()
            environment.advanceUntilIdle()
            assertEquals(candidates.filterIndexed { index, _ -> index != 0 && index != 2 }, fixture.gateway.starts.last().candidates)
        }
    }

    @Test
    fun `background full run honors batch cap exclusions and stops on connectivity loss without fake completion`() = runTest {
        val candidates = List(203) { candidate("source$it") }
        for (stopInSecondBatch in listOf(false, true)) {
            val runnerState = MutableStateFlow(SourceEvaluationQueueState())
            val batches = mutableListOf<List<EvaluationCandidate>>()
            val completed = mutableSetOf<String>()
            val runner = object : SourceEvaluationRunnerContract {
                override val state: StateFlow<SourceEvaluationQueueState> = runnerState
                override var completedCandidateKeys: Set<String> = emptySet()

                override fun start(candidates: List<EvaluationCandidate>, options: SourceEvaluationOptions) {
                    batches += candidates
                    val lostConnection = stopInSecondBatch && batches.size == 2
                    val handled = if (lostConnection) candidates.take(1) else candidates
                    completedCandidateKeys = handled.map(SourceEvaluationContinuationPolicy::candidateKey).toSet()
                    runnerState.value = SourceEvaluationQueueState(
                        status = if (lostConnection) {
                            SourceEvaluationQueueState.Status.ConnectivityLost
                        } else {
                            SourceEvaluationQueueState.Status.Completed
                        },
                        completedCount = handled.size,
                    )
                }

                override fun cancel() = Unit

                override suspend fun awaitStopped() = Unit
            }
            val progress = mutableListOf<SourceEvaluationQueueState>()
            collectSourceEvaluationBatches(
                candidates,
                SourceEvaluationOptions(batchSize = 100, runInBatches = true),
                runner,
                completed,
                eligibleBatch = { batch -> batch.filterNot { it == candidates[0] } },
                onState = { progress += it },
            )
            val expectedBatchSizes = if (stopInSecondBatch) listOf(99, 100) else listOf(99, 100, 3)
            val expectedCompleted = if (stopInSecondBatch) 100 else 202
            val expectedStatus = if (stopInSecondBatch) {
                SourceEvaluationQueueState.Status.ConnectivityLost
            } else {
                SourceEvaluationQueueState.Status.Completed
            }
            assertEquals(expectedBatchSizes, batches.map { it.size })
            assertEquals(expectedCompleted, completed.size)
            assertEquals(expectedStatus, progress.single().status)
            assertEquals(203, progress.single().totalCount)
            assertEquals(expectedCompleted, progress.single().completedCount)
            assertEquals(1, progress.single().skippedCount)
        }
    }

    @Test
    fun `stopping a later batch preserves a message-less verdict and joined cleanup outcomes`() = runTest {
        val candidates = listOf(candidate("first"), candidate("second"), candidate("never-started"))
        val previousError = result("first", SourceEvaluationVerdict.ERROR)
        assertNull(previousError.errorMessage)
        val currentResults = listOf(
            result("second-removed", SourceEvaluationVerdict.NEUTRAL).copy(
                cleanupStatus = SourceEvaluationQueueState.CleanupStatus.PrivateRemoved,
            ),
            result("second-prompt", SourceEvaluationVerdict.NEUTRAL).copy(
                cleanupStatus = SourceEvaluationQueueState.CleanupStatus.PromptRequired,
            ),
            result("second-failed", SourceEvaluationVerdict.NEUTRAL).copy(
                cleanupStatus = SourceEvaluationQueueState.CleanupStatus.Failed,
            ),
        )
        val runnerState = MutableStateFlow(SourceEvaluationQueueState())
        val completed = mutableSetOf<String>()
        val started = mutableListOf<EvaluationCandidate>()
        var stopCount = 0
        val runner = object : SourceEvaluationRunnerContract {
            override val state: StateFlow<SourceEvaluationQueueState> = runnerState
            override var completedCandidateKeys: Set<String> = emptySet()

            override fun start(candidates: List<EvaluationCandidate>, options: SourceEvaluationOptions) {
                started += candidates.single()
                if (started.size == 1) {
                    completedCandidateKeys = setOf(SourceEvaluationContinuationPolicy.candidateKey(started.first()))
                    runnerState.value = SourceEvaluationQueueState(
                        status = SourceEvaluationQueueState.Status.Completed,
                        completedCount = 1,
                        results = listOf(previousError),
                    )
                } else {
                    completedCandidateKeys = emptySet()
                    runnerState.value = SourceEvaluationQueueState(
                        status = SourceEvaluationQueueState.Status.Running,
                        results = currentResults.map { it.copy(cleanupStatus = SourceEvaluationQueueState.CleanupStatus.NotNeeded) },
                    )
                }
            }

            override fun cancel() {
                stopCount++
                runnerState.value = runnerState.value.copy(status = SourceEvaluationQueueState.Status.Cancelling)
            }

            override suspend fun awaitStopped() {
                if (stopCount == 0) return
                runnerState.value = runnerState.value.copy(
                    status = SourceEvaluationQueueState.Status.Cancelled,
                    completedCount = 1,
                    results = currentResults,
                )
            }
        }
        val secondRunning = CompletableDeferred<SourceEvaluationQueueState>()
        var published: SourceEvaluationQueueState? = null
        val job = launch {
            runSourceEvaluationWork(
                collectUntilTerminal = { onState ->
                    collectSourceEvaluationBatches(
                        candidates,
                        SourceEvaluationOptions(batchSize = 1, runInBatches = true),
                        runner,
                        completed,
                        onState = onState,
                    )
                },
                notifier = mockk<SourceEvaluationWorkerNotifier>(relaxed = true),
                getState = { published },
                setState = {
                    published = it
                    if (it?.status == SourceEvaluationQueueState.Status.Running) secondRunning.complete(it)
                },
                cancelRunner = {
                    runner.cancel()
                    runner.awaitStopped()
                },
                finallyCleanup = {},
                logUnexpectedError = { error("Unexpected failure: $it") },
            )
        }

        assertTrue(previousError in withTimeout(5_000) { secondRunning.await() }.results)
        job.cancelAndJoin()

        val cancelled = requireNotNull(published)
        assertEquals(SourceEvaluationQueueState.Status.Cancelled, cancelled.status)
        assertEquals(1, stopCount)
        assertEquals(candidates.take(2), started)
        assertEquals(listOf(previousError) + currentResults, cancelled.results)
        assertEquals(1, cancelled.errorCount)
        assertEquals(1, cancelled.promptRequiredCleanupCount)
        assertEquals(1, cancelled.cleanupFailedCount)
        assertEquals(2, cancelled.completedCount)
        assertEquals(setOf(SourceEvaluationContinuationPolicy.candidateKey(candidates.first())), completed)
    }

    @Test
    fun `leaving clears clean completion but keeps actionable warnings`() {
        HostRouteTestEnvironment().use { environment ->
            val fixture = fixture(environment, flowOf(pool(candidate("warnings"))))
            environment.advanceUntilIdle()
            fixture.model.startEvaluation()
            environment.advanceUntilIdle()
            fixture.gateway.emit(
                fixture.gateway.activeRunId,
                SourceEvaluationQueueState(
                    status = SourceEvaluationQueueState.Status.Completed,
                    failedCount = 1,
                ),
            )
            environment.advanceUntilIdle()
            fixture.model.clearCompletionOnLeave()
            assertEquals(0, fixture.gateway.resetCount)
            assertTrue(fixture.model.state.value.queueState.hasWarnings)
        }
    }

    @Test
    fun `offline start is rejected before the job gateway`() {
        HostRouteTestEnvironment().use { environment ->
            val fixture = fixture(environment, flowOf(pool(candidate("offline"))), online = false)
            environment.advanceUntilIdle()

            fixture.model.startEvaluation()
            environment.advanceUntilIdle()

            assertTrue(fixture.model.state.value.screenError is ScreenErrorKey.Offline)
            assertTrue(fixture.gateway.starts.isEmpty())
        }
    }

    @Test
    fun `normal Continue keeps its cursor across consent and both installer warning choices`() {
        for (switchToPrivate in listOf(false, true)) {
            HostRouteTestEnvironment().use { environment ->
                val first = candidate("first")
                val second = candidate("second")
                val third = candidate("third")
                val preferences = continuationPreferences(first)
                val fixture = fixture(
                    environment,
                    flowOf(pool(first, second, third)),
                    sourcePreferences = preferences,
                    globalInstaller = BasePreferences.ExtensionInstaller.LEGACY,
                )
                environment.advanceUntilIdle()
                fixture.model.setInstallerMode(exh.recs.evaluation.SourceEvaluationInstallerPolicy.InstallerMode.CURRENT)
                fixture.model.setBatchSize(2)
                assertTrue(fixture.model.state.value.canContinue)
                fixture.model.continueEvaluation()
                assertTrue(fixture.model.state.value.showConsentDialog)
                fixture.model.confirmConsent()
                assertTrue(fixture.model.state.value.showPromptHeavyWarningDialog)
                assertTrue(fixture.gateway.starts.isEmpty())

                if (switchToPrivate) fixture.model.switchToPrivateAndStart() else fixture.model.confirmAndStartWithPrompts()
                environment.advanceUntilIdle()
                assertEquals(listOf(second, third), fixture.gateway.starts.single().candidates)
            }
        }
    }

    @Test
    fun `continue refreshes to the current pool when a batch ends and ignores duplicate taps`() {
        HostRouteTestEnvironment().use { environment ->
            val first = candidate("first")
            val second = candidate("second")
            val removed = candidate("removed")
            val added = candidate("added")
            val addedLater = candidate("added-later")
            val candidates = MutableStateFlow(pool(first, second, removed))
            val prefs = continuationPreferences(first).apply { sourceEvaluationConsentGiven().set(true) }
            val fixture = fixture(environment, candidates, sourcePreferences = prefs)
            environment.advanceUntilIdle()
            fixture.model.setBatchSize(1)

            fixture.model.continueEvaluation()
            fixture.model.continueEvaluation()
            environment.advanceUntilIdle()
            val run = fixture.gateway.starts.single()
            assertEquals(listOf(second), run.candidates)
            assertTrue(fixture.model.state.value.screenError is ScreenErrorKey.JobConflict)

            candidates.value = pool(second, added, addedLater)
            environment.advanceUntilIdle()
            fixture.gateway.emit(
                run.runId,
                SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Completed),
                completedKeys = setOf(SourceEvaluationContinuationPolicy.candidateKey(second)),
            )
            environment.advanceUntilIdle()

            assertEquals(2, fixture.model.state.value.remainingCandidateCount)
            fixture.model.continueEvaluation()
            environment.advanceUntilIdle()
            assertEquals(listOf(added), fixture.gateway.starts.last().candidates)
        }
    }

    @Test
    fun `installer confirmation rechecks connectivity without losing the cursor`() {
        HostRouteTestEnvironment().use { environment ->
            val first = candidate("first")
            val second = candidate("second")
            var connected = true
            val fixture = fixture(
                environment,
                flowOf(pool(first, second)),
                sourcePreferences = continuationPreferences(first),
                connectionAvailable = { connected },
                globalInstaller = BasePreferences.ExtensionInstaller.LEGACY,
            )
            environment.advanceUntilIdle()
            fixture.model.setInstallerMode(exh.recs.evaluation.SourceEvaluationInstallerPolicy.InstallerMode.CURRENT)
            fixture.model.setBatchSize(2)
            fixture.model.continueEvaluation()
            fixture.model.confirmConsent()
            assertTrue(fixture.model.state.value.showPromptHeavyWarningDialog)
            connected = false
            fixture.model.confirmAndStartWithPrompts()
            assertTrue(fixture.model.state.value.screenError is ScreenErrorKey.Offline)
            assertTrue(fixture.model.state.value.canContinue)
            assertTrue(fixture.gateway.starts.isEmpty())
        }
    }

    @Test
    fun `uninstall recovery is retained until the matching extension disappears`() {
        HostRouteTestEnvironment().use { environment ->
            val extension = mockk<Extension.Installed>(relaxed = true) {
                every { pkgName } returns "invalid.synthetic.leftover"
                every { signatureHash } returns "signer"
                every { isShared } returns false
            }
            val installed = MutableStateFlow(listOf(extension))
            val preferences = preferences().apply { sourceEvaluationLeftoverPkg().set("invalid.synthetic.leftover|signer") }
            val fixture = fixture(environment, flowOf(pool()), sourcePreferences = preferences, installed = installed)
            environment.runCurrent()
            fixture.model.dismissLeftoverExtension()
            environment.advanceUntilIdle()
            assertEquals("invalid.synthetic.leftover|signer", preferences.sourceEvaluationLeftoverPkg().get())
            assertEquals("invalid.synthetic.leftover", fixture.model.state.value.leftoverPkgName)

            fixture.model.dismissLeftoverExtension()
            environment.runCurrent()
            installed.value = emptyList()
            environment.advanceUntilIdle()
            assertEquals("", preferences.sourceEvaluationLeftoverPkg().get())
            assertEquals(null, fixture.model.state.value.leftoverPkgName)
        }
    }

    @Test
    fun `a failed evaluated install clears pending state and can be retried`() {
        HostRouteTestEnvironment().use { environment ->
            val extension = candidate("install").extension
            val fixture = fixture(environment, flowOf(pool())) { manager ->
                every { manager.availableExtensionsFlow } returns MutableStateFlow(listOf(extension))
                every { manager.installExtension(extension) } returnsMany listOf(
                    flowOf(InstallStep.Error),
                    flowOf(InstallStep.Installed),
                )
            }
            environment.runCurrent()
            fixture.model.installEvaluatedSource(extension.pkgName, extension.signatureHash)
            environment.advanceUntilIdle()
            assertEquals(false, fixture.model.state.value.extensionActionFeedback?.succeeded)
            assertTrue(fixture.model.state.value.installingPkgNames.isEmpty())

            fixture.model.retryExtensionAction()
            environment.advanceUntilIdle()
            assertEquals(true, fixture.model.state.value.extensionActionFeedback?.succeeded)
            assertTrue(fixture.model.state.value.installingPkgNames.isEmpty())
        }
    }

    private fun continuationPreferences(first: EvaluationCandidate) = preferences().apply {
        blockExplicitPornHentaiSources().set(false)
        val opts = SourceEvaluationOptions()
        val fingerprint = exh.recs.evaluation.SourceEvaluationContinuationPolicy.buildFilterFingerprint(
            setOf("en"),
            opts.includeExplicitCandidates,
            opts.skipAlreadyEvaluated,
            opts.reEvaluateStale,
            opts.onlyUpdatedEvaluated,
            false,
        )
        val key = "${first.extension.signatureHash}|${first.extension.pkgName}"
        val cursor = exh.recs.evaluation.SourceEvaluationCursor(fingerprint, key, setOf(key), System.currentTimeMillis())
        sourceEvaluationContinuationCursor().set(exh.recs.evaluation.SourceEvaluationContinuationPolicy.serialize(cursor))
    }

    @Test
    fun `mixed completion preserves successful and failed results`() {
        HostRouteTestEnvironment().use { environment ->
            val fixture = fixture(environment, flowOf(pool(candidate("mixed"))))
            environment.advanceUntilIdle()
            fixture.model.startEvaluation()
            environment.advanceUntilIdle()

            fixture.gateway.emit(
                fixture.gateway.activeRunId,
                SourceEvaluationQueueState(
                    status = SourceEvaluationQueueState.Status.Completed,
                    totalCount = 2,
                    completedCount = 2,
                    failedCount = 1,
                    results = listOf(
                        result("good", SourceEvaluationVerdict.STRONG_FIT),
                        result("failed", SourceEvaluationVerdict.ERROR),
                    ),
                ),
                completedKeys = setOf("good", "failed"),
            )
            environment.advanceUntilIdle()

            val queue = fixture.model.state.value.queueState
            assertEquals(SourceEvaluationQueueState.Status.Completed, queue.status)
            assertEquals(2, queue.results.size)
            assertEquals(1, queue.strongFitCount)
            assertEquals(1, queue.errorCount)
        }
    }

    @Test
    fun `every non-success terminal status remains distinct`() {
        val statuses = listOf(
            SourceEvaluationQueueState.Status.Failed,
            SourceEvaluationQueueState.Status.ConnectivityLost,
            SourceEvaluationQueueState.Status.NoActionableWork,
        )

        statuses.forEach { status ->
            HostRouteTestEnvironment().use { environment ->
                val fixture = fixture(environment, flowOf(pool(candidate(status.name))))
                environment.advanceUntilIdle()
                fixture.model.startEvaluation()
                environment.advanceUntilIdle()

                fixture.gateway.emit(
                    fixture.gateway.activeRunId,
                    SourceEvaluationQueueState(status = status, errorMessage = "synthetic-${status.name}"),
                )
                environment.advanceUntilIdle()

                assertEquals(status, fixture.model.state.value.queueState.status)
            }
        }
    }

    @Test
    fun `public cancel invalidates the run and reaches cancelled`() {
        HostRouteTestEnvironment().use { environment ->
            val fixture = fixture(environment, flowOf(pool(candidate("cancel"))))
            environment.advanceUntilIdle()
            fixture.model.startEvaluation()
            environment.advanceUntilIdle()
            val cancelledRun = fixture.gateway.activeRunId

            fixture.model.cancelEvaluation()
            environment.advanceUntilIdle()

            assertEquals(1, fixture.gateway.cancelCount)
            assertEquals(SourceEvaluationQueueState.Status.Cancelled, fixture.model.state.value.queueState.status)
            fixture.gateway.emit(
                cancelledRun,
                SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Completed),
            )
            environment.advanceUntilIdle()
            assertEquals(SourceEvaluationQueueState.Status.Cancelled, fixture.model.state.value.queueState.status)
        }
    }

    @Test
    fun `retry owns a new generation and ignores stale completion`() {
        HostRouteTestEnvironment().use { environment ->
            val fixture = fixture(environment, flowOf(pool(candidate("retry"))))
            environment.advanceUntilIdle()
            fixture.model.startEvaluation()
            environment.advanceUntilIdle()
            val firstRun = fixture.gateway.activeRunId
            fixture.gateway.emit(firstRun, SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Failed))
            environment.advanceUntilIdle()

            fixture.model.startEvaluation()
            environment.advanceUntilIdle()
            val secondRun = fixture.gateway.activeRunId
            assertTrue(secondRun > firstRun)

            fixture.gateway.emit(firstRun, SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Completed))
            environment.advanceUntilIdle()
            assertEquals(SourceEvaluationQueueState.Status.Running, fixture.model.state.value.queueState.status)

            fixture.gateway.emit(secondRun, SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Completed))
            environment.advanceUntilIdle()
            assertEquals(SourceEvaluationQueueState.Status.Completed, fixture.model.state.value.queueState.status)
        }
    }

    @Test
    fun `running job survives route leave and return while terminal completion clears on leave`() {
        val gateway = FakeSourceEvaluationJobGateway()
        val preferences = preferences()
        HostRouteTestEnvironment().use { firstEnvironment ->
            val first = fixture(
                environment = firstEnvironment,
                candidateFlow = flowOf(pool(candidate("return"))),
                gateway = gateway,
                sourcePreferences = preferences,
            )
            firstEnvironment.advanceUntilIdle()
            first.model.startEvaluation()
            firstEnvironment.advanceUntilIdle()
            assertEquals(SourceEvaluationQueueState.Status.Running, first.model.state.value.queueState.status)
        }

        HostRouteTestEnvironment().use { secondEnvironment ->
            val second = fixture(
                environment = secondEnvironment,
                candidateFlow = flowOf(pool(candidate("return"))),
                gateway = gateway,
                sourcePreferences = preferences,
            )
            secondEnvironment.advanceUntilIdle()
            assertEquals(SourceEvaluationQueueState.Status.Running, second.model.state.value.queueState.status)

            gateway.emit(gateway.activeRunId, SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Completed))
            secondEnvironment.advanceUntilIdle()
            second.model.clearCompletionOnLeave()
            secondEnvironment.advanceUntilIdle()
            assertNull(gateway.queueState.value)
            assertEquals(1, gateway.resetCount)
        }
    }

    @Test
    fun `disposed route rejects later gateway state while the process job continues`() {
        val gateway = FakeSourceEvaluationJobGateway()
        lateinit var disposedModel: SourceEvaluationScreenModel
        HostRouteTestEnvironment().use { environment ->
            val fixture = fixture(
                environment = environment,
                candidateFlow = flowOf(pool(candidate("disposed"))),
                gateway = gateway,
            )
            disposedModel = fixture.model
            environment.advanceUntilIdle()
            fixture.model.startEvaluation()
            environment.advanceUntilIdle()
            assertEquals(SourceEvaluationQueueState.Status.Running, disposedModel.state.value.queueState.status)
        }

        gateway.emit(
            gateway.activeRunId,
            SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Completed),
        )

        assertEquals(SourceEvaluationQueueState.Status.Running, disposedModel.state.value.queueState.status)
    }

    @Test
    fun `Evaluation Mode progress presentation redacts raw extension and source names`() {
        HostRouteTestEnvironment().use { environment ->
            val fixture = fixture(environment, flowOf(pool(candidate("privacy"))))
            environment.advanceUntilIdle()
            fixture.model.startEvaluation()
            environment.advanceUntilIdle()
            fixture.gateway.emit(
                fixture.gateway.activeRunId,
                SourceEvaluationQueueState(
                    status = SourceEvaluationQueueState.Status.Running,
                    currentExtensionName = "Private Extension Name",
                    currentSourceName = "Private Source Name",
                ),
            )
            environment.advanceUntilIdle()

            val labels = SourceEvaluationProgressLabelPolicy.labels(
                fixture.model.state.value.queueState,
                evaluationModeEnabled = true,
            )
            val combined = listOfNotNull(labels.extension, labels.source).joinToString(" ")
            assertFalse(combined.contains("Private Extension Name"))
            assertFalse(combined.contains("Private Source Name"))
            assertTrue(labels.extension?.isNotBlank() == true)
            assertTrue(labels.source?.isNotBlank() == true)

            val unredacted = SourceEvaluationProgressLabelPolicy.labels(
                fixture.model.state.value.queueState,
                evaluationModeEnabled = false,
            )
            assertEquals("Private Extension Name", unredacted.extension)
            assertEquals("Private Source Name", unredacted.source)
        }
    }

    // KMK v0.9.2 -->
    @Test
    fun `an installer chosen on one page is used by the next check started on another page`() {
        HostRouteTestEnvironment().use { environment ->
            val store = SourceEvaluationInstallerModeStore()
            val gateway = FakeSourceEvaluationJobGateway()
            val preferences = preferences()
            val settingsPage = fixture(environment, flowOf(pool(candidate("a"))), gateway, preferences, installerModeStore = store, shizukuReady = true, pageTag = "settings")
            val checkPage = fixture(environment, flowOf(pool(candidate("a"))), gateway, preferences, installerModeStore = store, shizukuReady = true, pageTag = "check")
            environment.advanceUntilIdle()

            assertTrue(settingsPage.model !== checkPage.model, "two pages hold two screen models")
            settingsPage.model.setInstallerMode(SHIZUKU)
            environment.advanceUntilIdle()

            assertEquals(SHIZUKU, store.mode.value)
            assertEquals(SHIZUKU, checkPage.model.state.value.options.installerMode)
            assertFalse(preferences.sourceEvaluationConsentGiven().get(), "a non-Private installer asks for consent again")

            checkPage.model.startEvaluation()
            assertTrue(checkPage.model.state.value.showConsentDialog)
            assertTrue(gateway.starts.isEmpty())
            checkPage.model.confirmConsent()
            assertTrue(checkPage.model.state.value.showPromptHeavyWarningDialog, "Shizuku cleanup prompts are warned about")
            checkPage.model.confirmAndStartWithPrompts()
            environment.advanceUntilIdle()

            assertEquals(1, gateway.starts.size)
            assertEquals(SHIZUKU, gateway.starts.single().options.installerMode)
            assertTrue(gateway.starts.single().options.promptHeavyCleanupAllowed)
        }
    }

    @Test
    fun `Use for this run applies to one run, asks for consent, and later checks use the setting again`() {
        HostRouteTestEnvironment().use { environment ->
            val store = SourceEvaluationInstallerModeStore()
            val gateway = FakeSourceEvaluationJobGateway()
            val preferences = preferences()
            val checkPage = fixture(environment, flowOf(pool(candidate("a"))), gateway, preferences, installerModeStore = store, shizukuReady = true, pageTag = "check")
            val settingsPage = fixture(environment, flowOf(pool(candidate("a"))), gateway, preferences, installerModeStore = store, shizukuReady = true, pageTag = "settings")
            environment.advanceUntilIdle()

            checkPage.model.useShizukuForEvaluation()
            environment.advanceUntilIdle()

            assertEquals(SHIZUKU, checkPage.model.state.value.options.installerMode)
            assertEquals(SHIZUKU, checkPage.model.state.value.oneRunInstallerMode)
            assertEquals(PRIVATE, store.mode.value, "the setting is unchanged")
            assertEquals(PRIVATE, settingsPage.model.state.value.options.installerMode, "other pages keep the setting")
            assertFalse(preferences.sourceEvaluationConsentGiven().get(), "the shortcut follows the same consent rule")

            checkPage.model.startEvaluation()
            checkPage.model.confirmConsent()
            checkPage.model.confirmAndStartWithPrompts()
            environment.advanceUntilIdle()

            assertEquals(SHIZUKU, gateway.starts.single().options.installerMode)
            assertEquals(PRIVATE, checkPage.model.state.value.options.installerMode, "the one-run choice ended with its run")
            assertNull(checkPage.model.state.value.oneRunInstallerMode)

            gateway.emit(gateway.activeRunId, SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Completed))
            environment.advanceUntilIdle()
            checkPage.model.startEvaluation()
            environment.advanceUntilIdle()

            assertEquals(2, gateway.starts.size)
            assertEquals(PRIVATE, gateway.starts.last().options.installerMode, "the next check falls back to the setting")
        }
    }

    @Test
    fun `a one-run approval does not carry over to Current for the next check`() {
        HostRouteTestEnvironment().use { environment ->
            val gateway = FakeSourceEvaluationJobGateway()
            val page = fixture(environment, flowOf(pool(candidate("a"))), gateway, shizukuReady = true)
            environment.advanceUntilIdle()
            page.model.setInstallerMode(SourceEvaluationInstallerPolicy.InstallerMode.CURRENT)
            page.model.useShizukuForEvaluation()
            page.model.startEvaluation()
            page.model.confirmConsent()
            page.model.confirmAndStartWithPrompts()
            environment.advanceUntilIdle()

            assertEquals(SHIZUKU, gateway.starts.single().options.installerMode)
            gateway.emit(gateway.activeRunId, SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Completed))
            environment.advanceUntilIdle()

            page.model.startEvaluation()
            assertTrue(page.model.state.value.showConsentDialog)
            assertEquals(1, gateway.starts.size)
        }
    }

    @Test
    fun `Stop using after a one-run choice goes back to the setting without changing it`() {
        HostRouteTestEnvironment().use { environment ->
            val store = SourceEvaluationInstallerModeStore()
            val preferences = preferences()
            val page = fixture(environment, flowOf(pool(candidate("a"))), sourcePreferences = preferences, installerModeStore = store, shizukuReady = true)
            environment.advanceUntilIdle()

            page.model.useShizukuForEvaluation()
            page.model.stopUsingShizukuForEvaluation()

            assertEquals(PRIVATE, page.model.state.value.options.installerMode)
            assertNull(page.model.state.value.oneRunInstallerMode)
            assertEquals(PRIVATE, store.mode.value)
        }
    }

    @Test
    fun `Stop using the Shizuku setting falls back with the same consent rule as the selector`() {
        HostRouteTestEnvironment().use { environment ->
            val store = SourceEvaluationInstallerModeStore()
            val preferences = preferences()
            val page = fixture(environment, flowOf(pool(candidate("a"))), sourcePreferences = preferences, installerModeStore = store, shizukuReady = true)
            environment.advanceUntilIdle()
            page.model.setInstallerMode(SHIZUKU)
            preferences.sourceEvaluationConsentGiven().set(true)

            page.model.stopUsingShizukuForEvaluation()

            val fallback = page.model.state.value.options.installerMode
            assertTrue(fallback == PRIVATE || fallback == SourceEvaluationInstallerPolicy.InstallerMode.CURRENT)
            assertEquals(fallback, store.mode.value, "the fallback is the new setting for every page")
            assertEquals(fallback == PRIVATE, preferences.sourceEvaluationConsentGiven().get(), "Current asks for consent again")
        }
    }

    @Test
    fun `consent shown for one installer does not start a check after another page changes it`() {
        HostRouteTestEnvironment().use { environment ->
            val store = SourceEvaluationInstallerModeStore()
            val gateway = FakeSourceEvaluationJobGateway()
            val preferences = preferences().apply { sourceEvaluationConsentGiven().set(false) }
            val checkPage = fixture(environment, flowOf(pool(candidate("a"))), gateway, preferences, installerModeStore = store, shizukuReady = true, pageTag = "check")
            val settingsPage = fixture(environment, flowOf(pool(candidate("a"))), gateway, preferences, installerModeStore = store, shizukuReady = true, pageTag = "settings")
            environment.advanceUntilIdle()

            checkPage.model.startEvaluation()
            assertEquals(PRIVATE, checkPage.model.state.value.approvalInstallerMode)
            settingsPage.model.setInstallerMode(SHIZUKU)
            // Confirm before the collector on the check page receives the settings change.
            checkPage.model.confirmConsent()
            environment.advanceUntilIdle()

            assertTrue(gateway.starts.isEmpty(), "nothing starts on an approval for another installer")
            assertFalse(preferences.sourceEvaluationConsentGiven().get())
            assertEquals(ScreenErrorKey.InstallerChangedDuringApproval(SHIZUKU), checkPage.model.state.value.screenError)

            // Starting again asks for consent for the installer now in use.
            checkPage.model.startEvaluation()
            assertEquals(SHIZUKU, checkPage.model.state.value.approvalInstallerMode)
        }
    }

    @Test
    fun `approval for Current does not authorize another global installer`() {
        HostRouteTestEnvironment().use { environment ->
            val preferences = preferences().apply { sourceEvaluationConsentGiven().set(false) }
            val page = fixture(
                environment,
                flowOf(pool(candidate("a"))),
                sourcePreferences = preferences,
                globalInstaller = BasePreferences.ExtensionInstaller.PRIVATE,
                installerModeStore = SourceEvaluationInstallerModeStore(SourceEvaluationInstallerPolicy.InstallerMode.CURRENT),
            )
            environment.advanceUntilIdle()

            page.model.startEvaluation()
            assertTrue(page.model.state.value.showConsentDialog)
            page.basePreferences.extensionInstaller.set(BasePreferences.ExtensionInstaller.PACKAGEINSTALLER)
            page.model.confirmConsent()

            assertTrue(page.gateway.starts.isEmpty())
            assertFalse(preferences.sourceEvaluationConsentGiven().get())
            assertEquals(
                ScreenErrorKey.InstallerChangedDuringApproval(SourceEvaluationInstallerPolicy.InstallerMode.CURRENT),
                page.model.state.value.screenError,
            )
        }
    }

    @Test
    fun `a prompt warning for Shizuku does not start a Private check after the setting changes`() {
        HostRouteTestEnvironment().use { environment ->
            val store = SourceEvaluationInstallerModeStore(SHIZUKU)
            val gateway = FakeSourceEvaluationJobGateway()
            val preferences = preferences()
            val checkPage = fixture(environment, flowOf(pool(candidate("a"))), gateway, preferences, installerModeStore = store, shizukuReady = true, pageTag = "check")
            val settingsPage = fixture(environment, flowOf(pool(candidate("a"))), gateway, preferences, installerModeStore = store, shizukuReady = true, pageTag = "settings")
            environment.advanceUntilIdle()

            checkPage.model.startEvaluation()
            assertTrue(checkPage.model.state.value.showPromptHeavyWarningDialog)
            settingsPage.model.setInstallerMode(PRIVATE)
            environment.advanceUntilIdle()
            checkPage.model.confirmAndStartWithPrompts()
            environment.advanceUntilIdle()

            assertTrue(gateway.starts.isEmpty())
            assertEquals(ScreenErrorKey.InstallerChangedDuringApproval(PRIVATE), checkPage.model.state.value.screenError)
        }
    }

    @Test
    fun `Retry after an interrupted outdated check continues the outdated check from where it stopped`() {
        HostRouteTestEnvironment().use { environment ->
            val gateway = FakeSourceEvaluationJobGateway()
            val first = candidate("first")
            val second = candidate("second")
            val evaluations = mapOf(
                "signature-first|invalid.synthetic.first" to listOf(outdatedEvaluation()),
                "signature-second|invalid.synthetic.second" to listOf(outdatedEvaluation()),
            )
            val page = fixture(environment, flowOf(pool(evaluations, first, second)), gateway)
            environment.advanceUntilIdle()
            assertEquals(2, page.model.state.value.staleCandidates.size)

            page.model.startOrContinueStaleReassessment()
            environment.advanceUntilIdle()
            assertEquals(SourceEvaluationRunKind.OUTDATED, gateway.starts.single().metadata.runKind)
            gateway.emit(
                gateway.activeRunId,
                SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Cancelled),
                completedKeys = setOf(SourceEvaluationContinuationPolicy.candidateKey(first)),
            )
            environment.advanceUntilIdle()

            page.model.retryEvaluation()
            environment.advanceUntilIdle()

            val retry = gateway.starts.last()
            assertEquals(2, gateway.starts.size)
            assertEquals(SourceEvaluationRunKind.OUTDATED, retry.metadata.runKind)
            assertTrue(retry.metadata.isStaleRun, "Retry stays in the outdated queue")
            assertEquals(listOf(second), retry.candidates, "and continues after the finished extension")
        }
    }

    @Test
    fun `Retry after an interrupted newer-version check checks newer versions again`() {
        HostRouteTestEnvironment().use { environment ->
            val gateway = FakeSourceEvaluationJobGateway()
            val updated = candidate("updated")
            val fresh = candidate("fresh")
            val evaluations = mapOf("signature-updated|invalid.synthetic.updated" to listOf(outdatedEvaluation()))
            val page = fixture(environment, flowOf(pool(evaluations, updated, fresh)), gateway)
            environment.advanceUntilIdle()
            assertEquals(1, page.model.state.value.updatedEvaluatedExtensionCount)

            page.model.startReassessUpdated()
            environment.advanceUntilIdle()
            gateway.emit(gateway.activeRunId, SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Failed))
            environment.advanceUntilIdle()

            page.model.retryEvaluation()
            environment.advanceUntilIdle()

            val retry = gateway.starts.last()
            assertEquals(2, gateway.starts.size)
            assertEquals(SourceEvaluationRunKind.UPDATED_VERSIONS, retry.metadata.runKind)
            assertTrue(retry.options.onlyUpdatedEvaluated)
            assertEquals(listOf(updated), retry.candidates, "not the new-source queue")
        }
    }

    @Test
    fun `Start over and Continue stay different for the outdated check`() {
        HostRouteTestEnvironment().use { environment ->
            val gateway = FakeSourceEvaluationJobGateway()
            val first = candidate("first")
            val second = candidate("second")
            val evaluations = mapOf(
                "signature-first|invalid.synthetic.first" to listOf(outdatedEvaluation()),
                "signature-second|invalid.synthetic.second" to listOf(outdatedEvaluation()),
            )
            val page = fixture(environment, flowOf(pool(evaluations, first, second)), gateway)
            environment.advanceUntilIdle()
            page.model.startOrContinueStaleReassessment()
            environment.advanceUntilIdle()
            gateway.emit(
                gateway.activeRunId,
                SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Cancelled),
                completedKeys = setOf(SourceEvaluationContinuationPolicy.candidateKey(first)),
            )
            environment.advanceUntilIdle()

            page.model.restartStaleReassessment()
            environment.advanceUntilIdle()

            assertEquals(listOf(first, second), gateway.starts.last().candidates, "Start over begins at the first extension")
            assertEquals(SourceEvaluationRunKind.OUTDATED, gateway.starts.last().metadata.runKind)
        }
    }

    @Test
    fun `the finished outdated notice can be dismissed once nothing outdated is left`() {
        HostRouteTestEnvironment().use { environment ->
            val preferences = preferences()
            val page = fixture(environment, flowOf(pool(candidate("a"))), sourcePreferences = preferences)
            environment.advanceUntilIdle()
            preferences.sourceEvaluationContinuationCursorStale().set("{}")

            page.model.dismissStaleCompletion()

            assertEquals("", preferences.sourceEvaluationContinuationCursorStale().get())
            assertNull(page.model.state.value.continuationCursorStale)
        }
    }

    private fun outdatedEvaluation(): SourceEvaluation = mockk(relaxed = true) {
        // expired and saved for an older extension version: outdated, and the extension has a newer version
        every { expiresAt } returns 0L
        every { extensionVersionCode } returns 0L
    }
    // KMK <--

    private fun fixture(
        environment: HostRouteTestEnvironment,
        candidateFlow: Flow<SourceEvaluationCandidateFilter.CandidatePoolResult>,
        gateway: FakeSourceEvaluationJobGateway = FakeSourceEvaluationJobGateway(),
        sourcePreferences: SourcePreferences = preferences(),
        online: Boolean = true,
        connectionAvailable: () -> Boolean = { online },
        globalInstaller: BasePreferences.ExtensionInstaller? = null,
        installed: MutableStateFlow<List<Extension.Installed>> = MutableStateFlow(emptyList()),
        // KMK v0.9.2: each test gets its own installer store; pass one store to two fixtures to model two pages
        installerModeStore: SourceEvaluationInstallerModeStore = SourceEvaluationInstallerModeStore(),
        shizukuReady: Boolean = false,
        // KMK v0.9.2: models are keyed by tag, so two pages in one environment need different tags
        pageTag: String? = null,
        configureExtensions: (ExtensionManager) -> Unit = {},
    ): Fixture {
        val context = mockk<Context>(relaxed = true)
        val extensionManager = mockk<ExtensionManager>(relaxed = true) {
            every { installedExtensionsFlow } returns installed
            every { availableExtensionsFlow } returns MutableStateFlow(emptyList())
            every { untrustedExtensionsFlow } returns MutableStateFlow(emptyList())
        }
        configureExtensions(extensionManager)
        val getEvaluations = mockk<GetSourceEvaluations>(relaxed = true) {
            every { subscribeAll() } returns flowOf(emptyList())
        }
        val getUnsafeSources = mockk<GetSourceEvaluationUnsafeSources>(relaxed = true) {
            every { subscribeAll() } returns flowOf(emptyList())
            coEvery { awaitAll() } returns emptyList()
        }
        val getUnsafePackages = mockk<GetUnsafeExtensionPackages>(relaxed = true) {
            every { subscribeAll() } returns flowOf(emptyList())
        }
        val getCandidates = mockk<exh.recs.evaluation.GetSourceEvaluationCandidates> {
            every { subscribe() } returns candidateFlow
        }
        val getProbeMarker = mockk<GetSourceEvaluationProbeMarker>(relaxed = true) {
            coEvery { await() } returns null
        }
        val getTasteProfile = mockk<GetTasteProfile>(relaxed = true) {
            coEvery { await() } returns TasteProfile.EMPTY
        }
        val getMangaTaste = mockk<GetMangaTaste>(relaxed = true) {
            every { subscribeAll() } returns flowOf(emptyList())
            coEvery { awaitAll() } returns emptyList()
        }
        val getRecommendationFit = mockk<GetSourceRecommendationFit>(relaxed = true) {
            coEvery { awaitAll() } returns emptyList()
        }

        val basePreferences = BasePreferences(context, FakePreferenceStore()).apply {
            globalInstaller?.let { extensionInstaller.set(it) }
        }
        val model = environment.createScreenModel(tag = pageTag) {
            SourceEvaluationScreenModel(
                context = context,
                basePreferences = basePreferences,
                extensionManager = extensionManager,
                getSourceEvaluations = getEvaluations,
                clearSourceEvaluations = mockk<ClearSourceEvaluations>(relaxed = true),
                getSourceEvaluationCandidates = getCandidates,
                getSourceEvaluationProbeMarker = getProbeMarker,
                clearSourceEvaluationProbeMarker = mockk<ClearSourceEvaluationProbeMarker>(relaxed = true),
                markSourceEvaluationUnsafe = mockk<MarkSourceEvaluationUnsafe>(relaxed = true),
                getSourceEvaluationUnsafeSources = getUnsafeSources,
                deleteSourceEvaluationUnsafe = mockk<DeleteSourceEvaluationUnsafe>(relaxed = true),
                clearSourceEvaluationUnsafe = mockk<ClearSourceEvaluationUnsafe>(relaxed = true),
                getUnsafeExtensionPackages = getUnsafePackages,
                deleteUnsafeExtensionPackage = mockk<DeleteUnsafeExtensionPackage>(relaxed = true),
                clearUnsafeExtensionPackages = mockk<ClearUnsafeExtensionPackages>(relaxed = true),
                getTasteProfile = getTasteProfile,
                getMangaTaste = getMangaTaste,
                clearMangaTaste = mockk<tachiyomi.domain.taste.interactor.ClearMangaTaste>(relaxed = true),
                sourcePreferences = sourcePreferences,
                getSourceRecommendationFit = getRecommendationFit,
                upsertUnsafeExtensionPackage = mockk<UpsertUnsafeExtensionPackage>(relaxed = true),
                evaluationJobGateway = gateway,
                isOnline = connectionAvailable,
                isRecommendationQualityRunning = { false },
                clock = { 1_000_000L },
                readShizukuState = {
                    ShizukuSetupHelper.State(
                        installed = shizukuReady,
                        binderAlive = shizukuReady,
                        permissionGranted = shizukuReady,
                    )
                },
                installerModeStore = installerModeStore,
            )
        }
        environment.registerCleanup(environment::disposeScreenModels)
        return Fixture(model, gateway, basePreferences)
    }

    private fun preferences() = SourcePreferences(FakePreferenceStore()).apply {
        sourceEvaluationConsentGiven().set(true)
        recommendationSourceLanguages().set(setOf("en"))
        evaluationMode().set(true)
    }

    private fun pool(vararg candidates: EvaluationCandidate) = pool(emptyMap(), *candidates)

    private fun pool(evaluations: Map<String, List<SourceEvaluation>>, vararg candidates: EvaluationCandidate) =
        SourceEvaluationCandidateFilter.CandidatePoolResult(
            allEligible = candidates.toList(),
            evaluationsByExtensionKey = evaluations,
            explicitExtensionKeys = emptySet(),
            dislikedHiddenCount = 0,
            blockExplicit = false,
        )

    private fun candidate(key: String) = EvaluationCandidate(
        extension = Extension.Available(
            name = "Synthetic $key",
            pkgName = "invalid.synthetic.$key",
            versionName = "1.0",
            versionCode = 1L,
            libVersion = 1.4,
            lang = "en",
            isNsfw = false,
            signatureHash = "signature-$key",
            storeName = "synthetic-store",
            sources = emptyList(),
            apkUrl = "https://invalid.example/$key.apk",
            iconUrl = "",
            store = ExtensionStore(
                indexUrl = "https://invalid.example/index.json",
                name = "synthetic-store",
                badgeLabel = "Synthetic",
                signingKey = "synthetic-key",
                contact = ExtensionStore.Contact(website = "", discord = null),
                isLegacy = false,
                extensionListUrl = null,
            ),
        ),
        priorityRank = 0,
    )

    private fun result(key: String, verdict: SourceEvaluationVerdict) =
        SourceEvaluationQueueState.EvaluationResult(
            extensionName = "Synthetic $key",
            sourceName = "Synthetic source $key",
            pkgName = "invalid.synthetic.$key",
            signatureHash = "signature-$key",
            sourceId = key.hashCode().toLong(),
            verdict = verdict,
        )

    private data class Fixture(
        val model: SourceEvaluationScreenModel,
        val gateway: FakeSourceEvaluationJobGateway,
        val basePreferences: BasePreferences,
    )

    private class FakeSourceEvaluationJobGateway : SourceEvaluationJobGateway {
        data class Start(
            val runId: Long,
            val candidates: List<EvaluationCandidate>,
            val options: SourceEvaluationOptions,
            val metadata: SourceEvaluationContinuationMetadata,
        )

        private val mutableQueueState = MutableStateFlow<SourceEvaluationQueueState?>(null)
        override val queueState: StateFlow<SourceEvaluationQueueState?> = mutableQueueState
        override var lastCompletedCandidateKeys: Set<String> = emptySet()
        override var continuationMetadata: SourceEvaluationContinuationMetadata? = null
        override var lastRunKind: SourceEvaluationRunKind? = null
        val starts = mutableListOf<Start>()
        var activeRunId = 0L
            private set
        var cancelCount = 0
            private set
        var resetCount = 0
            private set
        private var running = false

        override fun start(
            candidates: List<EvaluationCandidate>,
            options: SourceEvaluationOptions,
            continuationMetadata: SourceEvaluationContinuationMetadata,
        ) {
            activeRunId += 1L
            running = true
            lastCompletedCandidateKeys = emptySet()
            this.continuationMetadata = continuationMetadata
            lastRunKind = continuationMetadata.runKind
            starts += Start(activeRunId, candidates, options, continuationMetadata)
            mutableQueueState.value = SourceEvaluationQueueState(
                status = SourceEvaluationQueueState.Status.Running,
                totalCount = candidates.size,
                installerMode = options.installerMode,
                batchSize = options.batchSize,
            )
        }

        override fun cancel() {
            cancelCount += 1
            activeRunId += 1L
            running = false
            lastCompletedCandidateKeys = emptySet()
            mutableQueueState.value = SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Cancelled)
        }

        override fun isRunning(): Boolean = running

        override fun reset() {
            resetCount += 1
            activeRunId += 1L
            running = false
            lastCompletedCandidateKeys = emptySet()
            continuationMetadata = null
            lastRunKind = null
            mutableQueueState.value = null
        }

        fun emit(
            runId: Long,
            state: SourceEvaluationQueueState,
            completedKeys: Set<String> = emptySet(),
        ) {
            if (runId != activeRunId) return
            mutableQueueState.value = state
            if (state.isTerminal) {
                running = false
                lastCompletedCandidateKeys = completedKeys
            }
        }
    }
}
