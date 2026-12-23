package exh.recs.bestversion

import cafe.adriel.voyager.core.model.StateScreenModel
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SChapterImpl
import exh.recs.matching.CrossSourceIdentityDecisionController
import exh.recs.matching.MangaIdentityKey
import exh.recs.matching.NoOpConfirmedGroupTasteRatingActions
import exh.util.DispatcherHandle
import exh.util.FakePreferenceStore
import exh.util.FakeTasteRepository
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.ReplaceCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.RestoreCrossSourceGroupState
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

// KMK R2-AUG-05-ACTUAL-BEST-VERSION-FAILURE-PATH -->
/**
 * Behavioral tests for [BestVersionCompareScreenModel.selectManualChapter] -- the bounded manual
 * chapter override required by the canonical contract so a user stuck with a disclosed Nearest
 * (non-exact) auto-match can pick a different chapter from THAT SAME candidate's own already-fetched
 * chapter list. Uses the same `forceState`-via-reflection harness as
 * [BestVersionCompareScreenModelConfirmMigrationTest] to seed a ready state without driving the real
 * network search pipeline.
 */
class BestVersionManualChapterSelectionTest {

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun manga(source: Long, url: String, id: Long = source) =
        Manga.create().copy(id = id, source = source, url = url, ogTitle = "Manga $url", favorite = false)

    private fun chapter(number: Float, name: String = "Chapter $number", url: String = "/ch/$number"): SChapter =
        SChapterImpl().apply {
            this.name = name
            this.chapter_number = number
            this.url = url
        }

    @Suppress("UNCHECKED_CAST")
    private fun BestVersionCompareScreenModel.forceState(newState: BestVersionCompareScreenModel.State) {
        val field = StateScreenModel::class.java.getDeclaredField("mutableState")
        field.isAccessible = true
        (field.get(this) as MutableStateFlow<BestVersionCompareScreenModel.State>).value = newState
    }

    private fun identityController(): CrossSourceIdentityDecisionController {
        val repository = FakeTasteRepository()
        return CrossSourceIdentityDecisionController(
            GetCrossSourceIdentityDecisions(repository),
            ReplaceCrossSourceIdentityDecisions(repository),
        )
    }

    private fun buildModel(
        getManga: GetManga = mockk<GetManga>(relaxed = true).apply { coEvery { await(1L) } returns null },
        links: GetCrossSourceMangaLinks = mockk(relaxed = true),
        sourceManager: SourceManager = mockk(relaxed = true),
        chapters: GetChaptersByMangaId = mockk(relaxed = true),
        useSavedGroups: Boolean = false,
    ): BestVersionCompareScreenModel {
        return BestVersionCompareScreenModel(
            originMangaId = 1L,
            sourcePreferences = SourcePreferences(FakePreferenceStore()),
            sourceManager = sourceManager,
            getMangaInteractor = getManga,
            getChaptersByMangaId = chapters,
            networkToLocalManga = mockk(relaxed = true),
            migrateMangaUseCase = mockk(relaxed = true),
            upsertQualitySignal = mockk(relaxed = true),
            isLowRamDevice = false,
            dispatcherHandle = DispatcherHandle(StandardTestDispatcher()),
            candidateSearchGateway = mockk(relaxed = true),
            getCrossSourceMangaLinks = links,
            getCrossSourceGroupPrimary = mockk(relaxed = true),
            restoreCrossSourceGroupState = mockk(relaxed = true),
            identityController = identityController(),
            confirmedGroupTasteRatingActions = NoOpConfirmedGroupTasteRatingActions,
            useSavedGroups = useSavedGroups,
            localTrackerRepository = { mockk<LocalTrackerRepository>(relaxed = true) },
        )
    }

    @Test
    fun `saved group bypasses search and keeps editions with different titles and unavailable entries`() = runTest {
        val origin = manga(1L, "/origin")
        val alternate = manga(2L, "/different-name")
        val missing = CrossSourceMangaLink(3L, "/missing", "group", "Missing edition", 1L, 1L)
        val originLink = CrossSourceMangaLink(origin.source, origin.url, "group", origin.title, 1L, 1L)
        val alternateLink = CrossSourceMangaLink(alternate.source, alternate.url, "group", alternate.title, 1L, 1L)
        val getManga = mockk<GetManga> {
            coEvery { await(origin.id) } returns origin
            coEvery { await(alternate.url, alternate.source) } returns alternate
            coEvery { await(missing.url, missing.source) } returns null
        }
        val links = mockk<GetCrossSourceMangaLinks> {
            coEvery { awaitBySourceUrl(origin.source, origin.url) } returns originLink
            coEvery { awaitByGroupId("group") } returns listOf(originLink, alternateLink, missing)
        }
        val sourceManager = mockk<SourceManager> {
            io.mockk.every { getOrStub(alternate.source) } returns StubSource(alternate.source, "en", "Alternate")
            io.mockk.every { get(alternate.source) } returns null
        }
        val chapters = mockk<GetChaptersByMangaId> {
            coEvery { await(origin.id) } returns listOf(Chapter.create().copy(id = 5L, name = "Chapter 5", chapterNumber = 5.0))
        }
        val model = buildModel(getManga, links, sourceManager, chapters, useSavedGroups = true)
        try {
            runCurrent()
            val state = model.state.value
            assertEquals(false, state.needsGroupSetup)
            assertEquals(BestVersionStep.SelectChapter, state.step)
            assertEquals(listOf(origin, alternate), state.compareCandidates)
            assertEquals(listOf(missing), state.unresolvedGroupMembers)
            assertEquals(
                CandidateChapterState.ChapterError(BestVersionErrorReason.SourceUnavailable),
                state.candidateChapters[MangaIdentityKey(alternate.source, alternate.url)],
            )
        } finally {
            model.onDispose()
        }
    }

    @Test
    fun `selectManualChapter picks a chapter from the candidate's own fetched list and discloses Manual`() {
        val origin = manga(1L, "/origin")
        val candidate = manga(2L, "/candidate")
        val key = MangaIdentityKey(candidate.source, candidate.url)
        val nearestMatch = chapter(12f)
        val manuallyPicked = chapter(30f)
        val model = buildModel()
        model.forceState(
            BestVersionCompareScreenModel.State(
                step = BestVersionStep.SelectChapter,
                originManga = origin,
                candidateChapters = persistentMapOf(
                    key to CandidateChapterState.Available(
                        chapter = nearestMatch,
                        totalChapters = 2,
                        matchDisclosure = ChapterMatchDisclosure.Nearest(originChapterNumber = 145.0, candidateChapterNumber = 12.0),
                    ),
                ),
                candidatePreviews = mapOf(key to CandidatePreviewState.Loading).toPersistentMap(),
                candidateChapterLists = mapOf(key to listOf(nearestMatch, manuallyPicked)).toPersistentMap(),
            ),
        )

        model.selectManualChapter(key, manuallyPicked)
        assertEquals(null, model.state.value.candidatePreviews[key])
        assertEquals(1, model.state.value.candidatePreviewGenerations[key])

        val result = model.state.value.candidateChapters[key]
        assertEquals(true, result is CandidateChapterState.Available)
        result as CandidateChapterState.Available
        assertEquals(manuallyPicked, result.chapter)
        assertEquals(ChapterMatchDisclosure.Manual, result.matchDisclosure)
        assertEquals(2, result.totalChapters)
    }

    @Test
    fun `selected chapter identity survives equal numbers and reselection preserves its preview`() {
        val origin = manga(1L, "/origin")
        val key = MangaIdentityKey(origin.source, origin.url)
        val first = chapter(12f, url = "/first")
        val chosen = chapter(12f, url = "/chosen")
        val model = buildModel()
        model.forceState(
            BestVersionCompareScreenModel.State(
                originManga = origin,
                selectedChapterNumber = 12.0,
                candidateChapterLists = persistentMapOf(key to listOf(first, chosen)),
                candidateChapters = persistentMapOf(key to CandidateChapterState.Available(chosen, 2)),
                candidatePreviews = persistentMapOf(key to CandidatePreviewState.Loading),
                candidatePreviewGenerations = persistentMapOf(key to 3),
            ),
        )
        assertEquals("/chosen", model.state.value.comparisonChapter(model.state.value.originKey)?.url)

        model.selectManualChapter(key, chosen)

        assertEquals("/chosen", model.state.value.comparisonChapter(key)?.url)
        assertEquals(CandidatePreviewState.Loading, model.state.value.candidatePreviews[key])
        assertEquals(3, model.state.value.candidatePreviewGenerations[key])
    }

    @Test
    fun `selectManualChapter never substitutes a chapter from a different candidate's list`() {
        // KMK R2-AUG-05: side-effect-boundary requirement -- must never substitute another
        // candidate's/source's chapter while labeling it as this candidate's own selection.
        val origin = manga(1L, "/origin")
        val candidate = manga(2L, "/candidate")
        val key = MangaIdentityKey(candidate.source, candidate.url)
        val ownChapter = chapter(1f)
        val foreignChapter = chapter(99f, url = "/foreign/99")
        val model = buildModel()
        model.forceState(
            BestVersionCompareScreenModel.State(
                step = BestVersionStep.SelectChapter,
                originManga = origin,
                candidateChapters = persistentMapOf(
                    key to CandidateChapterState.Available(chapter = ownChapter, totalChapters = 1),
                ),
                candidateChapterLists = mapOf(key to listOf(ownChapter)).toPersistentMap(),
            ),
        )

        model.selectManualChapter(key, foreignChapter)

        val result = model.state.value.candidateChapters[key] as CandidateChapterState.Available
        assertEquals(ownChapter, result.chapter, "a chapter not in this candidate's own fetched list must never be accepted")
    }

    @Test
    fun `selectManualChapter is a no-op for a candidate with no fetched chapter list`() {
        val origin = manga(1L, "/origin")
        val candidate = manga(2L, "/candidate")
        val key = MangaIdentityKey(candidate.source, candidate.url)
        val model = buildModel()
        model.forceState(
            BestVersionCompareScreenModel.State(
                step = BestVersionStep.SelectChapter,
                originManga = origin,
                candidateChapters = persistentMapOf(key to CandidateChapterState.Unavailable),
            ),
        )

        model.selectManualChapter(key, chapter(1f))

        assertEquals(CandidateChapterState.Unavailable, model.state.value.candidateChapters[key])
        assertNull(model.state.value.candidateChapterLists[key])
    }
}
// KMK <--
