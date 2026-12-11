package exh.recs.bestversion

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import cafe.adriel.voyager.core.model.StateScreenModel
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SChapter
import exh.recs.matching.ConfirmedGroupTasteRatingActions
import exh.recs.matching.CrossExtensionGroupSelection
import exh.recs.matching.CrossSourceIdentityDecisionController
import exh.recs.matching.CrossSourceIdentityMutation
import exh.recs.matching.MangaIdentityKey
import exh.recs.matching.MatchGroupWrite
import exh.recs.matching.NoOpConfirmedGroupTasteRatingActions
import exh.recs.matching.SameMangaCandidateResult
import exh.recs.matching.recordKey
import exh.util.CrossSourceIdentityUndoJournal
import exh.util.DispatcherHandle
import exh.util.FakePreferenceStore
import exh.util.FakeTasteRepository
import exh.util.GroupUndoJournal
import exh.util.MigrationReceiptJournal
import exh.util.NonUndoableEventJournal
import exh.util.NonUndoableEventType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mihon.domain.migration.models.MigrationFlag
import mihon.domain.migration.usecases.MigrateMangaUseCase
import mihon.domain.migration.usecases.MigrationOutcome
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.Chapters
import tachiyomi.data.Database
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.History
import tachiyomi.data.Mangas
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.UpdateStrategyColumnAdapter
import tachiyomi.data.taste.TasteRepositoryImpl
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.ReplaceCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.RestoreCrossSourceGroupState
import tachiyomi.domain.taste.interactor.UpsertMangaSourceQualitySignal
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceIdentityReplacement
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.repository.TasteRepository
import java.util.concurrent.Executors
import kotlin.time.Duration.Companion.seconds

// KMK Confirmed Blocker Remediation Corrective Completion Plan V2 2026-07-29 -->
/**
 * Direct caller tests for [BestVersionCompareScreenModel.confirmMigration] -- previously untestable
 * since the class's own hardcoded `Executors.newFixedThreadPool(5).asCoroutineDispatcher()` property
 * initializer spun up 5 real OS threads at construction time, with no injection seam and no lifecycle
 * cleanup. The class now accepts `dispatcherHandle` (a [DispatcherHandle] pairing a dispatcher with an
 * explicit ownership/close contract -- V3 Phase B) as a constructor parameter, defaulting to the exact
 * same production fixed-thread-pool dispatcher, and closes it in `onDispose()` via that handle's own
 * `close` action rather than by inferring ownership from the dispatcher's runtime type.
 *
 * `confirmMigration()`'s own logic runs on `screenModelScope` (`Dispatchers.Main`-redirectable via
 * [Dispatchers.setMain]), so it is directly testable. Reaching a state where `confirmMigration()` has
 * a resolvable target requires populating `candidates`/`selectedKeys`/`selectedBestKey`, which are only
 * ever written by the *unrelated* candidate-search pipeline (`startSearch()`, routed through a
 * `ioCoroutineScope` hardcoded to `Dispatchers.IO` with no injection seam of its own, and explicitly out
 * of scope for this pass -- see the V2 report for why). Rather than drive that real search pipeline (and
 * inherit its real-thread-hop nondeterminism just to set up preconditions unrelated to what these tests
 * actually verify), these tests construct the model with `getMangaInteractor.await()` stubbed to return
 * `null` -- which makes `init {}` set an Error state and return *before* it ever calls `startSearch()` --
 * then use reflection purely to seed the private `originManga` field and the inherited `mutableState`
 * flow with a ready-to-migrate [BestVersionCompareScreenModel.State], the same shape `startSearch()`
 * would eventually produce. This changes no production code and exercises confirmMigration() exactly as
 * written; it only avoids re-deriving, through a real background pipeline, state this test suite doesn't
 * exist to verify.
 */
class BestVersionCompareScreenModelConfirmMigrationTest {

    private val migrationLookup = mockk<GetManga>(relaxed = true)
    private val groupActions = mutableListOf<String>()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
        NonUndoableEventJournal.clear()
        MigrationReceiptJournal.clear()
        CrossSourceIdentityUndoJournal.clear()
        groupActions.forEach { GroupUndoJournal.removeById(it) }
    }

    private fun manga(source: Long, url: String, id: Long = source) =
        Manga.create().copy(id = id, source = source, url = url, ogTitle = "Manga $url", favorite = false)

    private fun libraryTarget(savedNotes: String = ""): Manga = mockk(relaxed = true) {
        every { id } returns 99L
        every { source } returns 2L
        every { url } returns "/target"
        every { title } returns "Target"
        every { favorite } returns true
        every { notes } returns savedNotes
    }

    @Suppress("UNCHECKED_CAST")
    private fun BestVersionCompareScreenModel.forceState(newState: BestVersionCompareScreenModel.State) {
        val field = StateScreenModel::class.java.getDeclaredField("mutableState")
        field.isAccessible = true
        (field.get(this) as MutableStateFlow<BestVersionCompareScreenModel.State>).value = newState
    }

    private fun BestVersionCompareScreenModel.forceOriginManga(manga: Manga) {
        val field = BestVersionCompareScreenModel::class.java.getDeclaredField("originManga")
        field.isAccessible = true
        field.set(this, manga)
    }

    /** Seeds a Preview/ConfirmCandidates-shaped state where [target] is already selected and ready. */
    private fun BestVersionCompareScreenModel.seedReadyToMigrate(origin: Manga, target: Manga) {
        forceOriginManga(origin)
        coEvery { migrationLookup.await(origin.url, origin.source) } returns origin
        val targetUrl = target.url
        val targetSource = target.source
        coEvery { migrationLookup.await(targetUrl, targetSource) } returns target
        val key = MangaIdentityKey(target.source, target.url)
        forceState(
            BestVersionCompareScreenModel.State(
                step = BestVersionStep.ConfirmCandidates,
                originManga = origin,
                candidates = persistentMapOf(mockk<Source>(relaxed = true) to SameMangaCandidateResult.Success(listOf(target))),
                selectedKeys = setOf(key),
            ),
        )
        selectBestVersion(key)
    }

    @Test
    fun replacedOriginAtCommitBlocksGroupAndMigration() = runTest {
        val origin = manga(1L, "/origin")
        val target = manga(2L, "/target")
        val repo = FakeTasteRepository()
        val migration = mockk<MigrateMangaUseCase>(relaxed = true)
        val model = buildModel(
            migrateMangaUseCase = migration,
            groupRepository = repo,
            groupTransaction = { write ->
                coEvery { migrationLookup.await(origin.url, origin.source) } returns origin.copy(id = 88L)
                write()
            },
        )
        model.seedReadyToMigrate(origin, target)
        model.confirmMigration(replace = false)
        advanceUntilIdle()

        assertEquals(BestVersionErrorReason.SourceUnavailable, model.state.value.migrationFailure?.reason)
        assertTrue(repo.getAllCrossSourceMangaLinks().isEmpty())
        assertTrue(repo.getAllCrossSourceIdentityDecisions().isEmpty())
        coVerify(exactly = 0) { migration(any(), any(), any(), any(), any()) }
    }

    @Test
    fun removedTargetAfterGroupSaveDoesNotMigrate() = runTest {
        val origin = manga(1L, "/origin")
        val target = manga(2L, "/target")
        val migration = mockk<MigrateMangaUseCase>(relaxed = true)
        val model = buildModel(
            migrateMangaUseCase = migration,
            groupTransaction = { write ->
                val saved = write()
                coEvery { migrationLookup.await(target.url, target.source) } returns null
                saved
            },
        )
        model.seedReadyToMigrate(origin, target)
        model.confirmMigration(replace = false)
        advanceUntilIdle()

        assertEquals(BestVersionErrorReason.SourceUnavailable, model.state.value.migrationFailure?.reason)
        assertEquals(true, model.state.value.migrationFailure?.linkSaved)
        coVerify(exactly = 0) { migration(any(), any(), any(), any(), any()) }
    }

    private fun buildModel(
        originMangaId: Long = 1L,
        getManga: GetManga = migrationLookup,
        migrateMangaUseCase: MigrateMangaUseCase = mockk(relaxed = true),
        sourcePreferences: SourcePreferences = SourcePreferences(FakePreferenceStore()),
        sourceManager: SourceManager = mockk(relaxed = true),
        upsertQualitySignal: UpsertMangaSourceQualitySignal = mockk(relaxed = true),
        dispatcherHandle: DispatcherHandle = DispatcherHandle(StandardTestDispatcher()),
        candidateSearchGateway: BestVersionCandidateSearchGateway = mockk(relaxed = true),
        groupRepository: TasteRepository = FakeTasteRepository(),
        getCrossSourceMangaLinks: GetCrossSourceMangaLinks = GetCrossSourceMangaLinks(groupRepository),
        getCrossSourceGroupPrimary: GetCrossSourceGroupPrimary = GetCrossSourceGroupPrimary(groupRepository),
        restoreCrossSourceGroupState: RestoreCrossSourceGroupState = RestoreCrossSourceGroupState(groupRepository),
        identityDecisionController: CrossSourceIdentityDecisionController = identityController(groupRepository),
        confirmedGroupTasteRatingActions: ConfirmedGroupTasteRatingActions = NoOpConfirmedGroupTasteRatingActions,
        defaultOriginMissing: Boolean = true,
        hasCustomCover: (Manga) -> Boolean = { false },
        groupTransaction: suspend (suspend () -> Boolean) -> Boolean = { it() },
    ): BestVersionCompareScreenModel {
        if (defaultOriginMissing) {
            coEvery { getManga.await(originMangaId) } returns null
        }
        return BestVersionCompareScreenModel(
            originMangaId = originMangaId,
            sourcePreferences = sourcePreferences,
            sourceManager = sourceManager,
            getMangaInteractor = getManga,
            getChaptersByMangaId = mockk(relaxed = true),
            networkToLocalManga = mockk(relaxed = true),
            migrateMangaUseCase = migrateMangaUseCase,
            upsertQualitySignal = upsertQualitySignal,
            isLowRamDevice = false,
            dispatcherHandle = dispatcherHandle,
            candidateSearchGateway = candidateSearchGateway,
            getCrossSourceMangaLinks = getCrossSourceMangaLinks,
            getCrossSourceGroupPrimary = getCrossSourceGroupPrimary,
            restoreCrossSourceGroupState = restoreCrossSourceGroupState,
            identityController = identityDecisionController,
            confirmedGroupTasteRatingActions = confirmedGroupTasteRatingActions,
            migrationOperations = BestVersionMigrationOperations(kotlinx.coroutines.CoroutineScope(Dispatchers.Main.immediate)),
            hasCustomCover = hasCustomCover,
            groupTransaction = groupTransaction,
            groupRepository = { groupRepository },
            recordGroupConfirmations = { _, id -> groupActions += id },
        )
    }

    private fun identityController(repository: TasteRepository = FakeTasteRepository()): CrossSourceIdentityDecisionController {
        return CrossSourceIdentityDecisionController(
            GetCrossSourceIdentityDecisions(repository),
            ReplaceCrossSourceIdentityDecisions(repository),
        )
    }

    @Test
    fun `retryCandidate retries every failed preview while preserving loaded and skipped rows`() = runTest {
        val model = buildModel()
        val failed = manga(2L, "failed")
        val loaded = manga(3L, "loaded")
        val skipped = manga(4L, "skipped")
        val failedKey = MangaIdentityKey(failed.source, failed.url)
        val loadedKey = MangaIdentityKey(loaded.source, loaded.url)
        val skippedKey = MangaIdentityKey(skipped.source, skipped.url)
        val loadedPreview = CandidatePreviewState.Loaded(emptyList())
        val origin = manga(1L, "origin")
        model.forceOriginManga(origin)

        model.forceState(
            BestVersionCompareScreenModel.State(
                step = BestVersionStep.ComparePreview,
                originManga = origin,
                candidates = persistentMapOf(
                    mockk<Source>(relaxed = true) to SameMangaCandidateResult.Success(listOf(failed, loaded, skipped)),
                ),
                selectedKeys = setOf(failedKey, loadedKey, skippedKey),
                candidateChapters = persistentMapOf(
                    failedKey to CandidateChapterState.Available(SChapter.create(), 1),
                    loadedKey to CandidateChapterState.Available(SChapter.create(), 1),
                    skippedKey to CandidateChapterState.Unavailable,
                ),
                candidatePreviews = persistentMapOf(
                    failedKey to CandidatePreviewState.PreviewError(BestVersionErrorReason.OriginMissing),
                    loadedKey to loadedPreview,
                    skippedKey to CandidatePreviewState.Skipped,
                ),
            ),
        )

        model.retryCandidate(failedKey)

        assertEquals(CandidatePreviewState.Loading, model.state.value.candidatePreviews[failedKey])
        assertEquals(loadedPreview, model.state.value.candidatePreviews[loadedKey])
        assertEquals(CandidatePreviewState.Skipped, model.state.value.candidatePreviews[skippedKey])
        model.onDispose()
    }

    @Test
    fun `missing origin uses a typed localized error reason`() = runTest {
        val model = buildModel()

        advanceUntilIdle()

        assertEquals(BestVersionStep.Error(BestVersionErrorReason.OriginMissing), model.state.value.step)
    }

    @Test
    fun `origin lookup remains loading while suspended and starts search when released`() = runTest {
        val origin = manga(source = 1L, url = "/origin")
        val lookup = CompletableDeferred<Manga?>()
        val getManga = mockk<GetManga>()
        val searchGateway = mockk<BestVersionCandidateSearchGateway>(relaxed = true)
        coEvery { getManga.await(1L) } coAnswers { lookup.await() }

        val model = buildModel(
            getManga = getManga,
            candidateSearchGateway = searchGateway,
            defaultOriginMissing = false,
        )
        assertEquals(BestVersionStep.LoadingOrigin, model.state.value.step)
        assertEquals(null, model.state.value.originManga)
        coVerify(exactly = 0) { searchGateway.getGlobalSearchSources() }

        lookup.complete(origin)
        advanceUntilIdle()

        assertEquals(BestVersionStep.ConfirmCandidates, model.state.value.step)
        assertEquals(origin, model.state.value.originManga)
        coVerify(exactly = 1) { searchGateway.getGlobalSearchSources() }
        model.onDispose()
    }

    @Test
    fun `late origin result after disposal does not publish or start candidate search`() = runTest {
        val lookup = CompletableDeferred<Manga?>()
        val getManga = mockk<GetManga>()
        val searchGateway = mockk<BestVersionCandidateSearchGateway>(relaxed = true)
        coEvery { getManga.await(1L) } coAnswers {
            withContext(NonCancellable) {
                lookup.await()
            }
        }

        val model = buildModel(
            getManga = getManga,
            candidateSearchGateway = searchGateway,
            defaultOriginMissing = false,
        )
        assertEquals(BestVersionStep.LoadingOrigin, model.state.value.step)

        model.onDispose()
        lookup.complete(manga(source = 1L, url = "/late-origin"))
        advanceUntilIdle()

        assertEquals(BestVersionStep.LoadingOrigin, model.state.value.step)
        assertEquals(null, model.state.value.originManga)
        coVerify(exactly = 0) { searchGateway.getGlobalSearchSources() }
    }

    @Test
    fun `keepCurrentVersion reaches Done without invoking the migration use case or recording a receipt`() = runTest {
        // Direct call
        // coverage for the "keep current" path (plan item: "candidate preview, keep-current,
        // successful local migration..."). Previously only the resulting State shape was asserted
        // (BestVersionOriginAndUnavailablePreviewTest); this exercises the real
        // keepCurrentVersion() function.
        val origin = manga(source = 1L, url = "/origin", id = 42L)
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val migrateMangaUseCase = mockk<MigrateMangaUseCase>(relaxed = true)
        val model = buildModel(migrateMangaUseCase = migrateMangaUseCase, sourcePreferences = sourcePreferences)
        model.forceOriginManga(origin)

        model.keepCurrentVersion()

        assertEquals(BestVersionStep.Done, model.state.value.step)
        assertTrue(model.state.value.keptCurrentVersion)
        assertTrue(model.state.value.migrationComplete)
        assertEquals(42L, model.state.value.completedTargetMangaId)
        assertEquals(null, model.state.value.selectedBestKey, "keeping current must never leave a migrate-dialog target selected")
        coVerify(exactly = 0) { migrateMangaUseCase(any(), any(), any()) }
        assertTrue(NonUndoableEventJournal.isEmpty(), "keeping the current version is not a migration and must never record a receipt")
    }

    @Test
    fun `a successful migration reaches Done and stores the actual target manga id`() = runTest {
        val origin = manga(source = 1L, url = "/origin")
        val target = manga(source = 2L, url = "/target", id = 99L)
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val migrateMangaUseCase = mockk<MigrateMangaUseCase>()
        coEvery { migrateMangaUseCase(current = eq(origin), target = eq(target), replace = eq(false), presetFlags = any(), throttleFunc = any()) } returns
            MigrationOutcome.Success(requestedFlags = emptySet(), completedFlags = emptySet(), skippedFlags = emptySet())
        val model = buildModel(migrateMangaUseCase = migrateMangaUseCase, sourcePreferences = sourcePreferences)
        model.seedReadyToMigrate(origin, target)

        model.confirmMigration(replace = false)
        advanceUntilIdle()

        assertEquals(BestVersionStep.Done, model.state.value.step)
        assertEquals(99L, model.state.value.completedTargetMangaId)
        assertTrue(model.state.value.migrationComplete)
        assertTrue(!model.state.value.isMigrating)
    }

    @Test
    fun `existing target shows applicable effects and submits the flags captured when opened`() = runTest {
        val origin = manga(source = 1L, url = "/origin").copy(notes = "Source note")
        val target = libraryTarget(savedNotes = "Keep track of this")
        val flags = setOf(MigrationFlag.CHAPTER, MigrationFlag.NOTES, MigrationFlag.CUSTOM_COVER, MigrationFlag.REMOVE_DOWNLOAD)
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.migrationFlags.set(flags)
        val useCase = mockk<MigrateMangaUseCase>()
        val copyFlags = flags - MigrationFlag.REMOVE_DOWNLOAD
        coEvery {
            useCase(current = eq(origin), target = eq(target), replace = false, presetFlags = eq(copyFlags), throttleFunc = any())
        } returns MigrationOutcome.Success(copyFlags, copyFlags, emptySet())
        val model = buildModel(migrateMangaUseCase = useCase, sourcePreferences = sourcePreferences)
        model.seedReadyToMigrate(origin, target)
        val confirmation = requireNotNull(model.state.value.migrationConfirmation)

        assertEquals(listOf(MigrationFlag.CHAPTER, MigrationFlag.NOTES), confirmation.targetChanges)
        assertEquals(flags, confirmation.flagsFor(replace = true))
        assertEquals(copyFlags, confirmation.flagsFor(replace = false))

        sourcePreferences.migrationFlags.set(setOf(MigrationFlag.TRACK))
        model.confirmMigration(replace = false, confirmation = confirmation)
        advanceUntilIdle()

        coVerify(exactly = 1) {
            useCase(current = eq(origin), target = eq(target), replace = false, presetFlags = eq(copyFlags), throttleFunc = any())
        }
        assertEquals(BestVersionStep.Done, model.state.value.step)
    }

    @Test
    fun `replaced row with the same source and url needs a fresh confirmation`() = runTest {
        val origin = manga(source = 1L, url = "/origin")
        val oldTarget = manga(source = 2L, url = "/target", id = 99L)
        val newTarget = oldTarget.copy(id = 100L, ogTitle = "Replacement target")
        val key = MangaIdentityKey(oldTarget.source, oldTarget.url)
        val flags = setOf(MigrationFlag.CHAPTER)
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.migrationFlags.set(flags)
        val useCase = mockk<MigrateMangaUseCase>()
        coEvery {
            useCase(current = eq(origin), target = eq(newTarget), replace = false, presetFlags = eq(flags), throttleFunc = any())
        } returns MigrationOutcome.Success(flags, flags, emptySet())
        val model = buildModel(migrateMangaUseCase = useCase, sourcePreferences = sourcePreferences)
        model.seedReadyToMigrate(origin, oldTarget)
        val oldConfirmation = requireNotNull(model.state.value.activeMigrationConfirmation)
        model.forceState(
            model.state.value.copy(
                candidates = persistentMapOf(mockk<Source>(relaxed = true) to SameMangaCandidateResult.Success(listOf(newTarget))),
            ),
        )

        assertEquals(null, model.state.value.activeMigrationConfirmation)
        model.confirmMigration(replace = false, confirmation = oldConfirmation)
        assertEquals(null, model.state.value.selectedBestKey)
        assertEquals(null, model.state.value.migrationConfirmation)
        coVerify(exactly = 0) { useCase(any(), any(), any(), any(), any()) }

        model.selectBestVersion(key)
        coEvery { migrationLookup.await(newTarget.url, newTarget.source) } returns newTarget
        val newConfirmation = requireNotNull(model.state.value.activeMigrationConfirmation)
        assertEquals(newTarget, newConfirmation.target)
        model.dismissStaleMigrationConfirmation(oldConfirmation)
        model.confirmMigration(replace = false, confirmation = oldConfirmation)
        assertEquals(newConfirmation, model.state.value.activeMigrationConfirmation)
        coVerify(exactly = 0) { useCase(any(), any(), any(), any(), any()) }

        model.confirmMigration(replace = false, confirmation = newConfirmation)
        advanceUntilIdle()
        coVerify(exactly = 1) {
            useCase(current = eq(origin), target = eq(newTarget), replace = false, presetFlags = eq(flags), throttleFunc = any())
        }
        assertEquals(newTarget.id, model.state.value.completedTargetMangaId)
    }

    @Test
    fun `blank source notes are omitted even if Notes is enabled and the target has a saved note`() = runTest {
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        val flags = setOf(MigrationFlag.NOTES)
        sourcePreferences.migrationFlags.set(flags)
        val model = buildModel(sourcePreferences = sourcePreferences)
        for (notes in listOf("", " \t\n")) {
            model.seedReadyToMigrate(
                origin = manga(source = 1L, url = "/origin").copy(notes = notes),
                target = libraryTarget(savedNotes = "Keep track of this"),
            )
            val confirmation = requireNotNull(model.state.value.migrationConfirmation)

            assertEquals(emptyList<MigrationFlag>(), confirmation.targetChanges)
            // Keep the selected flag in the snapshot. The write path reports it as skipped.
            assertEquals(flags, confirmation.flagsFor(replace = false))
            assertEquals(flags, confirmation.flagsFor(replace = true))
        }
    }

    @Test
    fun `existing target with all options off has a neutral library summary`() = runTest {
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.migrationFlags.set(emptySet())
        val model = buildModel(sourcePreferences = sourcePreferences)
        model.seedReadyToMigrate(
            origin = manga(source = 1L, url = "/origin"),
            target = libraryTarget(),
        )
        val confirmation = requireNotNull(model.state.value.migrationConfirmation)

        assertEquals(emptyList<MigrationFlag>(), confirmation.targetChanges)
        assertEquals(emptySet<MigrationFlag>(), confirmation.flagsFor(replace = true))
    }

    @Test
    fun `unsaved target discloses chapter and cover transfer and captures the original date`() = runTest {
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.migrationFlags.set(setOf(MigrationFlag.CHAPTER, MigrationFlag.CUSTOM_COVER))
        val origin = manga(source = 1L, url = "/origin").copy(dateAdded = 123L)
        val model = buildModel(sourcePreferences = sourcePreferences, hasCustomCover = { it.id == origin.id })
        model.seedReadyToMigrate(origin = origin, target = manga(source = 2L, url = "/target", id = 99L))

        val confirmation = requireNotNull(model.state.value.activeMigrationConfirmation)
        assertFalse(confirmation.alreadyInLibrary)
        assertEquals(123L, confirmation.originDateAdded)
        assertEquals(listOf(MigrationFlag.CHAPTER, MigrationFlag.CUSTOM_COVER), confirmation.targetChanges)
    }

    @Test
    fun `successful Best Version migration retries rating propagation after tracking can be created`() = runTest {
        val origin = manga(source = 1L, url = "/origin")
        val target = manga(source = 2L, url = "/target", id = 99L)
        val originLink = CrossSourceMangaLink(1L, "/origin", "origin-group", "Origin", 1L, 1L)
        val targetLink = CrossSourceMangaLink(2L, "/target", "target-group", "Target", 2L, 2L)
        val events = mutableListOf<String>()
        var migrationHasCreatedTargetTracking = false
        val repo = FakeTasteRepository()
        repo.upsertCrossSourceMangaLinks(listOf(originLink, targetLink))
        val migrateMangaUseCase = mockk<MigrateMangaUseCase>()
        coEvery {
            migrateMangaUseCase(current = eq(origin), target = eq(target), replace = eq(false), presetFlags = any(), throttleFunc = any())
        } coAnswers {
            events += "migration-success"
            migrationHasCreatedTargetTracking = true
            MigrationOutcome.Success(requestedFlags = emptySet(), completedFlags = emptySet(), skippedFlags = emptySet())
        }
        val ratingActions = object : ConfirmedGroupTasteRatingActions {
            override suspend fun propagateToConfirmedMember(origin: Manga, member: Manga) {
                events += if (migrationHasCreatedTargetTracking) "rating-after-tracking" else "rating-before-tracking"
            }

            override suspend fun currentRating(origin: Manga): tachiyomi.domain.taste.model.MangaRating? = null
            override suspend fun setGroupRating(origin: Manga, rating: tachiyomi.domain.taste.model.MangaRating?) = Unit
        }
        val model = buildModel(
            migrateMangaUseCase = migrateMangaUseCase,
            groupRepository = repo,
            groupTransaction = { write ->
                val saved = write()
                assertEquals(setOf("origin-group"), repo.getAllCrossSourceMangaLinks().map { it.groupId }.toSet())
                events += "group-persisted"
                saved
            },
            confirmedGroupTasteRatingActions = ratingActions,
        )
        model.seedReadyToMigrate(origin, target)

        model.confirmMigration(replace = false)
        advanceUntilIdle()

        assertEquals(
            listOf("group-persisted", "rating-before-tracking", "migration-success", "rating-after-tracking"),
            events,
        )
        assertEquals(BestVersionStep.Done, model.state.value.step)
    }

    @Test
    fun `a successful migration records exactly one MIGRATION_COMPLETED receipt when Evaluation Mode is on`() = runTest {
        val origin = manga(source = 1L, url = "/origin")
        val target = manga(source = 2L, url = "/target", id = 99L)
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val migrateMangaUseCase = mockk<MigrateMangaUseCase>()
        coEvery { migrateMangaUseCase(current = eq(origin), target = eq(target), replace = eq(false), presetFlags = any(), throttleFunc = any()) } returns
            MigrationOutcome.Success(requestedFlags = emptySet(), completedFlags = emptySet(), skippedFlags = emptySet())
        val model = buildModel(migrateMangaUseCase = migrateMangaUseCase, sourcePreferences = sourcePreferences)
        model.seedReadyToMigrate(origin, target)

        model.confirmMigration(replace = false)
        advanceUntilIdle()

        val events = NonUndoableEventJournal.snapshot()
        assertEquals(1, events.size, "exactly one receipt must be recorded, not zero or duplicated")
        val event = events.single()
        val receipt = MigrationReceiptJournal.snapshot().single()
        assertEquals(NonUndoableEventType.MIGRATION_COMPLETED, event.eventType)
        assertEquals(event.id, receipt.id, "the event and recovery receipt must share one correlation id")
        assertEquals(event.timestamp, receipt.timestamp)
        assertEquals(origin.id, receipt.originMangaId)
        assertEquals(origin.source, receipt.originSourceId)
        assertEquals(target.id, receipt.targetMangaId)
        assertEquals(target.source, receipt.targetSourceId)
        assertTrue(!receipt.replace)
        assertEquals(BestVersionStep.Done, model.state.value.step, "the migration itself must still succeed")
        coVerify(exactly = 1) { migrateMangaUseCase(current = eq(origin), target = eq(target), replace = eq(false), presetFlags = any(), throttleFunc = any()) }
    }

    @Test
    fun `a successful migration records a correlated event and receipt when Evaluation Mode is off`() = runTest {
        val origin = manga(source = 1L, url = "/origin")
        val target = manga(source = 2L, url = "/target", id = 99L)
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(false)
        val migrateMangaUseCase = mockk<MigrateMangaUseCase>()
        coEvery { migrateMangaUseCase(current = eq(origin), target = eq(target), replace = eq(false), presetFlags = any(), throttleFunc = any()) } returns
            MigrationOutcome.Success(requestedFlags = emptySet(), completedFlags = emptySet(), skippedFlags = emptySet())
        val model = buildModel(migrateMangaUseCase = migrateMangaUseCase, sourcePreferences = sourcePreferences)
        model.seedReadyToMigrate(origin, target)

        model.confirmMigration(replace = false)
        advanceUntilIdle()

        assertEquals(BestVersionStep.Done, model.state.value.step, "the migration itself must still succeed")
        val event = NonUndoableEventJournal.snapshot().single()
        val receipt = MigrationReceiptJournal.snapshot().single()
        assertEquals(NonUndoableEventType.MIGRATION_COMPLETED, event.eventType)
        assertEquals(event.id, receipt.id, "the event and recovery receipt must share one correlation id")
        assertEquals(origin.id, receipt.originMangaId)
        assertEquals(target.id, receipt.targetMangaId)
    }

    @Test
    fun `a PartialFailure outcome stays in an error state and records nothing`() = runTest {
        val origin = manga(source = 1L, url = "/origin")
        val target = manga(source = 2L, url = "/target", id = 99L)
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val migrateMangaUseCase = mockk<MigrateMangaUseCase>()
        val ratingActions = mockk<ConfirmedGroupTasteRatingActions>(relaxed = true)
        coEvery { migrateMangaUseCase(current = eq(origin), target = eq(target), replace = eq(false), presetFlags = any(), throttleFunc = any()) } returns
            MigrationOutcome.PartialFailure(
                requestedFlags = emptySet(),
                completedFlags = emptySet(),
                skippedFlags = emptySet(),
                failedAt = null,
                finalUpdateFailed = true,
                cause = IllegalStateException("boom"),
            )
        val model = buildModel(
            migrateMangaUseCase = migrateMangaUseCase,
            sourcePreferences = sourcePreferences,
            confirmedGroupTasteRatingActions = ratingActions,
        )
        model.seedReadyToMigrate(origin, target)

        model.confirmMigration(replace = false)
        advanceUntilIdle()

        assertTrue(model.state.value.step is BestVersionStep.Error, "expected Error, got ${model.state.value.step}")
        assertTrue(!model.state.value.isMigrating)
        assertTrue(!model.state.value.migrationComplete)
        assertTrue(NonUndoableEventJournal.isEmpty(), "a partial failure must never record a success receipt")
        coVerify(exactly = 1) { ratingActions.propagateToConfirmedMember(origin, target) }
    }

    @Test
    fun `a NotStarted outcome stays in an error state and records nothing`() = runTest {
        val origin = manga(source = 1L, url = "/origin")
        val target = manga(source = 2L, url = "/target", id = 99L)
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val migrateMangaUseCase = mockk<MigrateMangaUseCase>()
        coEvery { migrateMangaUseCase(current = eq(origin), target = eq(target), replace = eq(false), presetFlags = any(), throttleFunc = any()) } returns
            MigrationOutcome.NotStarted(cause = IllegalStateException("could not resolve source"))
        val model = buildModel(migrateMangaUseCase = migrateMangaUseCase, sourcePreferences = sourcePreferences)
        model.seedReadyToMigrate(origin, target)

        model.confirmMigration(replace = false)
        advanceUntilIdle()

        assertTrue(model.state.value.step is BestVersionStep.Error, "expected Error, got ${model.state.value.step}")
        assertTrue(!model.state.value.isMigrating)
        assertTrue(NonUndoableEventJournal.isEmpty(), "a NotStarted outcome must never record a success receipt")
        coVerify(exactly = 1) { migrateMangaUseCase(origin, target, false, any(), any()) }
    }

    @Test
    fun `overlapping matcher and migration reuse one group after reviewing any changed membership`() = runTest {
        for (matcherFirst in listOf(true, false)) {
            val repo = FakeTasteRepository()
            val links = GetCrossSourceMangaLinks(repo)
            val identity = identityController(repo)
            val origin = manga(1L, "/origin")
            val matched = manga(2L, "/match")
            val migrated = manga(3L, "/migrate", id = 99L)
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            suspend fun persist(batch: List<CrossSourceMangaLink>) {
                entered.complete(Unit)
                release.await()
                repo.upsertCrossSourceMangaLinks(batch)
            }
            val writer = CrossExtensionGroupSelection(links, identity, ::persist)
            val migrate = mockk<MigrateMangaUseCase>()
            coEvery { migrate(any(), any(), any(), any(), any()) } returns MigrationOutcome.NotStarted(null)
            val model = buildModel(
                groupRepository = repo,
                groupTransaction = { write ->
                    entered.complete(Unit)
                    release.await()
                    write()
                },
                migrateMangaUseCase = migrate,
                identityDecisionController = identity,
            )
            model.seedReadyToMigrate(origin, migrated)
            suspend fun applyMatch() {
                assertEquals(MatchGroupWrite.SAVED, writer.apply(origin, listOf(matched), listOf(matched)))
            }

            if (matcherFirst) launch { applyMatch() } else model.confirmMigration(replace = false)
            entered.await()
            if (matcherFirst) model.confirmMigration(replace = false) else launch { applyMatch() }
            advanceUntilIdle()
            release.complete(Unit)
            advanceUntilIdle()

            if (matcherFirst) {
                assertEquals(BestVersionStep.Error(BestVersionErrorReason.GroupReviewRequired), model.state.value.step)
                assertEquals(setOf(origin.url, matched.url), links.awaitAll().map { it.url }.toSet())
                coVerify(exactly = 0) { migrate(any(), any(), any(), any(), any()) }

                model.acknowledgeMigration()
                model.seedReadyToMigrate(origin, migrated)
                model.confirmMigration(replace = false)
                advanceUntilIdle()
            }
            coVerify(exactly = 1) { migrate(any(), any(), any(), any(), any()) }
            val result = links.awaitAll()
            assertEquals(setOf(origin.url, matched.url, migrated.url), result.map { it.url }.toSet())
            assertEquals(1, result.map { it.groupId }.distinct().size)
        }
    }

    @Test
    fun `target-only group refuses an origin rejected by an unselected sibling`() = runTest {
        val repo = FakeTasteRepository()
        val links = GetCrossSourceMangaLinks(repo)
        val identity = identityController(repo)
        val origin = manga(1L, "/origin")
        val target = manga(2L, "/target", id = 99L)
        val sibling = manga(3L, "/sibling")
        repo.upsertCrossSourceMangaLinks(listOf(target, sibling).map { CrossSourceMangaLink(it.source, it.url, "g", it.title, 1, 1) })
        identity.mutate(CrossSourceIdentityDecisionPolicy.canonicalPair(origin.recordKey(), sibling.recordKey()), CrossSourceIdentityMutation.REJECT)
        val migrate = mockk<MigrateMangaUseCase>()
        val model = buildModel(
            groupRepository = repo,
            groupTransaction = { error("Rejected siblings must block the transaction") },
            migrateMangaUseCase = migrate,
            identityDecisionController = identity,
        )
        model.seedReadyToMigrate(origin, target)
        model.confirmMigration(replace = false)
        advanceUntilIdle()
        assertEquals(BestVersionStep.Error(BestVersionErrorReason.GroupConflict), model.state.value.step)
        assertEquals(null, links.awaitBySourceUrl(origin.source, origin.url))
        coVerify(exactly = 0) { migrate(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `ungrouped origin reuses target group and preserves its primary even on migration failure`() = runTest {
        val origin = manga(1L, "/origin")
        val target = manga(2L, "/target", id = 99L)
        val sibling = manga(3L, "/sibling")
        val groupId = "target-group"
        val targetLink = CrossSourceMangaLink(target.source, target.url, groupId, target.title, 2L, 2L)
        val siblingLink = CrossSourceMangaLink(sibling.source, sibling.url, groupId, sibling.title, 3L, 3L)
        val chosen = CrossSourceGroupPrimary(groupId, sibling.source, sibling.url, updatedAt = 4L)
        val repo = FakeTasteRepository()
        val identity = identityController(repo)
        repo.upsertCrossSourceMangaLinks(listOf(targetLink, siblingLink))
        repo.upsertCrossSourceGroupPrimary(chosen)
        val originalPair = CrossSourceIdentityDecisionPolicy.canonicalPair(target.recordKey(), sibling.recordKey())
        identity.mutate(originalPair, CrossSourceIdentityMutation.CONFIRM)
        val originalDecision = repo.getCrossSourceIdentityDecision(originalPair)
        assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(originalDecision))
        val newPair = CrossSourceIdentityDecisionPolicy.canonicalPair(origin.recordKey(), target.recordKey())

        val migration = mockk<MigrateMangaUseCase>()
        coEvery { migration(origin, target, false, any(), any()) } coAnswers {
            assertEquals(groupId, repo.getCrossSourceMangaLinkBySourceUrl(origin.source, origin.url)?.groupId)
            assertEquals(chosen, repo.getCrossSourceGroupPrimary(groupId))
            assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(repo.getCrossSourceIdentityDecision(newPair)))
            MigrationOutcome.NotStarted(IllegalStateException("copy unavailable"))
        }
        val model = buildModel(
            groupRepository = repo,
            migrateMangaUseCase = migration,
            identityDecisionController = identity,
        )
        model.seedReadyToMigrate(origin, target)

        model.confirmMigration(replace = false)
        advanceUntilIdle()

        assertEquals(setOf(origin.url, target.url, sibling.url), repo.getCrossSourceMangaLinksByGroupId(groupId).map { it.url }.toSet())
        assertEquals(siblingLink, repo.getCrossSourceMangaLinkBySourceUrl(sibling.source, sibling.url))
        assertEquals(listOf(chosen), repo.getAllCrossSourceGroupPrimaries())
        assertEquals(originalDecision, repo.getCrossSourceIdentityDecision(originalPair))
        assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(repo.getCrossSourceIdentityDecision(newPair)))
        assertEquals(setOf(originalPair, newPair), repo.getAllCrossSourceIdentityDecisions().map { it.pair }.toSet())
        coVerify(exactly = 1) { migration(origin, target, false, any(), any()) }
        assertTrue(model.state.value.step is BestVersionStep.Error)
        assertEquals(true, model.state.value.migrationFailure?.linkSaved)
        assertEquals(false, model.state.value.migrationFailure?.mayHavePartialChanges)
    }

    private data class PairGroups(
        val origin: Manga,
        val target: Manga,
        val links: List<CrossSourceMangaLink>,
        val primary: CrossSourceGroupPrimary,
        val repository: FakeTasteRepository,
    )

    private suspend fun savedPairGroups(targetIsPrimary: Boolean, connectTargetGroup: Boolean = true): PairGroups {
        val origin = manga(1L, "/origin").copy(ogTitle = "Same title")
        val target = manga(2L, "/target", 99L).copy(ogTitle = "Same title")
        val sourceSibling = manga(3L, "/target-sibling")
        val originSibling = manga(4L, "/origin-sibling")
        val links = listOf(origin, target, sourceSibling, originSibling).mapIndexed { index, manga ->
            val group = if (manga == origin || manga == originSibling) "origin-group" else "target-group"
            CrossSourceMangaLink(manga.source, manga.url, group, manga.title, index + 1L, index + 1L)
        }
        val primary = if (targetIsPrimary) target else sourceSibling
        val chosen = CrossSourceGroupPrimary("target-group", primary.source, primary.url, updatedAt = 5L)
        val repo = FakeTasteRepository()
        repo.upsertCrossSourceMangaLinks(links)
        repo.upsertCrossSourceGroupPrimary(chosen)
        val identity = identityController(repo)
        identity.mutate(CrossSourceIdentityDecisionPolicy.canonicalPair(origin.recordKey(), originSibling.recordKey()), CrossSourceIdentityMutation.CONFIRM)
        if (connectTargetGroup) {
            identity.mutate(CrossSourceIdentityDecisionPolicy.canonicalPair(target.recordKey(), sourceSibling.recordKey()), CrossSourceIdentityMutation.CONFIRM)
        }
        return PairGroups(origin, target, links, chosen, repo)
    }

    @Test
    fun `final confirmation folds all connected members when the target is the source primary`() = runTest {
        assertFoldKeepsMembers(targetIsPrimary = true, destinationHasPrimary = false)
    }

    @Test
    fun `final confirmation folds all connected members when the source primary is a sibling`() = runTest {
        assertFoldKeepsMembers(targetIsPrimary = false, destinationHasPrimary = true)
    }

    private suspend fun assertFoldKeepsMembers(targetIsPrimary: Boolean, destinationHasPrimary: Boolean) {
        val fixture = savedPairGroups(targetIsPrimary)
        val (origin, target, originalLinks, sourcePrimary, repository) = fixture
        val destinationPrimary = CrossSourceGroupPrimary("origin-group", origin.source, origin.url, updatedAt = 9L)
        if (destinationHasPrimary) repository.upsertCrossSourceGroupPrimary(destinationPrimary)
        val migration = mockk<MigrateMangaUseCase>()
        coEvery { migration(origin, target, false, any(), any()) } coAnswers {
            assertEquals(originalLinks.map { it.recordKey() }.toSet(), repository.getCrossSourceMangaLinksByGroupId("origin-group").map { it.recordKey() }.toSet())
            MigrationOutcome.NotStarted(cause = IllegalStateException("copy unavailable"))
        }
        var transactions = 0
        val model = buildModel(
            migrateMangaUseCase = migration,
            groupRepository = repository,
            identityDecisionController = identityController(repository),
            groupTransaction = { operation ->
                transactions++
                operation()
            },
        )
        model.seedReadyToMigrate(origin, target)
        assertEquals(originalLinks.toSet(), repository.getAllCrossSourceMangaLinks().toSet())
        val bridge = CrossSourceIdentityDecisionPolicy.canonicalPair(origin.recordKey(), target.recordKey())
        assertEquals(null, repository.getCrossSourceIdentityDecision(bridge))

        model.confirmMigration(replace = false)
        model.state.first { it.step is BestVersionStep.Error }

        assertEquals(1, transactions)
        assertTrue(repository.getCrossSourceMangaLinksByGroupId("target-group").isEmpty())
        assertEquals(null, repository.getCrossSourceGroupPrimary("target-group"))
        val primary = repository.getCrossSourceGroupPrimary("origin-group")
        if (destinationHasPrimary) {
            assertEquals(destinationPrimary, primary)
        } else {
            assertEquals(sourcePrimary.source to sourcePrimary.url, checkNotNull(primary).let { it.source to it.url })
        }
        assertEquals(
            originalLinks.filter { it.groupId == "origin-group" }.toSet(),
            repository.getCrossSourceMangaLinksByGroupId("origin-group").filter { it.source == 1L || it.source == 4L }.toSet(),
        )
        assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(repository.getCrossSourceIdentityDecision(bridge)))
        assertEquals(true, model.state.value.migrationFailure?.linkSaved)
    }

    @Test
    fun onlyFinalMigrationConfirmsAnUncoveredSiblingAndFoldsBothGroups() = runTest {
        val (origin, target, links, _, repo) = savedPairGroups(targetIsPrimary = true, connectTargetGroup = false)
        val sibling = links.single { it.url == "/target-sibling" }
        val pair = CrossSourceIdentityDecisionPolicy.canonicalPair(origin.recordKey(), sibling.recordKey())
        val migration = mockk<MigrateMangaUseCase>()
        coEvery { migration(any(), any(), any(), any(), any()) } returns MigrationOutcome.NotStarted(null)
        var commits = 0
        val model = buildModel(
            groupRepository = repo,
            migrateMangaUseCase = migration,
            groupTransaction = { write ->
                commits++
                val saved = write()
                assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(repo.getCrossSourceIdentityDecision(pair)))
                assertEquals(4, repo.getCrossSourceMangaLinksByGroupId("origin-group").size)
                saved
            },
        )
        model.seedReadyToMigrate(origin, target)
        assertEquals(0, commits)
        assertEquals(null, repo.getCrossSourceIdentityDecision(pair))
        assertEquals(links.toSet(), repo.getAllCrossSourceMangaLinks().toSet())

        model.confirmMigration(replace = false)
        advanceUntilIdle()
        assertEquals(1, commits)
        assertEquals(1, groupActions.size)
        assertEquals(true, model.state.value.migrationFailure?.linkSaved)
        coVerify(exactly = 1) { migration(origin, target, false, any(), any()) }
    }

    @Test
    fun `rejection and keep apart block connected groups before the bridge is saved`() = runTest {
        val rejected = savedPairGroups(targetIsPrimary = true)
        val left = rejected.links.last().recordKey()
        val right = rejected.links[2].recordKey()
        identityController(rejected.repository).mutate(CrossSourceIdentityDecisionPolicy.canonicalPair(left, right), CrossSourceIdentityMutation.REJECT)
        assertFoldBlocked(rejected, BestVersionErrorReason.GroupConflict)

        val apart = savedPairGroups(targetIsPrimary = true)
        assertFoldBlocked(apart, BestVersionErrorReason.GroupReviewRequired) { preferences ->
            preferences.sameNameGroupsKeptApart().set(setOf("origin-group,third-group,target-group"))
        }
    }

    @Test
    fun `a newer primary choice invalidates the fold confirmed by the open dialog`() = runTest {
        val fixture = savedPairGroups(targetIsPrimary = true)
        val (_, _, _, _, repo) = fixture
        val newer = CrossSourceGroupPrimary("target-group", 3L, "/target-sibling", updatedAt = 99L)
        assertFoldBlocked(fixture, BestVersionErrorReason.GroupReviewRequired) { repo.upsertCrossSourceGroupPrimary(newer) }
        assertEquals(newer, repo.getCrossSourceGroupPrimary("target-group"))
    }

    @Test
    fun `group write failure rolls back the bridge and every moved link`() = runTest(timeout = 30.seconds) {
        val fixture = savedPairGroups(targetIsPrimary = true)
        // The shared test JVM may have initialized DriverManager before SQLite was visible.
        Class.forName("org.sqlite.JDBC")
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { driver ->
            Database.Schema.create(driver)
            val database = Database(
                driver = driver,
                historyAdapter = History.Adapter(last_readAdapter = DateColumnAdapter),
                mangasAdapter = Mangas.Adapter(
                    genreAdapter = StringListColumnAdapter,
                    update_strategyAdapter = UpdateStrategyColumnAdapter,
                    memoAdapter = MemoColumnAdapter,
                ),
                chaptersAdapter = Chapters.Adapter(memoAdapter = MemoColumnAdapter),
            )
            // Acquiring a transaction parks a real worker. Keep it off the test scheduler.
            val handler = AndroidDatabaseHandler(
                database,
                driver,
                queryDispatcher = StandardTestDispatcher(testScheduler),
                transactionDispatcher = Dispatchers.IO,
            )
            val repo = TasteRepositoryImpl(handler)
            repo.upsertCrossSourceMangaLinks(fixture.links)
            repo.upsertCrossSourceGroupPrimary(fixture.primary)
            val identity = identityController(repo)
            fixture.repository.getAllCrossSourceIdentityDecisions().forEach {
                assertEquals(exh.recs.matching.CrossSourceIdentityMutationResult.APPLIED, identity.mutate(it.pair, CrossSourceIdentityMutation.CONFIRM))
            }
            val identityUndoCount = CrossSourceIdentityUndoJournal.snapshot().size
            driver.execute(
                null,
                """CREATE TRIGGER reject_fixture_fold BEFORE UPDATE OF group_id ON manga_cross_source_link
                    WHEN NEW.source = 3 AND NEW.group_id = 'origin-group'
                    BEGIN SELECT RAISE(ABORT, 'fixture fold failure'); END
                """.trimIndent(),
                0,
            )
            val migration = mockk<MigrateMangaUseCase>()
            val transactionFailure = CompletableDeferred<Exception>()
            val model = buildModel(
                migrateMangaUseCase = migration,
                groupRepository = repo,
                identityDecisionController = identity,
                groupTransaction = { operation ->
                    try {
                        handler.await(inTransaction = true) { operation() }
                    } catch (error: Exception) {
                        transactionFailure.complete(error)
                        throw error
                    }
                },
            )
            model.seedReadyToMigrate(fixture.origin, fixture.target)
            model.state.first { it.migrationConfirmation != null }
            model.confirmMigration(replace = false)
            withContext(Dispatchers.Default) {
                withTimeout(10.seconds) { model.state.first { it.migrationFailure != null } }
            }
            assertTrue(transactionFailure.isCompleted, "the attempt must have reached the transaction")
            assertTrue(transactionFailure.await().message.orEmpty().contains("fixture fold failure"))

            val bridge = CrossSourceIdentityDecisionPolicy.canonicalPair(fixture.origin.recordKey(), fixture.target.recordKey())
            assertEquals(null, repo.getCrossSourceIdentityDecision(bridge))
            assertEquals(fixture.links.toSet(), repo.getAllCrossSourceMangaLinks().toSet())
            assertEquals(listOf(fixture.primary), repo.getAllCrossSourceGroupPrimaries())
            assertEquals(identityUndoCount, CrossSourceIdentityUndoJournal.snapshot().size)
            coVerify(exactly = 0) { migration(any(), any(), any(), any(), any()) }
        }
    }

    private suspend fun assertFoldBlocked(
        fixture: PairGroups,
        reason: BestVersionErrorReason,
        afterDialogOpened: suspend (SourcePreferences) -> Unit = {},
    ) {
        val (origin, target, originalLinks, _, repo) = fixture
        val migration = mockk<MigrateMangaUseCase>()
        val prefs = SourcePreferences(FakePreferenceStore())
        val model = buildModel(
            migrateMangaUseCase = migration,
            sourcePreferences = prefs,
            groupRepository = repo,
            identityDecisionController = identityController(repo),
            groupTransaction = { error("Refused folds must not enter the transaction") },
        )
        model.seedReadyToMigrate(origin, target)
        afterDialogOpened(prefs)
        model.confirmMigration(replace = false)
        val result = model.state.first { it.step is BestVersionStep.Error }
        assertEquals(BestVersionStep.Error(reason), result.step)
        assertEquals(originalLinks.toSet(), repo.getAllCrossSourceMangaLinks().toSet())
        assertEquals(null, repo.getCrossSourceIdentityDecision(CrossSourceIdentityDecisionPolicy.canonicalPair(origin.recordKey(), target.recordKey())))
        coVerify(exactly = 0) { migration(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `failed identity confirmation does not add group membership or run migration`() = runTest {
        val origin = manga(source = 1L, url = "/origin")
        val target = manga(source = 2L, url = "/target")
        val groups = FakeTasteRepository()
        val link = CrossSourceMangaLink(target.source, target.url, "target-group", target.title, 2L, 2L)
        val chosen = CrossSourceGroupPrimary(link.groupId, target.source, target.url, updatedAt = 3L)
        groups.upsertCrossSourceMangaLinks(listOf(link))
        groups.upsertCrossSourceGroupPrimary(chosen)
        groups.transactionFailure = IllegalStateException("identity write unavailable")
        val attemptedPairs = mutableListOf<CrossSourceIdentityPair>()
        val identityStore = object : TasteRepository by groups {
            override suspend fun replaceCrossSourceIdentityDecisions(replacements: List<CrossSourceIdentityReplacement>): Boolean {
                attemptedPairs += replacements.map { requireNotNull(it.replacement).pair }
                return groups.replaceCrossSourceIdentityDecisions(replacements)
            }
        }
        val identityController = identityController(identityStore)
        val migrateMangaUseCase = mockk<MigrateMangaUseCase>(relaxed = true)
        val ratingActions = mockk<ConfirmedGroupTasteRatingActions>(relaxed = true)
        val model = buildModel(
            migrateMangaUseCase = migrateMangaUseCase,
            groupRepository = identityStore,
            identityDecisionController = identityController,
            confirmedGroupTasteRatingActions = ratingActions,
        )
        model.seedReadyToMigrate(origin, target)

        model.confirmMigration(replace = false)
        advanceUntilIdle()

        val pair = CrossSourceIdentityDecisionPolicy.canonicalPair(origin.recordKey(), target.recordKey())
        assertEquals(listOf(pair), attemptedPairs)
        assertEquals(listOf(link), groups.getAllCrossSourceMangaLinks())
        assertEquals(listOf(chosen), groups.getAllCrossSourceGroupPrimaries())
        assertTrue(groups.getAllCrossSourceIdentityDecisions().isEmpty())
        assertTrue(model.state.value.step is BestVersionStep.Error)
        assertEquals(false, model.state.value.migrationFailure?.linkSaved)
        coVerify(exactly = 0) { migrateMangaUseCase(any(), any(), any()) }
        coVerify(exactly = 0) { ratingActions.propagateToConfirmedMember(any(), any()) }
    }

    @Test
    fun `confirmMigration is a no-op when no target resolves for the selected key`() = runTest {
        val origin = manga(source = 1L, url = "/origin")
        val migrateMangaUseCase = mockk<MigrateMangaUseCase>(relaxed = true)
        val model = buildModel(migrateMangaUseCase = migrateMangaUseCase)
        model.forceOriginManga(origin)
        model.forceState(
            BestVersionCompareScreenModel.State(
                step = BestVersionStep.ConfirmCandidates,
                originManga = origin,
                // selectedBestKey points at a candidate that was never actually added to `candidates` --
                // e.g. it disappeared from the result set between selection and confirmation.
                selectedBestKey = MangaIdentityKey(source = 999L, url = "/missing"),
            ),
        )

        model.confirmMigration(replace = false)
        advanceUntilIdle()

        coVerify(exactly = 0) { migrateMangaUseCase(any(), any(), any()) }
        assertTrue(NonUndoableEventJournal.isEmpty())
        assertEquals(null, model.state.value.selectedBestKey, "a missing target must dismiss the migration dialog")
    }

    @Test
    fun `a cancelled migration propagates CancellationException out of the launched coroutine and records no receipt`() = runTest {
        // KMK Confirmed Blocker Remediation Corrective Completion Plan V3 2026-07-29 Phase A: the prior
        // version of this test (see V2's history) only asserted "no receipt recorded", which does not
        // distinguish a real rethrow from a broad catch(Exception) silently converting the cancellation
        // into a BestVersionStep.Error -- both leave the journal empty. This test instead asserts on the
        // launched coroutine's own terminal Job state (model.migrationJob), which can only end up
        // cancelled if confirmMigration() actually rethrows CancellationException instead of catching it.
        // It also positively asserts that the swallowing behavior's specific symptoms (an Error step, a
        // completed migration) never occur, which is exactly what the old broad catch produced instead.
        val origin = manga(source = 1L, url = "/origin")
        val target = manga(source = 2L, url = "/target", id = 99L)
        val sourcePreferences = SourcePreferences(FakePreferenceStore())
        sourcePreferences.evaluationMode().set(true)
        val migrateMangaUseCase = mockk<MigrateMangaUseCase>()
        val ratingActions = mockk<ConfirmedGroupTasteRatingActions>(relaxed = true)
        coEvery { migrateMangaUseCase(current = eq(origin), target = eq(target), replace = eq(false), presetFlags = any(), throttleFunc = any()) } throws
            CancellationException("migration cancelled")
        val model = buildModel(
            migrateMangaUseCase = migrateMangaUseCase,
            sourcePreferences = sourcePreferences,
            confirmedGroupTasteRatingActions = ratingActions,
        )
        model.seedReadyToMigrate(origin, target)

        model.confirmMigration(replace = false)
        advanceUntilIdle()

        val job = model.migrationJob
        assertTrue(job != null, "confirmMigration() must have launched a coroutine")
        assertTrue(job!!.isCancelled, "the CancellationException must propagate out of the coroutine, not be caught")
        assertTrue(!job.isActive, "the cancelled job must have actually completed, not be hung")
        assertTrue(NonUndoableEventJournal.isEmpty(), "a cancelled migration must never record a receipt")
        assertEquals(BestVersionStep.Error(BestVersionErrorReason.Interrupted), model.state.value.step)
        assertTrue(model.state.value.migrationFailure?.linkSaved == true)
        assertTrue(!model.state.value.migrationComplete, "a cancelled migration must never be marked complete")
        assertEquals(null, model.state.value.completedTargetMangaId, "a cancelled migration must never resolve a completed target")
        coVerify(exactly = 1) { ratingActions.propagateToConfirmedMember(origin, target) }
    }

    @Test
    fun `onDispose closes an executor-backed dispatcher this instance owns by default`() = runTest {
        // KMK V3 Phase B: the production default (ownedFixedThreadPoolDispatcherHandle()) is the only
        // handle that legitimately owns its executor -- proven here by exercising that exact default
        // rather than manually constructing an "owned" DispatcherHandle, so this test also stands as
        // regression coverage for the production wiring itself.
        val model = BestVersionCompareScreenModel(
            originMangaId = 1L,
            getMangaInteractor = mockk(relaxed = true) { coEvery { await(1L) } returns null },
            getChaptersByMangaId = mockk(relaxed = true),
            networkToLocalManga = mockk(relaxed = true),
            migrateMangaUseCase = mockk(relaxed = true),
            upsertQualitySignal = mockk(relaxed = true),
            sourcePreferences = SourcePreferences(FakePreferenceStore()),
            sourceManager = mockk(relaxed = true),
            isLowRamDevice = false,
            candidateSearchGateway = mockk(relaxed = true),
            getCrossSourceMangaLinks = mockk(relaxed = true),
            getCrossSourceGroupPrimary = mockk(relaxed = true),
            restoreCrossSourceGroupState = mockk(relaxed = true),
            identityController = identityController(),
            confirmedGroupTasteRatingActions = NoOpConfirmedGroupTasteRatingActions,
        )
        val handle = model.javaClass.getDeclaredField("dispatcherHandle").apply { isAccessible = true }.get(model) as DispatcherHandle
        val executorService = (handle.dispatcher as kotlinx.coroutines.ExecutorCoroutineDispatcher).executor as java.util.concurrent.ExecutorService

        model.onDispose()

        assertTrue(executorService.isShutdown, "onDispose must close the real executor this instance created and owns by default")
    }

    @Test
    fun `onDispose never closes a caller-supplied dispatcher unless its handle explicitly owns it`() = runTest {
        // KMK V3 Phase B: an externally-supplied executor-backed dispatcher, wrapped in a DispatcherHandle
        // that does NOT pass a close action (the default no-op), must never be shut down by this
        // instance -- ownership is decided by the handle's own contract, not by the dispatcher's runtime
        // type. This directly proves the bug V3 flagged: the old `is ExecutorCoroutineDispatcher` check
        // would have closed this dispatcher even though this instance never created it.
        val externalExecutor = Executors.newFixedThreadPool(1)
        val externalDispatcher = externalExecutor.asCoroutineDispatcher()
        val model = buildModel(dispatcherHandle = DispatcherHandle(externalDispatcher))

        model.onDispose()

        assertTrue(!externalExecutor.isShutdown, "a non-owning DispatcherHandle must never close a caller-supplied executor")
        externalExecutor.shutdown()
    }

    @Test
    fun `onDispose closes a caller-supplied dispatcher when its handle explicitly marks it owned`() = runTest {
        // KMK V3 Phase B: the flip side of the previous test -- a caller CAN opt an externally-created
        // executor into being closed by this instance, by supplying its own `close` action in the handle
        // it passes at construction. Ownership is explicit either way; never inferred.
        val externalExecutor = Executors.newFixedThreadPool(1)
        val externalDispatcher = externalExecutor.asCoroutineDispatcher()
        val model = buildModel(dispatcherHandle = DispatcherHandle(externalDispatcher, close = externalExecutor::shutdown))

        model.onDispose()

        assertTrue(externalExecutor.isShutdown, "a DispatcherHandle that explicitly wires close must be closed by onDispose")
    }

    @Test
    fun `onDispose never attempts to close a caller-supplied test dispatcher`() = runTest {
        // A TestDispatcher wrapped in the default no-op-close DispatcherHandle must never be closed --
        // this test exists to prove onDispose() doesn't throw or otherwise misbehave for it either.
        val model = buildModel(dispatcherHandle = DispatcherHandle(StandardTestDispatcher()))

        model.onDispose()
    }

    @Test
    fun `onDispose is idempotent -- a second call never invokes the close action twice`() = runTest {
        // KMK V3 Phase B: disposal must remain safe to call more than once. Counts close invocations
        // directly rather than relying on ExecutorService#shutdown's own idempotency, so this test would
        // fail if the guard in onDispose() were ever removed even for a close action that isn't naturally
        // idempotent.
        var closeCount = 0
        val model = buildModel(dispatcherHandle = DispatcherHandle(StandardTestDispatcher()) { closeCount++ })

        model.onDispose()
        model.onDispose()

        assertEquals(1, closeCount, "the close action must run exactly once even if onDispose() is called twice")
    }

    @Test
    fun `onDispose still cancels searchJob alongside the dispatcher handle close`() = runTest {
        // KMK V3 Phase B: guards against a refactor that accidentally drops the pre-existing
        // searchJob?.cancel() behavior while reworking dispatcher disposal.
        val model = buildModel()
        val job = kotlinx.coroutines.Job()
        val field = BestVersionCompareScreenModel::class.java.getDeclaredField("searchJob")
        field.isAccessible = true
        field.set(model, job)

        model.onDispose()

        assertTrue(job.isCancelled, "onDispose must still cancel searchJob")
    }
}
// KMK <--
