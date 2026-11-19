package exh.recs.matching

import cafe.adriel.voyager.core.model.StateScreenModel
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import exh.util.DispatcherHandle
import exh.util.FakePreferenceStore
import exh.util.FakeTasteRepository
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.verify
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.interactor.ReplaceCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.SetMangaTasteBatch
import tachiyomi.domain.taste.interactor.UpsertCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

class MatchApplyConflictTest {
    @Test
    fun `conflicting groups keep the matcher open and block all three modes before writes`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val origin = Manga.create().copy(id = 1, source = 1, url = "/a", ogTitle = "Hero")
            val target = origin.copy(id = 2, source = 2, url = "/b")
            val repo = FakeTasteRepository()
            val before = listOf(origin, target).map { CrossSourceMangaLink(it.source, it.url, it.url, it.title, 1, 1) }
            repo.upsertCrossSourceMangaLinks(before)
            val get = mockk<GetManga>()
            coEvery { get.await(origin.id) } returns null // Keep the unrelated search pipeline idle.
            coEvery { get.await(target.url, target.source) } returns target
            val decisions = GetCrossSourceIdentityDecisions(repo)
            val setRating = mockk<SetMangaTasteBatch>()
            val update = mockk<UpdateManga>()
            val categories = mockk<SetMangaCategories>()
            val tracking = mockk<LocalTrackerRepository>()
            val taste = mockk<GetMangaTaste>()
            coEvery { taste.await(target.source, target.url) } returns null
            val modes = listOf(
                CrossExtensionMatchMode.Rating(MangaRating.LOVE),
                CrossExtensionMatchMode.Favorite,
                CrossExtensionMatchMode.LocalTracking(LocalTrackedWorkStatus.PLANNED),
            )
            for (mode in modes) {
                val model = CrossExtensionMatchScreenModel(
                    originMangaId = origin.id,
                    mode = mode,
                    sourcePreferences = SourcePreferences(FakePreferenceStore()),
                    sourceManager = mockk(),
                    networkToLocalManga = mockk(),
                    dispatcherHandle = DispatcherHandle(dispatcher),
                    getMangaInteractor = get,
                    setMangaTasteBatch = setRating,
                    getMangaTaste = taste,
                    updateManga = update,
                    getCategories = mockk(),
                    setMangaCategories = categories,
                    libraryPreferences = mockk(),
                    upsertCrossSourceMangaLinks = UpsertCrossSourceMangaLinks(repo),
                    getCrossSourceMangaLinks = GetCrossSourceMangaLinks(repo),
                    getCrossSourceIdentityDecisions = decisions,
                    identityController = CrossSourceIdentityDecisionController(decisions, ReplaceCrossSourceIdentityDecisions(repo)),
                    localTrackerRepository = tracking,
                    confirmedGroupLocalTrackingPropagator = mockk(),
                    confirmedGroupTasteRatingActions = mockk(),
                    getHistory = mockk(),
                    getChapter = mockk(),
                )
                model.javaClass.getDeclaredField("originManga").apply { isAccessible = true }.set(model, origin)
                @Suppress("UNCHECKED_CAST")
                val state = StateScreenModel::class.java.getDeclaredField("mutableState").apply { isAccessible = true }
                    .get(model) as MutableStateFlow<CrossExtensionMatchScreenModel.State>
                state.value = state.value.copy(
                    items = persistentMapOf(mockk<Source>() to MatchItemResult.Success(listOf(target))),
                    selectedKeys = setOf(MangaIdentityKey(target.source, target.url)),
                )

                var closed = false
                model.applyRating { closed = true }
                advanceUntilIdle()
                assertEquals(MatchGroupFeedback.MERGE_REQUIRED, state.value.groupFeedback)
                assertFalse(closed)
                assertFalse(state.value.isApplying)
                model.onDispose()
            }
            assertEquals(before.toSet(), repo.getAllCrossSourceMangaLinks().toSet())
            assertTrue(decisions.awaitAll().isEmpty())
            verify { listOf(setRating, update, categories, tracking) wasNot Called }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
