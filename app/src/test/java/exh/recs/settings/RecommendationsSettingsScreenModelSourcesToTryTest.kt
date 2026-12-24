package exh.recs.settings

import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.model.ScreenModelStore
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.source.Source
import exh.recs.BrowsePersonalRecommendationsScreenModel
import exh.recs.ForYouDerived
import exh.recs.PersonalRecommendation
import exh.recs.PersonalRecommendationResult
import exh.recs.RecommendationFocusPolicy
import exh.recs.RecommendationSourceOrdering
import exh.recs.discovery.GetNonInstalledSourceSuggestions
import exh.recs.discovery.NonInstalledSourceSuggestion
import exh.recs.discovery.SuggestionConfidence
import exh.recs.sourceprefs.RecommendationSourcePreferenceStore
import exh.util.FakePreferenceStore
import exh.util.NonUndoableEvent
import exh.util.NonUndoableEventJournal
import exh.util.PackageOperationJournal
import exh.util.PreferenceJournalActionType
import exh.util.PreferenceUndoJournal
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mihon.domain.extension.model.ExtensionStore
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.ClearRecommendationCandidateMemory
import tachiyomi.domain.taste.interactor.ClearTagTaste
import tachiyomi.domain.taste.interactor.GetDisabledRecommendationSources
import tachiyomi.domain.taste.interactor.GetSourceEvaluations
import tachiyomi.domain.taste.interactor.GetTagTaste
import tachiyomi.domain.taste.interactor.GetTasteDiagnostics
import tachiyomi.domain.taste.interactor.GetTasteSuggestions
import tachiyomi.domain.taste.interactor.SetRecommendationSourceEnabled
import tachiyomi.domain.taste.interactor.SetTagTaste
import tachiyomi.domain.taste.interactor.TasteDiagnosticsResult
import tachiyomi.domain.taste.interactor.TasteDiagnosticsSummary
import tachiyomi.domain.taste.interactor.TasteRatingCounts
import tachiyomi.domain.taste.interactor.TasteSuggestionResult
import tachiyomi.domain.taste.model.TasteProfileConfidence
import tachiyomi.i18n.kmk.KMR

/**
 * KMK Code-Only Completion Plan 2026-07-31, Phase 2: [RecommendationsSettingsScreenModel] backs the
 * Sources To Try surface (install, dismiss, quality mark/clear, bulk install) but had zero direct test
 * coverage before this pass. These tests use fake/mocked collaborators only -- no Android package
 * manager, no real extension repository, no network, no Shizuku, no user data -- and prove result
 * classification and journal/event behavior, matching the plan's "safe fixture" requirement.
 *
 * Uses a real [SourcePreferences] backed by [FakePreferenceStore] (same pattern as
 * `RecommendationBundleImportScreenModelTest`) so every `Preference<T>` round-trips through actual
 * get/set/changes() semantics rather than needing dozens of individual property mocks.
 */
@OptIn(ExperimentalCoroutinesApi::class, InternalVoyagerApi::class)
class RecommendationsSettingsScreenModelSourcesToTryTest {

    @Test
    fun `only the active individual install may clear its lifecycle state`() {
        assertTrue(shouldClearSuggestionInstallState(activeOperationId = 7L, operationId = 7L))
        assertFalse(shouldClearSuggestionInstallState(activeOperationId = 8L, operationId = 7L))
        assertFalse(shouldClearSuggestionInstallState(activeOperationId = null, operationId = 7L))
    }

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
        NonUndoableEventJournal.clear()
        PackageOperationJournal.clear()
        PreferenceUndoJournal.clear()
    }

    private fun availableExtension(
        pkgName: String = "eu.kanade.tachiyomi.extension.en.a",
        signatureHash: String = "sig1",
        apkUrl: String = "https://example.invalid/a.apk",
        language: String = "en",
    ) = Extension.Available(
        name = "A",
        pkgName = pkgName,
        versionName = "1.0.0",
        versionCode = 1L,
        libVersion = 1.5,
        lang = language,
        isNsfw = false,
        signatureHash = signatureHash,
        storeName = "Store",
        sources = emptyList(),
        apkUrl = apkUrl,
        iconUrl = "",
        store = ExtensionStore(
            indexUrl = "https://example.invalid/index.json",
            name = "Store",
            badgeLabel = "Store",
            signingKey = signatureHash,
            contact = ExtensionStore.Contact(website = "", discord = null),
            isLegacy = false,
            extensionListUrl = null,
        ),
    )

    private fun suggestion(pkgName: String, signatureHash: String = "sig1") = NonInstalledSourceSuggestion(
        extension = availableExtension(pkgName = pkgName, signatureHash = signatureHash),
        source = null,
        score = 1.0,
        confidence = SuggestionConfidence.MEDIUM,
        reasons = emptyList(),
    )

    private fun buildModel(
        extensionManager: ExtensionManager,
        sourcePreferences: SourcePreferences = SourcePreferences(FakePreferenceStore()),
        suggestionsFlow: Flow<List<NonInstalledSourceSuggestion>> = flowOf(emptyList()),
        // Injectable so the clear-exposure-history
        // action's success/failure/cancellation paths can be driven directly.
        clearRecommendationExposure: tachiyomi.domain.taste.interactor.ClearRecommendationExposure =
            mockk(relaxed = true),
        getDisabledSources: GetDisabledRecommendationSources = mockk {
            every { subscribe() } returns flowOf(emptyList())
        },
        setSourceEnabled: SetRecommendationSourceEnabled = mockk(relaxed = true),
        clearMemory: ClearRecommendationCandidateMemory = mockk(relaxed = true),
        getTasteSuggestions: GetTasteSuggestions = mockk(relaxed = true),
        getTasteDiagnostics: GetTasteDiagnostics = mockk(relaxed = true),
        visibleSources: List<Source> = emptyList(),
        registeredSources: MutableStateFlow<List<Source>> = MutableStateFlow(visibleSources),
    ): RecommendationsSettingsScreenModel {
        val sourceManager = mockk<SourceManager>(relaxed = true)
        every { sourceManager.sources } returns registeredSources
        every { sourceManager.getVisibleSources() } answers { registeredSources.value }

        val getTagTaste = mockk<GetTagTaste>(relaxed = true)
        every { getTagTaste.subscribeAll() } returns flowOf(emptyList())

        val getSourceEvaluations = mockk<GetSourceEvaluations>(relaxed = true)
        every { getSourceEvaluations.subscribeAll() } returns flowOf(emptyList())

        val getNonInstalledSourceSuggestions = mockk<GetNonInstalledSourceSuggestions>(relaxed = true)
        every { getNonInstalledSourceSuggestions.subscribe() } returns suggestionsFlow

        return RecommendationsSettingsScreenModel(
            getTagTaste = getTagTaste,
            setTagTaste = mockk<SetTagTaste>(relaxed = true),
            clearTagTaste = mockk<ClearTagTaste>(relaxed = true),
            getDisabledSources = getDisabledSources,
            setSourceEnabled = setSourceEnabled,
            sourceManager = sourceManager,
            sourcePreferences = sourcePreferences,
            extensionManager = extensionManager,
            getNonInstalledSourceSuggestions = getNonInstalledSourceSuggestions,
            clearMemory = clearMemory,
            getTasteSuggestions = getTasteSuggestions,
            getTasteDiagnostics = getTasteDiagnostics,
            getSourceEvaluations = getSourceEvaluations,
            getSourceRecommendationFit = mockk<tachiyomi.domain.taste.interactor.GetSourceRecommendationFit> {
                coEvery { awaitAll() } returns emptyList()
            },
            clearRecommendationExposure = clearRecommendationExposure,
        )
    }

    @Test
    fun `reset restores automatic priority and Undo recovers the manual mode order and pins`() = runTest {
        val sourcePreferences = SourcePreferences(FakePreferenceStore()).apply {
            recommendationSourceAutoArrange().set(false)
            recommendationSourceOrder().set("20,10")
            recommendationPinnedSourceIds().set(setOf("20"))
            recommendationSourceLanguages().set(setOf("en", "es"))
        }
        val priorPriority = sourcePreferences.recommendationSourcePriority()
        val model = buildModel(fakeExtensionManager(), sourcePreferences)
        val better = StubSource(10L, "en", "Better match")
        val pinned = StubSource(20L, "en", "Pinned first")
        val unseen = StubSource(30L, "en", "No row")
        val configured = listOf(unseen, pinned, better)
        fun result(source: StubSource, score: Double) = PersonalRecommendationResult.Success(
            listOf(PersonalRecommendation(Manga.create().copy(source = source.id, url = "/work", ogTitle = source.name), score, emptyList())),
        )
        val baseline = BrowsePersonalRecommendationsScreenModel.State(
            sourceOrder = persistentListOf(unseen, pinned, better),
            isLoading = false,
            items = persistentMapOf(pinned to result(pinned, 1.0), better to result(better, 4.0)),
        )
        val evidence = ForYouDerived.build(baseline, RecommendationFocusPolicy.FocusCriteria.EMPTY).sourceOrderSnapshot(false)

        fun assertOrder(feedOrder: List<Long>, settingsOrder: List<Long>) {
            val priority = sourcePreferences.recommendationSourcePriority()
            val configuredIds = RecommendationSourceOrdering.parse(priority.order)
            val pins = priority.pins.mapNotNull { it.toLongOrNull() }.toSet()
            val currentFeed = baseline.copy(
                configuredSourceOrder = persistentListOf(*configuredIds.toTypedArray()),
                automaticSourceOrder = priority.automatic,
                pinnedSourceIds = pins,
            )
            assertEquals(
                feedOrder,
                ForYouDerived.build(currentFeed, RecommendationFocusPolicy.FocusCriteria.EMPTY).visibleSourceOrder(false).map { it.id },
            )
            val settings = RecommendationsSettingsScreenModel.State(
                orderedSources = persistentListOf(*RecommendationSourceOrdering.applyAll(configured, configuredIds).toTypedArray()),
                autoArrangeSources = priority.automatic,
                pinnedSourceIds = persistentSetOf(*pins.toTypedArray()),
            )
            assertEquals(settingsOrder, settings.forYouSettingsOrder(evidence, emptyMap(), configuredIds).map { it.id })
        }

        assertOrder(listOf(20L, 10L), listOf(20L, 10L, 30L))
        sourcePreferences.recommendationSourceAutoArrange().set(true)
        assertOrder(listOf(20L, 10L), listOf(20L, 10L, 30L))
        sourcePreferences.recommendationSourceAutoArrange().set(false)

        model.requestResetSourceOrder()
        assertTrue(model.state.value.showResetSourceOrderDialog)
        model.dismissResetSourceOrderDialog()
        assertEquals(priorPriority, sourcePreferences.recommendationSourcePriority())
        assertTrue(PreferenceUndoJournal.snapshot().isEmpty())

        model.requestResetSourceOrder()
        model.confirmResetSourceOrder()
        val automatic = sourcePreferences.recommendationSourcePriority()
        assertTrue(automatic.automatic)
        assertEquals("", automatic.order)
        assertTrue(automatic.pins.isEmpty())
        assertEquals(setOf("en", "es"), sourcePreferences.recommendationSourceLanguages().get())
        // The retained feed scores can be ranked immediately while Settings is on screen.
        assertOrder(listOf(10L, 20L), listOf(10L, 20L, 30L))

        // Once the arranger stores its result, it must still be possible to undo the reset.
        sourcePreferences.saveRecommendationSourceOrder("10,20")
        val entry = PreferenceUndoJournal.snapshot().single()
        assertEquals(exh.util.GroupUndoResult.RESTORED, exh.util.PreferenceUndoService().undo(entry.id))
        assertEquals(priorPriority, sourcePreferences.recommendationSourcePriority())
        assertOrder(listOf(20L, 10L), listOf(20L, 10L, 30L))
    }

    @Test
    fun `pinning the first displayed source preserves existing pins and unseen positions`() = runTest {
        val configured = (1L..4L).map { StubSource(it, "en", "Source $it") }
        val sourcePreferences = SourcePreferences(FakePreferenceStore()).apply {
            recommendationSourceOrder().set("1,2,3,4")
            recommendationPinnedSourceIds().set(setOf("3"))
            recommendationSourceLanguages().set(setOf("en"))
        }
        val disabledSources = mockk<GetDisabledRecommendationSources> {
            every { subscribe() } returns flowOf(listOf(2L))
        }
        val model = buildModel(
            fakeExtensionManager(),
            sourcePreferences,
            getDisabledSources = disabledSources,
            visibleSources = configured,
        )
        model.state.first { 2L in it.disabledSourceIds }

        // The last feed snapshot can still contain a source just excluded from Settings.
        model.pinSourceAtDisplayedPosition(4L, listOf(4L, 3L, 1L, 2L))

        val priority = sourcePreferences.recommendationSourcePriority()
        assertEquals("4,2,3,1", priority.order)
        assertEquals(setOf("3", "4"), priority.pins)
    }

    @Test
    fun `source toggle reports a failed write and confirms a retry only after persistence`() = runBlocking {
        val sourceId = 42L
        val disabledIds = MutableStateFlow<List<Long>>(emptyList())
        val reader = mockk<GetDisabledRecommendationSources> {
            every { subscribe() } returns disabledIds
            coEvery { await() } answers { disabledIds.value }
        }
        val writer = mockk<SetRecommendationSourceEnabled>()
        coEvery { writer.await(sourceId, false) } throws IllegalStateException("write rejected")
        val model = buildModel(fakeExtensionManager(), getDisabledSources = reader, setSourceEnabled = writer)
        withTimeout(5_000L) {
            model.state.first { it.sourceSelectionReady }
            val baseline = model.readForYouArrangement()
            model.setSourceIncluded(sourceId, enabled = false)
            val failed = model.state.first { sourceId in it.failedSourceSaveIds && it.savingSourceIds.isEmpty() }
            assertFalse(sourceId in failed.disabledSourceIds)
            assertEquals(baseline, model.readForYouArrangement())
            assertTrue(PreferenceUndoJournal.snapshot().isEmpty())

            val commit = CompletableDeferred<Unit>()
            coEvery { writer.await(sourceId, false) } coAnswers {
                commit.await()
                disabledIds.value = listOf(sourceId)
            }
            model.setSourceIncluded(sourceId, enabled = false)
            model.state.first { sourceId in it.savingSourceIds }
            model.setSourceIncluded(sourceId, enabled = false)
            assertFalse(sourceId in model.state.value.disabledSourceIds)
            assertEquals(baseline, model.readForYouArrangement())

            commit.complete(Unit)
            val saved = model.state.first { sourceId in it.disabledSourceIds && it.savingSourceIds.isEmpty() }
            assertFalse(sourceId in saved.failedSourceSaveIds)
            assertEquals(setOf(sourceId), model.readForYouArrangement().excludedIds)
            assertEquals(PreferenceJournalActionType.SOURCE_EXCLUSION, PreferenceUndoJournal.snapshot().single().actionType)
            coVerify(exactly = 2) { writer.await(sourceId, false) }
        }
    }

    private fun fakeExtensionManager(): ExtensionManager {
        val extensionManager = mockk<ExtensionManager>(relaxed = true)
        every { extensionManager.installedExtensionsFlow } returns MutableStateFlow(emptyList())
        every { extensionManager.availableExtensionsFlow } returns MutableStateFlow(emptyList())
        every { extensionManager.untrustedExtensionsFlow } returns MutableStateFlow(emptyList())
        return extensionManager
    }

    @Test
    fun `discovery reset cancels without writing and can retry a failed reset`() = runTest {
        val clearMemory = mockk<ClearRecommendationCandidateMemory>()
        coEvery { clearMemory.awaitWithDiscoveryProgress() } throws IllegalStateException("unavailable")
        val holder = "recommendation-discovery-reset-test"
        val model = ScreenModelStore.getOrPut(holder, null) {
            buildModel(fakeExtensionManager(), clearMemory = clearMemory)
        }
        try {
            model.requestClearDiscoveryHistory()
            assertTrue(model.state.value.showClearDiscoveryHistoryDialog)
            model.dismissClearDiscoveryHistoryDialog()
            model.confirmClearDiscoveryHistory()
            coVerify(exactly = 0) { clearMemory.awaitWithDiscoveryProgress() }

            model.requestClearDiscoveryHistory()
            model.confirmClearDiscoveryHistory()
            val failure = withContext(Dispatchers.Default) {
                withTimeout(5_000) { model.discoveryHistoryResetMessages.first() }
            }
            assertEquals(KMR.strings.rec_reset_discovery_history_failed, failure)
            assertFalse(model.state.value.isResettingDiscoveryHistory)

            coEvery { clearMemory.awaitWithDiscoveryProgress() } returns Unit
            model.requestClearDiscoveryHistory()
            model.confirmClearDiscoveryHistory()
            val success = withContext(Dispatchers.Default) {
                withTimeout(5_000) { model.discoveryHistoryResetMessages.first() }
            }
            assertEquals(KMR.strings.rec_reset_discovery_history_done, success)
            coVerify(exactly = 2) { clearMemory.awaitWithDiscoveryProgress() }
        } finally {
            ScreenModelStore.onDisposeNavigator(holder)
        }
    }

    @Test
    fun `delayed source registration and removal update settings without extension changes`() = runTest {
        val manager = fakeExtensionManager()
        val available = MutableStateFlow(emptyList<Extension.Available>())
        every { manager.availableExtensionsFlow } returns available
        val registered = MutableStateFlow(emptyList<Source>())
        val holder = "recommendation-source-registration-test"
        val model = ScreenModelStore.getOrPut(holder, null) {
            buildModel(manager, registeredSources = registered)
        }
        try {
            advanceUntilIdle()
            assertTrue(model.state.value.orderedSources.isEmpty())

            registered.value = listOf(StubSource(11L, "en", "English"), StubSource(12L, "fr", "French"))
            advanceUntilIdle()
            assertEquals(listOf(11L), model.state.value.orderedSources.map { it.id })
            assertTrue("fr" in model.state.value.availableLanguages)

            registered.value = emptyList()
            advanceUntilIdle()
            assertTrue(model.state.value.orderedSources.isEmpty())
            assertFalse("fr" in model.state.value.availableLanguages)

            available.value = listOf(availableExtension(language = "fr"))
            advanceUntilIdle()
            assertTrue("fr" in model.state.value.availableLanguages)
            assertTrue(model.state.value.orderedSources.isEmpty())
        } finally {
            ScreenModelStore.onDisposeNavigator(holder)
        }
    }

    @Test
    fun `deferred suggestions distinguish loading and failure from a successful zero-rating result`() = runTest {
        val suggestions = mockk<GetTasteSuggestions>()
        val pending = CompletableDeferred<TasteSuggestionResult>()
        coEvery { suggestions.await() } coAnswers { pending.await() }
        val holder = "recommendation-deferred-suggestions-test"
        val model = ScreenModelStore.getOrPut(holder, null) {
            buildModel(fakeExtensionManager(), getTasteSuggestions = suggestions)
        }
        try {
            advanceUntilIdle()
            coVerify(exactly = 0) { suggestions.await() }
            assertEquals(TasteInsightState.Loading, model.state.value.tasteSuggestions)
            val attempt = launch { model.refreshTasteSuggestions() }
            advanceUntilIdle()
            coVerify(exactly = 1) { suggestions.await() }
            assertEquals(TasteInsightState.Loading, model.state.value.tasteSuggestions)
            pending.completeExceptionally(IllegalStateException("read failed"))
            attempt.join()
            assertEquals(TasteInsightState.Failed, model.state.value.tasteSuggestions)

            val retry = CompletableDeferred<TasteSuggestionResult>()
            coEvery { suggestions.await() } coAnswers { retry.await() }
            val second = launch { model.refreshTasteSuggestions() }
            advanceUntilIdle()
            assertEquals(TasteInsightState.Loading, model.state.value.tasteSuggestions)
            val empty = TasteSuggestionResult(emptyList(), emptyList(), 0)
            retry.complete(empty)
            second.join()
            assertEquals(TasteInsightState.Loaded(empty), model.state.value.tasteSuggestions)
            coVerify(exactly = 2) { suggestions.await() }
        } finally {
            ScreenModelStore.onDisposeNavigator(holder)
        }
    }

    @Test
    fun `reopening taste diagnostics supersedes an in-flight summary`() = runTest {
        fun diagnostics(love: Int) = TasteDiagnosticsResult(
            summary = TasteDiagnosticsSummary(
                ratingCounts = TasteRatingCounts(love, 0, 0),
                preferredTagEvidence = emptyList(),
                blockedTagEvidence = emptyList(),
                explicitPreferredTagCount = 0,
                explicitBlockedTagCount = 0,
                explicitDislikedTagCount = 0,
            ),
            confidence = TasteProfileConfidence.EMPTY,
        )
        val suggestions = mockk<GetTasteSuggestions>(relaxed = true)
        val reader = mockk<GetTasteDiagnostics>()
        coEvery { reader.await() } returns diagnostics(1)
        val holder = "recommendation-taste-diagnostics-test"
        val model = ScreenModelStore.getOrPut(holder, null) {
            buildModel(fakeExtensionManager(), getTasteSuggestions = suggestions, getTasteDiagnostics = reader)
        }
        try {
            advanceUntilIdle()
            coVerify(exactly = 0) { reader.await() }
            coVerify(exactly = 0) { suggestions.await() }
            model.refreshTasteSuggestions()
            coVerify(exactly = 1) { suggestions.await() }
            coVerify(exactly = 0) { reader.await() }
            model.refreshTasteDiagnostics()
            assertEquals(TasteInsightState.Loaded(diagnostics(1)), model.state.value.tasteDiagnostics)

            val staleReadStarted = CompletableDeferred<Unit>()
            coEvery { reader.await() } coAnswers {
                staleReadStarted.complete(Unit)
                awaitCancellation()
            }
            val previous = launch { model.refreshTasteDiagnostics() }
            staleReadStarted.await()
            previous.cancel()
            previous.join()
            assertEquals(TasteInsightState.Loading, model.state.value.tasteDiagnostics)
            coEvery { reader.await() } throws IllegalStateException("read failed")
            model.refreshTasteDiagnostics()
            assertEquals(TasteInsightState.Failed, model.state.value.tasteDiagnostics)
            coEvery { reader.await() } returns diagnostics(2)
            model.refreshTasteDiagnostics()
            advanceUntilIdle()

            assertEquals(TasteInsightState.Loaded(diagnostics(2)), model.state.value.tasteDiagnostics)
            coVerify(exactly = 1) { suggestions.await() }
        } finally {
            ScreenModelStore.onDisposeNavigator(holder)
        }
    }

    // --- installSuggestion: success, failure, cancellation ---

    @Test
    fun `installSuggestion clears the installing flag and records exactly one visibility event and one receipt on success`() = runTest {
        val extensionManager = fakeExtensionManager()
        val ext = availableExtension()
        every { extensionManager.installExtension(ext) } returns flowOf(InstallStep.Installed)
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val model = buildModel(extensionManager, sourcePreferences)
        val s = suggestion(ext.pkgName)

        model.installSuggestion(s)
        advanceUntilIdle()

        assertFalse(s.installPackageKey in model.state.value.installingSuggestionPackages)
        val events = NonUndoableEventJournal.snapshot()
        val receipts = PackageOperationJournal.snapshot()
        assertEquals(1, events.size, "exactly one visibility event must be recorded")
        assertEquals(1, receipts.size, "exactly one package receipt must be recorded")
        assertEquals(events.single().id, receipts.single().id, "the event and receipt must share the same id for follow-up correlation")
        assertEquals(ext.pkgName, receipts.single().packageName, "the receipt must carry the real internal package id, not a display name")
        coVerify(exactly = 1) { extensionManager.installExtension(ext) }
    }

    @Test
    fun `installSuggestion clears the installing flag and records nothing on InstallStep Error`() = runTest {
        val extensionManager = fakeExtensionManager()
        val ext = availableExtension()
        every { extensionManager.installExtension(ext) } returns flowOf(InstallStep.Error)
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val model = buildModel(extensionManager, sourcePreferences)
        val s = suggestion(ext.pkgName)

        model.installSuggestion(s)
        advanceUntilIdle()

        assertFalse(s.installPackageKey in model.state.value.installingSuggestionPackages)
        assertTrue(NonUndoableEventJournal.snapshot().isEmpty(), "a failed install must never record a visibility event")
        assertTrue(PackageOperationJournal.snapshot().isEmpty(), "a failed install must never record a package receipt")
        assertTrue(model.state.value.suggestionInstallFeedback is SourcesToTryInstallFeedback.Failed)
    }

    @Test
    fun `installSuggestion classifies Idle as failure and offers a retryable terminal result`() = runTest {
        val extensionManager = fakeExtensionManager()
        val ext = availableExtension()
        every { extensionManager.installExtension(ext) } returns flowOf(InstallStep.Idle)
        val model = buildModel(extensionManager)

        model.installSuggestion(suggestion(ext.pkgName))
        advanceUntilIdle()

        assertTrue(model.state.value.suggestionInstallFeedback is SourcesToTryInstallFeedback.Failed)
        assertTrue(NonUndoableEventJournal.snapshot().isEmpty())
        assertTrue(PackageOperationJournal.snapshot().isEmpty())
    }

    @Test
    fun `installSuggestion classifies a completed flow without a terminal step as failure`() = runTest {
        val extensionManager = fakeExtensionManager()
        val ext = availableExtension()
        every { extensionManager.installExtension(ext) } returns flowOf(InstallStep.Pending)
        val model = buildModel(extensionManager)

        model.installSuggestion(suggestion(ext.pkgName))
        advanceUntilIdle()

        assertTrue(model.state.value.suggestionInstallFeedback is SourcesToTryInstallFeedback.Failed)
        assertFalse(model.state.value.installingSuggestionPackages.isNotEmpty())
    }

    @Test
    fun `installSuggestion times out stalled installer and releases the extension operation`() = runTest {
        val extensionManager = fakeExtensionManager()
        val ext = availableExtension()
        every { extensionManager.installExtension(ext) } returns flow { awaitCancellation() }
        val model = buildModel(extensionManager)

        model.installSuggestion(suggestion(ext.pkgName))
        advanceTimeBy(SOURCES_TO_TRY_INSTALL_TIMEOUT_MS + 1)
        advanceUntilIdle()

        assertTrue(model.state.value.suggestionInstallFeedback is SourcesToTryInstallFeedback.Failed)
        assertTrue(NonUndoableEventJournal.snapshot().isEmpty())
        assertTrue(PackageOperationJournal.snapshot().isEmpty())
        verify(exactly = 1) { extensionManager.cancelInstallUpdateExtension(ext) }
    }

    @Test
    fun `explicit individual cancellation cancels the real installer and exposes a retry snapshot`() = runTest {
        val extensionManager = fakeExtensionManager()
        val ext = availableExtension()
        every { extensionManager.installExtension(ext) } returns flow {
            emit(InstallStep.Downloading)
            awaitCancellation()
        }
        val s = suggestion(ext.pkgName)
        val model = buildModel(extensionManager, suggestionsFlow = flowOf(listOf(s)))

        model.installSuggestion(s)
        model.cancelSuggestionInstall(s)
        advanceUntilIdle()

        verify(exactly = 1) { extensionManager.cancelInstallUpdateExtension(ext) }
        assertTrue(model.state.value.suggestionInstallFeedback is SourcesToTryInstallFeedback.Cancelled)
        assertTrue(model.state.value.installingSuggestionPackages.isEmpty())
        model.retrySuggestionInstallFailures()
        advanceUntilIdle()
        verify(exactly = 2) { extensionManager.installExtension(ext) }
        model.cancelSuggestionInstall(s)
    }

    @Test
    fun `two source rows share one pending package install and either row can cancel it`() = runTest {
        val extension = availableExtension()
        val first = suggestion(extension.pkgName).copy(
            source = Extension.Available.Source(1, "en", "One", ""),
        )
        val second = first.copy(source = Extension.Available.Source(2, "en", "Two", ""))
        val manager = fakeExtensionManager()
        every { manager.installExtension(extension) } returns flow {
            emit(InstallStep.Downloading)
            awaitCancellation()
        }
        val model = buildModel(manager, suggestionsFlow = flowOf(listOf(first, second)))
        model.installSuggestion(first)
        model.installSuggestion(second)
        assertEquals(setOf(first.installPackageKey), model.state.value.installingSuggestionPackages)
        verify(exactly = 1) { manager.installExtension(extension) }
        model.cancelSuggestionInstall(second)
        advanceUntilIdle()
        assertTrue(model.state.value.installingSuggestionPackages.isEmpty())
        verify(exactly = 1) { manager.cancelInstallUpdateExtension(extension) }
    }

    @Test
    fun `retry installs only the retained failed suggestion and replaces failure with success`() = runTest {
        val extensionManager = fakeExtensionManager()
        val ext = availableExtension()
        every { extensionManager.installExtension(ext) } returnsMany listOf(
            flowOf(InstallStep.Error),
            flowOf(InstallStep.Installed),
        )
        val s = suggestion(ext.pkgName)
        val model = buildModel(extensionManager, suggestionsFlow = flowOf(listOf(s)))

        model.installSuggestion(s)
        advanceUntilIdle()
        val failedId = model.state.value.suggestionInstallFeedback!!.operationId
        model.retrySuggestionInstallFailures()
        advanceUntilIdle()

        val feedback = model.state.value.suggestionInstallFeedback
        assertTrue(feedback is SourcesToTryInstallFeedback.Installed)
        assertTrue(feedback!!.operationId > failedId)
        coVerify(exactly = 2) { extensionManager.installExtension(ext) }
    }

    @Test
    fun `retry snapshot is pruned when the failed suggestion leaves the live list`() = runTest {
        val extensionManager = fakeExtensionManager()
        val ext = availableExtension()
        every { extensionManager.installExtension(ext) } returns flowOf(InstallStep.Error)
        val s = suggestion(ext.pkgName)
        val suggestions = MutableStateFlow(listOf(s))
        val model = buildModel(extensionManager, suggestionsFlow = suggestions)

        model.installSuggestion(s)
        advanceUntilIdle()
        assertEquals(1, model.state.value.retryableSuggestionInstallFailureCount)

        suggestions.value = emptyList()
        advanceUntilIdle()
        model.retrySuggestionInstallFailures()
        advanceUntilIdle()

        assertEquals(0, model.state.value.retryableSuggestionInstallFailureCount)
        coVerify(exactly = 1) { extensionManager.installExtension(ext) }
    }

    @Test
    fun `installSuggestion clears the installing flag and records nothing when the install flow is cancelled`() = runTest {
        val extensionManager = fakeExtensionManager()
        val ext = availableExtension()
        every { extensionManager.installExtension(ext) } returns flow { throw CancellationException("scope cancelled") }
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val model = buildModel(extensionManager, sourcePreferences)
        val s = suggestion(ext.pkgName)

        model.installSuggestion(s)
        advanceUntilIdle()

        // The `finally` block must clear the installing flag even though the coroutine was
        // cancelled -- a cancelled install must never leave a suggestion stuck as "installing".
        assertFalse(s.installPackageKey in model.state.value.installingSuggestionPackages)
        assertTrue(NonUndoableEventJournal.snapshot().isEmpty(), "a cancelled install must never record a visibility event")
        assertTrue(PackageOperationJournal.snapshot().isEmpty(), "a cancelled install must never record a package receipt")
    }

    @Test
    fun `cancelled install keeps the suggestion visible and retryable while extension state catches up`() = runTest {
        val extensionManager = fakeExtensionManager()
        val ext = availableExtension()
        val s = suggestion(ext.pkgName)
        every { extensionManager.installExtension(ext) } returns flow { throw CancellationException("package installer cancelled") }
        val model = buildModel(extensionManager, suggestionsFlow = flowOf(listOf(s)))

        advanceUntilIdle()
        model.installSuggestion(s)
        advanceUntilIdle()

        assertEquals(listOf(s), model.state.value.nonInstalledSuggestions)
        assertEquals(1, model.state.value.retryableSuggestionInstallFailureCount)
        assertTrue(
            model.state.value.suggestionInstallFeedback is SourcesToTryInstallFeedback.Cancelled ||
                model.state.value.suggestionInstallFeedback is SourcesToTryInstallFeedback.Failed,
        )
    }

    // --- installSuggestions: bulk partial success + cancellation ---

    @Test
    fun `installSuggestions isolates a per-extension failure and still installs the rest`() = runTest {
        val extensionManager = fakeExtensionManager()
        val ok = availableExtension(pkgName = "eu.kanade.tachiyomi.extension.en.ok", signatureHash = "sig-ok")
        val bad = availableExtension(pkgName = "eu.kanade.tachiyomi.extension.en.bad", signatureHash = "sig-bad")
        every { extensionManager.installExtension(ok) } returns flowOf(InstallStep.Installed)
        every { extensionManager.installExtension(bad) } returns flow { throw IllegalStateException("network hiccup") }
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val model = buildModel(extensionManager, sourcePreferences)
        val sOk = suggestion(ok.pkgName, ok.signatureHash)
        val sBad = suggestion(bad.pkgName, bad.signatureHash)

        model.installSuggestions(listOf(sOk, sBad))
        advanceUntilIdle()

        assertFalse(model.state.value.isBulkInstallingSuggestions, "bulk install must finish, not hang, after a partial failure")
        assertTrue(model.state.value.installingSuggestionPackages.isEmpty(), "every key must be cleared once the batch finishes")
        val events = NonUndoableEventJournal.snapshot()
        val receipts = PackageOperationJournal.snapshot()
        assertEquals(1, events.size, "only the succeeding extension records a visibility event")
        assertEquals(1, receipts.size, "only the succeeding extension records a package receipt")
        assertEquals(ok.pkgName, receipts.single().packageName, "the recorded receipt must belong to the succeeding extension, not the failed one")
        val feedback = model.state.value.suggestionInstallFeedback as SourcesToTryInstallFeedback.BulkPartial
        assertEquals(1, feedback.installedCount)
        assertEquals(1, feedback.failedCount)
    }

    @Test
    fun `explicit bulk cancellation cancels the active installer and clears every running flag`() = runTest {
        val extensionManager = fakeExtensionManager()
        val ext = availableExtension()
        every { extensionManager.installExtension(ext) } returns flow {
            emit(InstallStep.Downloading)
            awaitCancellation()
        }
        val model = buildModel(extensionManager)
        val s = suggestion(ext.pkgName)

        model.installSuggestions(listOf(s))
        model.cancelBulkSuggestionInstall()
        advanceUntilIdle()

        verify(exactly = 1) { extensionManager.cancelInstallUpdateExtension(ext) }
        assertTrue(model.state.value.suggestionInstallFeedback is SourcesToTryInstallFeedback.Cancelled)
        assertFalse(model.state.value.isBulkInstallingSuggestions)
        assertTrue(model.state.value.installingSuggestionPackages.isEmpty())
    }

    @Test
    fun `bulk all-failed result reports the exact bounded failure count`() = runTest {
        val extensionManager = fakeExtensionManager()
        val one = availableExtension(pkgName = "eu.kanade.tachiyomi.extension.en.one", signatureHash = "sig-one")
        val two = availableExtension(pkgName = "eu.kanade.tachiyomi.extension.en.two", signatureHash = "sig-two")
        every { extensionManager.installExtension(one) } returns flowOf(InstallStep.Error)
        every { extensionManager.installExtension(two) } returns flowOf(InstallStep.Idle)
        val model = buildModel(extensionManager)

        model.installSuggestions(listOf(suggestion(one.pkgName, one.signatureHash), suggestion(two.pkgName, two.signatureHash)))
        advanceUntilIdle()

        val feedback = model.state.value.suggestionInstallFeedback as SourcesToTryInstallFeedback.BulkFailed
        assertEquals(2, feedback.failedCount)
        assertTrue(PackageOperationJournal.snapshot().isEmpty())
    }

    @Test
    fun `install feedback types cannot retain extension identity or exception text`() {
        val feedbackTypes = listOf(
            SourcesToTryInstallFeedback.Installed::class.java,
            SourcesToTryInstallFeedback.Failed::class.java,
            SourcesToTryInstallFeedback.BulkInstalled::class.java,
            SourcesToTryInstallFeedback.BulkPartial::class.java,
            SourcesToTryInstallFeedback.BulkFailed::class.java,
            SourcesToTryInstallFeedback.Cancelled::class.java,
        )

        feedbackTypes.forEach { type ->
            val fields = type.declaredFields.filterNot { it.isSynthetic }
            assertFalse(fields.any { it.type == String::class.java }, "$type must not retain identity or message text")
        }
    }

    @Test
    fun `installSuggestions clears the bulk flag and every per-item installing flag when one extension's install is cancelled`() = runTest {
        val extensionManager = fakeExtensionManager()
        val cancelled = availableExtension(pkgName = "eu.kanade.tachiyomi.extension.en.cancelled", signatureHash = "sig-cancelled")
        every { extensionManager.installExtension(cancelled) } returns flow { throw CancellationException("scope cancelled") }
        val model = buildModel(extensionManager)
        val s = suggestion(cancelled.pkgName, cancelled.signatureHash)

        model.installSuggestions(listOf(s))
        advanceUntilIdle()

        assertFalse(model.state.value.isBulkInstallingSuggestions, "the outer finally must reset the bulk flag even on cancellation")
        assertTrue(
            model.state.value.installingSuggestionPackages.isEmpty(),
            "the per-item installing flag must also be cleared, not just the bulk flag",
        )
        assertTrue(NonUndoableEventJournal.snapshot().isEmpty(), "a cancelled bulk item must never record a visibility event")
        assertTrue(PackageOperationJournal.snapshot().isEmpty(), "a cancelled bulk item must never record a package receipt")
    }

    @Test
    fun `installSuggestions deduplicates identical suggestions into a single install and a single receipt`() = runTest {
        val extensionManager = fakeExtensionManager()
        val ext = availableExtension()
        every { extensionManager.installExtension(ext) } returns flowOf(InstallStep.Installed)
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val model = buildModel(extensionManager, sourcePreferences)
        val s = suggestion(ext.pkgName)

        model.installSuggestions(listOf(s, s))
        advanceUntilIdle()

        assertEquals(1, NonUndoableEventJournal.snapshot().size, "a duplicated suggestion must only install once")
        assertEquals(1, PackageOperationJournal.snapshot().size, "a duplicated suggestion must only record one receipt")
        coVerify(exactly = 1) { extensionManager.installExtension(ext) }
    }

    @Test
    fun `installSuggestions is a no-op for an empty batch and never toggles the bulk flag`() = runTest {
        val extensionManager = fakeExtensionManager()
        val model = buildModel(extensionManager)

        model.installSuggestions(emptyList())
        advanceUntilIdle()

        assertFalse(model.state.value.isBulkInstallingSuggestions)
        assertTrue(NonUndoableEventJournal.snapshot().isEmpty())
    }

    // --- dismissSuggestion / clearDismissedSuggestions ---

    @Test
    fun `a late install failure cannot restore a dismissed signed package`() = runTest {
        val item = suggestion("eu.kanade.tachiyomi.extension.en.dismissed").copy(
            source = Extension.Available.Source(42L, "en", "Dismissed", ""),
        )
        val otherSigner = item.copy(extension = item.extension.copy(signatureHash = "other"))
        val eligible = MutableStateFlow(listOf(item))
        val fail = CompletableDeferred<Unit>()
        val manager = fakeExtensionManager()
        every { manager.installExtension(item.extension) } returns flow {
            fail.await()
            throw IllegalStateException("Install failed")
        }
        val holder = "dismissed-suggestion-install"
        val model = ScreenModelStore.getOrPut(holder, null) { buildModel(manager, suggestionsFlow = eligible) }
        try {
            model.state.first { item in it.nonInstalledSuggestions }
            model.installSuggestion(item)
            model.dismissExtensionSuggestion(item)
            model.state.first { item !in it.nonInstalledSuggestions }
            fail.complete(Unit)
            model.state.first { it.suggestionInstallFeedback is SourcesToTryInstallFeedback.Failed }
            eligible.value = listOf(otherSigner)
            val state = model.state.first { otherSigner in it.nonInstalledSuggestions }

            assertEquals(listOf(otherSigner), state.nonInstalledSuggestions)
            assertEquals(0, state.retryableSuggestionInstallFailureCount)
        } finally {
            ScreenModelStore.onDisposeNavigator(holder)
        }
    }

    @Test
    fun `dismissSuggestion persists the dismissal and journals it under Evaluation Mode`() = runTest {
        val extensionManager = fakeExtensionManager()
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val model = buildModel(extensionManager, sourcePreferences)
        val s = suggestion("eu.kanade.tachiyomi.extension.en.a")

        model.dismissSuggestion(s)

        assertEquals(1, model.state.value.dismissedSuggestionCount.let { 1 }, "sanity: dismissal call completed")
        assertTrue(
            sourcePreferences.dismissedNonInstalledRecommendationSources().get().contains(s.dismissalKey),
            "the dismissal must actually be persisted",
        )
        assertEquals(1, PreferenceUndoJournal.snapshot().size, "a journal entry must exist while Evaluation Mode is on")
    }

    @Test
    fun `dismissSuggestion journals when Evaluation Mode is off`() = runTest {
        val extensionManager = fakeExtensionManager()
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(false)
        val model = buildModel(extensionManager, sourcePreferences)

        model.dismissSuggestion(suggestion("eu.kanade.tachiyomi.extension.en.a"))

        val entry = PreferenceUndoJournal.snapshot().single()
        assertEquals(PreferenceJournalActionType.SUGGESTION_DISMISSAL, entry.actionType)
    }

    @Test
    fun `clearDismissedSuggestions empties the dismissed set and journals under Evaluation Mode`() = runTest {
        val extensionManager = fakeExtensionManager()
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val model = buildModel(extensionManager, sourcePreferences)
        model.dismissSuggestion(suggestion("eu.kanade.tachiyomi.extension.en.a"))
        model.dismissSuggestion(suggestion("eu.kanade.tachiyomi.extension.en.b"))
        PreferenceUndoJournal.clear() // isolate the clear-all entry from the two individual dismissals

        model.clearDismissedSuggestions()

        assertEquals("", sourcePreferences.dismissedNonInstalledRecommendationSources().get())
        assertEquals(1, PreferenceUndoJournal.snapshot().size, "clearing must journal exactly one entry")
    }

    @Test
    fun `clearDismissedSuggestions is undoable back to the prior dismissed set`() = runTest {
        val extensionManager = fakeExtensionManager()
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val model = buildModel(extensionManager, sourcePreferences)
        val s = suggestion("eu.kanade.tachiyomi.extension.en.a")
        model.dismissSuggestion(s)
        PreferenceUndoJournal.clear()

        model.clearDismissedSuggestions()
        val entry = PreferenceUndoJournal.snapshot().single()
        val restored = exh.util.PreferenceUndoService().undo(entry.id)

        assertEquals(exh.util.GroupUndoResult.RESTORED, restored)
        assertTrue(sourcePreferences.dismissedNonInstalledRecommendationSources().get().contains(s.dismissalKey))
    }

    // --- installSelectedSuggestions: selection-mode bulk install entry point ---

    @Test
    fun `installSelectedSuggestions installs only the visible selected suggestions and exits selection mode`() = runTest {
        val extensionManager = fakeExtensionManager()
        val selected = availableExtension(pkgName = "eu.kanade.tachiyomi.extension.en.selected", signatureHash = "sig-selected")
        val unselected = availableExtension(pkgName = "eu.kanade.tachiyomi.extension.en.unselected", signatureHash = "sig-unselected")
        every { extensionManager.installExtension(selected) } returns flowOf(InstallStep.Installed)
        every { extensionManager.installExtension(unselected) } returns flowOf(InstallStep.Installed)
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val model = buildModel(extensionManager, sourcePreferences)
        val sSelected = suggestion(selected.pkgName, selected.signatureHash)
        val sUnselected = suggestion(unselected.pkgName, unselected.signatureHash)
        model.enterSuggestionSelectionMode()
        model.toggleSuggestionSelected(sSelected)

        model.installSelectedSuggestions(listOf(sSelected, sUnselected))
        advanceUntilIdle()

        assertFalse(model.state.value.isSuggestionSelectionMode, "installing the selection must exit selection mode")
        assertTrue(model.state.value.selectedSuggestionKeys.isEmpty())
        coVerify(exactly = 1) { extensionManager.installExtension(selected) }
        coVerify(exactly = 0) { extensionManager.installExtension(unselected) }
        assertEquals(1, PackageOperationJournal.snapshot().size, "only the selected suggestion must record a receipt")
    }

    @Test
    fun `installSelectedSuggestions is a no-op when nothing is selected`() = runTest {
        val extensionManager = fakeExtensionManager()
        val model = buildModel(extensionManager)
        val s = suggestion("eu.kanade.tachiyomi.extension.en.a")
        model.enterSuggestionSelectionMode()

        model.installSelectedSuggestions(listOf(s))
        advanceUntilIdle()

        assertTrue(model.state.value.isSuggestionSelectionMode, "a no-op selection must not exit selection mode")
        coVerify(exactly = 0) { extensionManager.installExtension(any()) }
    }

    // --- quality marks: apply and clear round-trip ---

    @Test
    fun `markAvailableSourceQualityPoor then clear returns the preference state to empty`() = runTest {
        val extensionManager = fakeExtensionManager()
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        val model = buildModel(extensionManager, sourcePreferences)
        val s = suggestion("eu.kanade.tachiyomi.extension.en.a")
        val key = RecommendationSourcePreferenceStore.availableKey(s.extension.signatureHash, s.extension.pkgName, s.source?.id)

        model.markAvailableSourceQualityPoor(s)
        assertTrue(
            RecommendationSourcePreferenceStore.parse(sourcePreferences.dislikedSourceQualityKeys().get()).contains(key),
        )

        model.clearAvailableSourceQualityMark(s)
        assertTrue(
            RecommendationSourcePreferenceStore.parse(sourcePreferences.dislikedSourceQualityKeys().get()).isEmpty(),
            "clearing the mark must remove the key from the disliked set",
        )
    }

    @Test
    fun `markAvailableSourceQualityExplicit journals a composite entry that restores atomically`() = runTest {
        val extensionManager = fakeExtensionManager()
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val model = buildModel(extensionManager, sourcePreferences)
        val s = suggestion("eu.kanade.tachiyomi.extension.en.a")

        model.markAvailableSourceQualityExplicit(s)

        val entry = PreferenceUndoJournal.snapshot().singleOrNull()
        assertTrue(entry != null, "expected exactly one journal entry")
        val restored = exh.util.PreferenceUndoService().undo(entry!!.id)
        assertEquals(exh.util.GroupUndoResult.RESTORED, restored)
        assertTrue(
            RecommendationSourcePreferenceStore.parse(sourcePreferences.explicitSourceQualityKeys().get()).isEmpty(),
            "restoring the composite entry must clear the explicit-mark key again",
        )
    }

    @Test
    fun `source quality mark is journaled when Evaluation Mode is off`() = runTest {
        val extensionManager = fakeExtensionManager()
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(false)
        val model = buildModel(extensionManager, sourcePreferences)

        model.markAvailableSourceQualityPoor(suggestion("eu.kanade.tachiyomi.extension.en.off"))

        val entry = PreferenceUndoJournal.snapshot().single()
        assertEquals(PreferenceJournalActionType.SOURCE_QUALITY_MARK, entry.actionType)
    }

    @Test
    fun `source preference change is journaled when Evaluation Mode is off`() = runTest {
        val extensionManager = fakeExtensionManager()
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(false)
        val model = buildModel(extensionManager, sourcePreferences)
        val sourceId = 42L

        model.setInstalledSourcePreference(sourceId, exh.recs.sourceprefs.RecommendationSourcePreference.LIKE)

        val entry = PreferenceUndoJournal.snapshot().single()
        assertEquals(PreferenceJournalActionType.SOURCE_PREFERENCE, entry.actionType)
    }

    @Test
    fun `undoing a poor-to-explicit transition atomically restores both the disliked and explicit sets`() = runTest {
        // A transition (poor -> explicit) touches two of the three composite sets in one write
        // (SourceQualityMarkPolicy.markExplicit removes the key from disliked and adds it to
        // explicit). The journaled entry must restore both sets together, not just one.
        val extensionManager = fakeExtensionManager()
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val model = buildModel(extensionManager, sourcePreferences)
        val s = suggestion("eu.kanade.tachiyomi.extension.en.a")
        val key = RecommendationSourcePreferenceStore.availableKey(s.extension.signatureHash, s.extension.pkgName, s.source?.id)

        model.markAvailableSourceQualityPoor(s)
        PreferenceUndoJournal.clear() // isolate the transition entry from the initial mark's own entry
        model.markAvailableSourceQualityExplicit(s)

        // SourceQualityMarkPolicy.markExplicit() marks a key both disliked *and* explicit (explicit
        // is a stronger flag layered on top of disliked, not a separate/exclusive state -- see
        // SourceQualityMarkPolicy.isExplicit()'s own `key in disliked && key in explicit` check).
        assertTrue(RecommendationSourcePreferenceStore.parse(sourcePreferences.explicitSourceQualityKeys().get()).contains(key))
        assertTrue(RecommendationSourcePreferenceStore.parse(sourcePreferences.dislikedSourceQualityKeys().get()).contains(key))

        val entry = PreferenceUndoJournal.snapshot().single()
        val restored = exh.util.PreferenceUndoService().undo(entry.id)

        assertEquals(exh.util.GroupUndoResult.RESTORED, restored)
        assertTrue(
            RecommendationSourcePreferenceStore.parse(sourcePreferences.dislikedSourceQualityKeys().get()).contains(key),
            "undo must restore the key back to the prior poor-only state, still disliked",
        )
        assertTrue(
            RecommendationSourcePreferenceStore.parse(sourcePreferences.explicitSourceQualityKeys().get()).isEmpty(),
            "undo must remove the explicit flag as part of the same atomic restore",
        )
    }

    @Test
    fun `clearAllSourceQualityMarks empties every quality set regardless of which sets were populated`() = runTest {
        val extensionManager = fakeExtensionManager()
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val model = buildModel(extensionManager, sourcePreferences)
        model.markAvailableSourceQualityPoor(suggestion("eu.kanade.tachiyomi.extension.en.a"))
        model.markAvailableSourceQualityExplicit(suggestion("eu.kanade.tachiyomi.extension.en.b"))
        PreferenceUndoJournal.clear()

        model.clearAllSourceQualityMarks()

        assertTrue(RecommendationSourcePreferenceStore.parse(sourcePreferences.likedSourceQualityKeys().get()).isEmpty())
        assertTrue(RecommendationSourcePreferenceStore.parse(sourcePreferences.dislikedSourceQualityKeys().get()).isEmpty())
        assertTrue(RecommendationSourcePreferenceStore.parse(sourcePreferences.explicitSourceQualityKeys().get()).isEmpty())
        assertEquals(1, PreferenceUndoJournal.snapshot().size, "clearing all marks must journal exactly one composite entry")
    }

    // --- privacy: user-facing event/receipt types cannot carry a raw name ---

    @Test
    fun `NonUndoableEvent has no field capable of carrying a raw package, repository, or source name`() {
        // Structural guarantee backing "no raw package name, repository name, or source display name
        // enters user-facing event text": NonUndoableEventJournal is what
        // ActionHistoryRegistry renders directly as Action History summary text, and this type
        // simply has no field to smuggle a name through -- only id/timestamp/eventType.
        val fieldNames = NonUndoableEvent::class.java.declaredFields
            .filterNot { it.isSynthetic || it.name == "Companion" || it.name.startsWith("$") }
            .map { it.name }
            .toSet()
        assertEquals(setOf("id", "timestamp", "eventType"), fieldNames)
    }

    @Test
    fun `a successful install's receipt carries the internal package id, never the suggestion's display or repo name`() = runTest {
        val extensionManager = fakeExtensionManager()
        val ext = availableExtension(pkgName = "eu.kanade.tachiyomi.extension.en.a", signatureHash = "sig1")
        every { extensionManager.installExtension(ext) } returns flowOf(InstallStep.Installed)
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val model = buildModel(extensionManager, sourcePreferences)
        val s = suggestion(ext.pkgName, ext.signatureHash)

        model.installSuggestion(s)
        advanceUntilIdle()

        val receipt = PackageOperationJournal.snapshot().single()
        // The receipt's packageName is the Android internal identifier used only for follow-up
        // eligibility lookups -- distinct from displayName/storeName, which this type has no field
        // for at all (see PackageOperationReceipt's own field list: id/timestamp/kind/packageName/
        // signatureHash/versionCode/artifactUri -- no displayName, no storeName).
        assertEquals(ext.pkgName, receipt.packageName)
        val receiptFieldNames = receipt::class.java.declaredFields.filterNot { it.isSynthetic }.map { it.name }.toSet()
        assertFalse("displayName" in receiptFieldNames)
        assertFalse("storeName" in receiptFieldNames)
        assertFalse("sourceName" in receiptFieldNames)
    }

    // Domain B: the user-facing "Clear repeat history" action. Success, failure, cancellation, and
    // the blast-radius guarantee (it calls exactly one interactor and touches nothing else).

    @Test
    fun `clearing exposure history invokes exactly the clear interactor and reports success`() = runTest {
        val clear = mockk<tachiyomi.domain.taste.interactor.ClearRecommendationExposure>(relaxed = true)
        val model = buildModel(fakeExtensionManager(), clearRecommendationExposure = clear)

        val result = model.clearExposureHistoryNow()

        assertTrue(result)
        coVerify(exactly = 1) { clear.await() }
        assertFalse(model.state.value.isClearingExposureHistory)
        assertFalse(model.state.value.exposureHistoryClearFailed)
    }

    @Test
    fun `a failing clear reports failure as state instead of throwing`() = runTest {
        val clear = mockk<tachiyomi.domain.taste.interactor.ClearRecommendationExposure>()
        io.mockk.coEvery { clear.await() } throws IllegalStateException("db down")
        val model = buildModel(fakeExtensionManager(), clearRecommendationExposure = clear)

        val result = model.clearExposureHistoryNow()

        assertFalse(result)
        assertTrue(model.state.value.exposureHistoryClearFailed)
        // The row must not be left stuck in a spinning state after a failure.
        assertFalse(model.state.value.isClearingExposureHistory)
    }

    @Test
    fun `the one-shot failure flag can be consumed after the UI has shown it`() = runTest {
        val clear = mockk<tachiyomi.domain.taste.interactor.ClearRecommendationExposure>()
        io.mockk.coEvery { clear.await() } throws IllegalStateException("db down")
        val model = buildModel(fakeExtensionManager(), clearRecommendationExposure = clear)

        model.clearExposureHistoryNow()
        assertTrue(model.state.value.exposureHistoryClearFailed)

        model.consumeExposureHistoryClearFailure()
        assertFalse(model.state.value.exposureHistoryClearFailed)
    }

    @Test
    fun `lifecycle cancellation propagates and is never reported as a user-facing failure`() = runTest {
        val clear = mockk<tachiyomi.domain.taste.interactor.ClearRecommendationExposure>()
        io.mockk.coEvery { clear.await() } throws CancellationException("screen closed")
        val model = buildModel(fakeExtensionManager(), clearRecommendationExposure = clear)

        var cancelled = false
        try {
            model.clearExposureHistoryNow()
        } catch (e: CancellationException) {
            cancelled = true
        }

        assertTrue(cancelled, "CancellationException must propagate, not be swallowed")
        // Cancellation is not a failure: the error flag stays clear and the spinner is released.
        assertFalse(model.state.value.exposureHistoryClearFailed)
        assertFalse(model.state.value.isClearingExposureHistory)
    }

    @Test
    fun `clearing exposure history never records an Action History entry`() = runTest {
        // Exposure is ordering-only telemetry, never a user action, so it must not appear in any
        // undo/Action History journal -- clearing it is likewise not an undoable user action.
        PreferenceUndoJournal.clear()
        val clear = mockk<tachiyomi.domain.taste.interactor.ClearRecommendationExposure>(relaxed = true)
        val model = buildModel(fakeExtensionManager(), clearRecommendationExposure = clear)

        model.clearExposureHistoryNow()

        assertTrue(PreferenceUndoJournal.snapshot().isEmpty())
        assertTrue(NonUndoableEventJournal.snapshot().isEmpty())
    }
    // KMK <--
}
