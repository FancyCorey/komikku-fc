package exh.recs.matching

import cafe.adriel.voyager.core.model.StateScreenModel
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import exh.util.DispatcherHandle
import exh.util.EvaluationModeUndoJournal
import exh.util.FakePreferenceStore
import exh.util.FakeTasteRepository
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.verify
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.interactor.ReplaceCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.SetMangaTasteBatch
import tachiyomi.domain.taste.interactor.UpsertCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

class MatchApplyConflictTest {
    @Test
    fun `conflicting groups keep explicit rating favorite and tracking modes open before writes`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val origin = Manga.create().copy(id = 1, source = 1, url = "/a", ogTitle = "Hero")
            val target = origin.copy(id = 2, source = 2, url = "/b")
            val repo = FakeTasteRepository()
            val before = listOf(origin, target).map { CrossSourceMangaLink(it.source, it.url, it.url, it.title, 1, 1) }
            repo.upsertCrossSourceMangaLinks(before)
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
                val model = matchModel(mode, origin, target, repo, dispatcher, setRating, update, categories, tracking, taste)

                var closed = false
                model.applyRating { closed = true }
                advanceUntilIdle()
                assertEquals(MatchGroupFeedback.MERGE_REQUIRED, model.state.value.groupFeedback)
                assertFalse(closed)
                assertFalse(model.state.value.isApplying)
                model.onDispose()
            }
            assertEquals(before.toSet(), repo.getAllCrossSourceMangaLinks().toSet())
            assertTrue(decisions.awaitAll().isEmpty())
            verify { listOf(setRating, update, categories, tracking) wasNot Called }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `confirming the neutral selection folds covered groups before sharing`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val origin = Manga.create().copy(id = 1, source = 1, url = "/a", ogTitle = "Hero")
            val target = origin.copy(id = 2, source = 2, url = "/b")
            val repo = FakeTasteRepository()
            val sibling = target.copy(id = 3, source = 3, url = "/b-peer")
            val unrelated = target.copy(id = 4, source = 4, url = "/unrelated")
            val originPeer = target.copy(id = 5, source = 5, url = "/a-peer")
            val before = listOf(
                CrossSourceMangaLink(origin.source, origin.url, "z-origin", origin.title, 1, 1),
                CrossSourceMangaLink(target.source, target.url, "a-donor", target.title, 2, 2),
                CrossSourceMangaLink(sibling.source, sibling.url, "a-donor", sibling.title, 3, 3),
                CrossSourceMangaLink(originPeer.source, originPeer.url, "z-origin", originPeer.title, 4, 4),
                CrossSourceMangaLink(unrelated.source, unrelated.url, "disjoint", unrelated.title, 5, 5),
            )
            repo.upsertCrossSourceMangaLinks(before)
            val decisions = GetCrossSourceIdentityDecisions(repo)
            val identity = CrossSourceIdentityDecisionController(decisions, ReplaceCrossSourceIdentityDecisions(repo))
            identity.mutate(
                CrossSourceIdentityDecisionPolicy.canonicalPair(target.recordKey(), sibling.recordKey()),
                CrossSourceIdentityMutation.CONFIRM,
            )
            identity.mutate(
                CrossSourceIdentityDecisionPolicy.canonicalPair(origin.recordKey(), originPeer.recordKey()),
                CrossSourceIdentityMutation.CONFIRM,
            )
            val originPrimary = CrossSourceGroupPrimary("z-origin", origin.source, origin.url, 1)
            repo.upsertCrossSourceGroupPrimary(originPrimary)
            repo.upsertCrossSourceGroupPrimary(CrossSourceGroupPrimary("a-donor", sibling.source, sibling.url, 2))
            val setRating = mockk<SetMangaTasteBatch>()
            val update = mockk<UpdateManga>()
            val categories = mockk<SetMangaCategories>()
            val tracking = mockk<LocalTrackerRepository>()
            val taste = mockk<GetMangaTaste>()
            var shared = false
            val model = matchModel(
                CrossExtensionMatchMode.Group, origin, target, repo, dispatcher, setRating, update, categories, tracking, taste,
            ) { groupId, members, expectedMembers ->
                val links = repo.getAllCrossSourceMangaLinks()
                assertEquals(setOf(origin.source to origin.url, target.source to target.url), members.toSet())
                assertEquals("z-origin", groupId)
                assertEquals(setOf(origin.recordKey(), originPeer.recordKey(), target.recordKey(), sibling.recordKey()), expectedMembers)
                assertEquals(originPrimary, repo.getCrossSourceGroupPrimary("z-origin"))
                assertNull(repo.getCrossSourceGroupPrimary("a-donor"))
                assertNull(decisions.await(CrossSourceIdentityDecisionPolicy.canonicalPair(origin.recordKey(), sibling.recordKey())))
                assertEquals(expectedMembers, links.filter { it.groupId == groupId }.map { it.recordKey() }.toSet())
                assertEquals(before.last(), links.single { it.groupId == "disjoint" })
                assertEquals(before.first(), links.single { it.recordKey() == origin.recordKey() })
                shared = true
                ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
            }
            try {
                assertEquals(before.toSet(), repo.getAllCrossSourceMangaLinks().toSet())
                assertNull(decisions.await(CrossSourceIdentityDecisionPolicy.canonicalPair(origin.recordKey(), target.recordKey())))
                var closed = false
                model.applyRating { closed = true }
                advanceUntilIdle()
                assertTrue(shared)
                assertTrue(closed)
                assertFalse(model.state.value.isApplying)
                verify { listOf(taste, setRating, update, categories, tracking) wasNot Called }
            } finally {
                model.onDispose()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `Add here retries sharing without selected results or rewriting saved membership`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val origin = Manga.create().copy(id = 1, source = 1, url = "/a", ogTitle = "Hero")
            val target = origin.copy(id = 2, source = 2, url = "/b")
            val repo = FakeTasteRepository()
            repo.upsertCrossSourceMangaLinks(listOf(CrossSourceMangaLink(target.source, target.url, "g", target.title, 1, 1)))
            var attempts = 0
            val model = matchModel(
                CrossExtensionMatchMode.Group, origin, target, repo, dispatcher, mockk(), mockk(), mockk(), mockk(), mockk(),
            ) { groupId, receivers, expectedMembers ->
                assertEquals("g", groupId)
                assertEquals(listOf(origin.source to origin.url), receivers)
                assertEquals(setOf(origin.recordKey(), target.recordKey()), expectedMembers)
                ConfirmedGroupJoinSynchronizer.JoinOutcome(++attempts == 2)
            }

            try {
                model.toggleSelection(MangaIdentityKey(target.source, target.url))
                model.joinExistingGroup(CrossExtensionMatchScreenModel.ExistingGroup("g", target.title, listOf(target.recordKey()), true))
                advanceUntilIdle()
                val saved = repo.getAllCrossSourceMangaLinks()
                assertEquals(setOf(origin.recordKey(), target.recordKey()), saved.map { it.recordKey() }.toSet())
                assertTrue(model.state.value.selectedKeys.isEmpty())
                assertTrue(model.state.value.existingGroups.isEmpty())
                assertEquals(MatchGroupFeedback.PARTIAL, model.state.value.groupFeedback)

                var closed = false
                model.retrySharing { closed = true }
                advanceUntilIdle()
                assertEquals(2, attempts)
                assertNull(model.state.value.groupFeedback)
                assertEquals(target.title, model.state.value.joinedGroupLabel)
                assertEquals(saved, repo.getAllCrossSourceMangaLinks())
                assertFalse(closed)
            } finally {
                model.onDispose()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `explicit rating journals the committed target and sees confirmed links before propagation`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val existingHistory = EvaluationModeUndoJournal.snapshot().map { it.id }.toSet()
        try {
            val origin = Manga.create().copy(id = 101, source = 51, url = "/history-origin", ogTitle = "Hero")
            val target = origin.copy(id = 102, source = 52, url = "/history-target")
            val repo = FakeTasteRepository()
            val manga = mockk<MangaRepository>()
            coEvery { manga.getMangaByUrlAndSourceId(target.url, target.source) } returns target
            val tracking = mockk<LocalTrackerRepository>()
            var propagated = false
            coEvery { tracking.getWorkIdBySourceUrl(origin.source, origin.url) } coAnswers {
                assertConfirmedGroup(repo, origin, target)
                val rows = EvaluationModeUndoJournal.snapshot().filter { it.id !in existingHistory }
                val entry = rows.single()
                assertEquals(target.source, entry.source)
                assertEquals(target.url, entry.url)
                assertEquals(MangaRating.LOVE.value, entry.newRating)
                assertEquals(repo.getMangaTaste(target.source, target.url), entry.ratingWrite?.written)
                assertNull(repo.getMangaTaste(origin.source, origin.url))
                propagated = true
                null
            }
            coEvery { tracking.getWorkIdBySourceUrl(target.source, target.url) } returns null
            val model = matchModel(
                CrossExtensionMatchMode.Rating(MangaRating.LOVE), origin, target, repo, dispatcher,
                SetMangaTasteBatch(repo, manga), mockk(), mockk(), tracking, GetMangaTaste(repo),
                propagator = realPropagator(repo, tracking),
            )
            try {
                var closed = false
                model.applyRating { closed = true }
                advanceUntilIdle()
                assertTrue(propagated)
                assertTrue(closed)
            } finally {
                model.onDispose()
            }
        } finally {
            EvaluationModeUndoJournal.snapshot().filter { it.id !in existingHistory }
                .forEach { EvaluationModeUndoJournal.removeById(it.id) }
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `local tracking persists links and the selected source mapping before member rating and sharing`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val origin = Manga.create().copy(id = 201, source = 61, url = "/tracking-origin", ogTitle = "Hero")
            val target = origin.copy(id = 202, source = 62, url = "/tracking-target")
            val repo = FakeTasteRepository()
            val tracking = mockk<LocalTrackerRepository>()
            val ratings = mockk<ConfirmedGroupTasteRatingActions>()
            val stages = mutableListOf<String>()
            val mappings = mutableListOf<LocalTrackedWorkSource>()
            val work = LocalTrackedWork(
                id = "tracked-origin",
                title = origin.title,
                normalizedTitle = "hero",
                status = LocalTrackedWorkStatus.ON_HOLD,
                lastChapterSource = null,
                lastChapterNumber = null,
                lastChapterUrl = null,
                lastChapterLabel = null,
                lastProgressAt = null,
                createdAt = 1,
                updatedAt = 1,
            )
            coEvery { tracking.getWork(work.id) } returns work
            coEvery { tracking.getWorkIdBySourceUrl(origin.source, origin.url) } coAnswers {
                if (stages.lastOrNull() == "mapping") {
                    val mapping = mappings.single()
                    assertEquals(work.id, mapping.workId)
                    assertEquals(target.source to target.url, mapping.source to mapping.url)
                    stages += "tracking"
                }
                work.id
            }
            coEvery { tracking.getWorkIdBySourceUrl(target.source, target.url) } answers {
                mappings.singleOrNull()?.workId
            }
            coEvery { tracking.upsertSource(any()) } coAnswers {
                assertConfirmedGroup(repo, origin, target)
                mappings += firstArg<LocalTrackedWorkSource>()
                stages += "mapping"
            }
            coEvery { ratings.propagateToConfirmedMember(origin, target) } coAnswers {
                assertEquals(listOf("mapping", "tracking"), stages)
                stages += "rating"
            }
            val model = matchModel(
                CrossExtensionMatchMode.LocalTracking(LocalTrackedWorkStatus.ON_HOLD), origin, target, repo, dispatcher,
                mockk(), mockk(), mockk(), tracking, mockk(), propagator = realPropagator(repo, tracking), ratingActions = ratings,
            ) { groupId, _, members ->
                assertEquals(listOf("mapping", "tracking", "rating"), stages)
                assertEquals(setOf(origin.recordKey(), target.recordKey()), members)
                assertEquals(members, repo.getCrossSourceMangaLinksByGroupId(groupId).map { it.recordKey() }.toSet())
                stages += "sharing"
                ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
            }
            try {
                var closed = false
                model.applyRating { closed = true }
                advanceUntilIdle()
                assertEquals(listOf("mapping", "tracking", "rating", "sharing"), stages)
                assertTrue(closed)
            } finally {
                model.onDispose()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun realPropagator(repo: FakeTasteRepository, tracking: LocalTrackerRepository) =
        ConfirmedGroupLocalTrackingPropagator(
            repository = tracking,
            sourcePreferencesOverride = SourcePreferences(FakePreferenceStore()),
            getLinksOverride = GetCrossSourceMangaLinks(repo),
            identityResolverOverride = CrossSourceIdentityAuthorizationResolver(GetCrossSourceIdentityDecisions(repo)),
        )

    private suspend fun assertConfirmedGroup(repo: FakeTasteRepository, origin: Manga, target: Manga) {
        val persisted = repo.getAllCrossSourceMangaLinks()
        assertEquals(setOf(origin.recordKey(), target.recordKey()), persisted.map { it.recordKey() }.toSet())
        assertEquals(1, persisted.map { it.groupId }.distinct().size)
        val pair = CrossSourceIdentityDecisionPolicy.canonicalPair(origin.recordKey(), target.recordKey())
        assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(GetCrossSourceIdentityDecisions(repo).await(pair)))
    }

    private fun matchModel(
        mode: CrossExtensionMatchMode,
        origin: Manga,
        target: Manga,
        repo: FakeTasteRepository,
        dispatcher: CoroutineDispatcher,
        setRating: SetMangaTasteBatch,
        update: UpdateManga,
        categories: SetMangaCategories,
        tracking: LocalTrackerRepository,
        taste: GetMangaTaste,
        propagator: ConfirmedGroupLocalTrackingPropagator = mockk(),
        ratingActions: ConfirmedGroupTasteRatingActions = mockk(),
        share: suspend (String, List<Pair<Long, String>>, Set<CrossSourceRecordKey>) -> ConfirmedGroupJoinSynchronizer.JoinOutcome =
            { _, _, _ -> error("Conflict must stop before sharing") },
    ): CrossExtensionMatchScreenModel {
        val get = mockk<GetManga>()
        coEvery { get.await(origin.id) } returns null
        coEvery { get.await(target.url, target.source) } returns target
        val decisions = GetCrossSourceIdentityDecisions(repo)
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
            confirmedGroupLocalTrackingPropagator = propagator,
            confirmedGroupTasteRatingActions = ratingActions,
            getHistory = mockk(),
            getChapter = mockk(),
            shareMatcherGroup = share,
            groupRepository = { repo },
            inGroupTransaction = { it() },
            recordGroupConfirmations = { _, _ -> },
        )
        model.javaClass.getDeclaredField("originManga").apply { isAccessible = true }.set(model, origin)
        @Suppress("UNCHECKED_CAST")
        val state = StateScreenModel::class.java.getDeclaredField("mutableState").apply { isAccessible = true }
            .get(model) as MutableStateFlow<CrossExtensionMatchScreenModel.State>
        state.value = state.value.copy(
            items = persistentMapOf(mockk<Source>() to MatchItemResult.Success(listOf(target))),
            selectedKeys = setOf(MangaIdentityKey(target.source, target.url)),
        )
        return model
    }
}
