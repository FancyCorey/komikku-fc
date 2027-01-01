package exh.recs.matching

import cafe.adriel.voyager.core.model.StateScreenModel
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import exh.util.DispatcherHandle
import exh.util.EvaluationModeUndoJournal
import exh.util.FakePreferenceStore
import exh.util.FakeTasteRepository
import exh.util.GroupUndoJournal
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.interactor.InsertMangaTasteIfAbsent
import tachiyomi.domain.taste.interactor.ReplaceCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.SetMangaTasteBatch
import tachiyomi.domain.taste.interactor.UpsertCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.MangaTaste
import tachiyomi.domain.taste.repository.TasteRepository
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

class MatchApplyConflictTest {
    private val originalGroupUndoIds = GroupUndoJournal.snapshot().map { it.id }.toSet()

    @AfterEach
    fun removeTestGroupUndoEntries() {
        GroupUndoJournal.snapshot().filter { it.id !in originalGroupUndoIds }.forEach { GroupUndoJournal.removeById(it.id) }
    }

    @Test
    fun `favorite retains its separate conflict guard`() = runTest {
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
            for (mode in listOf(CrossExtensionMatchMode.Favorite)) {
                val model = matchModel(mode, origin, target, repo, dispatcher, setRating, update, categories, tracking, taste)

                var closed = false
                model.applyRating { closed = true }
                advanceUntilIdle()
                assertEquals(MatchGroupFeedback.MERGE_REQUIRED, model.state.value.groupFeedback)
                assertTrue(model.state.value.needsGroupReview)
                assertNull(model.state.value.reviewGroupId)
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
            ) { groupId, members, expectedMembers, _ ->
                val links = repo.getAllCrossSourceMangaLinks()
                assertEquals(expectedMembers.map { it.source to it.url }.toSet(), members.toSet())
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
            ) { groupId, receivers, expectedMembers, _ ->
                assertEquals("g", groupId)
                assertEquals(setOf(origin.source to origin.url, target.source to target.url), receivers.toSet())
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
                model.retryGroupSetup { closed = true }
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
                propagator = realPropagator(repo, tracking), insertRating = InsertMangaTasteIfAbsent(repo, manga),
            ) { _, _, _, _ -> ConfirmedGroupJoinSynchronizer.JoinOutcome(true) }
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
            coEvery { tracking.isLocalTrackingExcluded(any(), any()) } returns false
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
                enqueue = { id, workId ->
                    assertEquals(target.id, id)
                    assertEquals(work.id, workId)
                    stages += "queued"
                },
            ) { groupId, _, members, _ ->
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
                assertEquals(listOf("mapping", "tracking", "rating", "sharing", "queued"), stages)
                assertTrue(closed)
            } finally {
                model.onDispose()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    // KMK v0.9.0 -->
    // Explicit selections are admitted as one unit before local tracking or sharing.
    private class AutoCase(
        val origin: Manga,
        val target: Manga,
        val sibling: Manga,
        val other: Manga,
        val repo: FakeTasteRepository,
        val tracking: LocalTrackerRepository,
        val shares: MutableList<Pair<Set<CrossSourceRecordKey>, Set<CrossSourceRecordKey>>>,
        val summaries: MutableList<CrossExtensionMatchScreenModel.AutomaticTrackSummary>,
    ) {
        val queued = mutableListOf<Pair<Long, String>>()
        val queuedGroupJoins = mutableListOf<Triple<Long, String, CrossSourceMangaLink>>()
        val decisions = GetCrossSourceIdentityDecisions(repo)
        val identity = CrossSourceIdentityDecisionController(decisions, ReplaceCrossSourceIdentityDecisions(repo))
        fun pair(a: Manga, b: Manga) = CrossSourceIdentityDecisionPolicy.canonicalPair(a.recordKey(), b.recordKey())
        suspend fun groupOf(manga: Manga) = repo.getCrossSourceMangaLinkBySourceUrl(manga.source, manga.url)?.groupId
    }

    @Test
    fun missingOriginOrReplacedTargetStopsGroupConfirmation() = runAuto { dispatcher ->
        for (missingOrigin in listOf(true, false)) {
            val case = autoCase()
            val get = mockk<GetManga>()
            val model = matchModel(
                CrossExtensionMatchMode.Group, case.origin, case.target, case.repo, dispatcher,
                mockk(), mockk(), mockk(), case.tracking, mockk(), get = get,
            )
            if (missingOrigin) {
                coEvery { get.await(case.origin.url, case.origin.source) } returns null
            } else {
                coEvery { get.await(case.target.url, case.target.source) } returnsMany
                    listOf(case.target, case.target.copy(id = 999L))
            }
            val before = case.repo.getAllCrossSourceMangaLinks().toSet()
            val decisions = case.decisions.awaitAll()
            model.applyRating { error("stale selection must stay open") }
            advanceUntilIdle()
            assertEquals(MatchGroupFeedback.STALE, model.state.value.groupFeedback)
            assertEquals(before, case.repo.getAllCrossSourceMangaLinks().toSet())
            assertEquals(decisions, case.decisions.awaitAll())
            model.onDispose()
        }
    }

    /** The origin is tracked on its own; [target] shares a saved group with two versions that have no confirmation yet. */
    private suspend fun autoCase(): AutoCase {
        val origin = Manga.create().copy(id = 301, source = 71, url = "/origin", ogTitle = "Hero")
        val target = origin.copy(id = 302, source = 72, url = "/target")
        val sibling = origin.copy(id = 303, source = 73, url = "/sibling")
        val other = origin.copy(id = 304, source = 74, url = "/other")
        val repo = FakeTasteRepository()
        repo.upsertCrossSourceMangaLinks(listOf(target, sibling, other).map { CrossSourceMangaLink(it.source, it.url, "saved", it.title, 1, 1) })
        val tracking = mockk<LocalTrackerRepository>(relaxed = true)
        coEvery { tracking.getWorkIdBySourceUrl(any(), any()) } returns null
        coEvery { tracking.getWorkIdBySourceUrl(origin.source, origin.url) } returns "work"
        return AutoCase(origin, target, sibling, other, repo, tracking, mutableListOf(), mutableListOf())
    }

    private fun AutoCase.model(
        dispatcher: CoroutineDispatcher,
        extraTargets: List<Manga> = emptyList(),
        identityRepo: TasteRepository = repo,
        sharingResult: suspend () -> Boolean = { true },
        propagation: Boolean = false,
        showAutomaticSummary: Boolean = false,
    ) = matchModel(
        CrossExtensionMatchMode.LocalTracking(LocalTrackedWorkStatus.READING), origin, target, repo, dispatcher,
        mockk(), mockk(), mockk(), tracking, mockk(),
        ratingActions = mockk(relaxed = true), identityRepo = identityRepo,
        history = mockk { coEvery { await(any()) } returns emptyList() },
        // Group propagation runs inside the sharing step, which these tests record instead of running.
        preferences = SourcePreferences(FakePreferenceStore()).also {
            it.confirmedTrackedVersionLocalTrackingPropagationEnabled().set(propagation)
        },
        enqueue = { id, work -> queued += id to work },
        enqueueGroupJoin = { id, work, link -> queuedGroupJoins += Triple(id, work, link) },
        notify = { summaries += it },
        showAutomaticSummary = showAutomaticSummary,
        extraTargets = extraTargets,
    ) { _, _, expected, leftOut ->
        shares += expected to leftOut
        ConfirmedGroupJoinSynchronizer.JoinOutcome(sharingResult())
    }

    private fun runAuto(block: suspend kotlinx.coroutines.test.TestScope.(CoroutineDispatcher) -> Unit) = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            block(dispatcher)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `tracking confirms the selection and returns without a warning about other versions`() = runAuto { dispatcher ->
        val case = autoCase()
        val model = case.model(dispatcher, showAutomaticSummary = true)
        var closed = false
        model.applyRating { closed = true }
        advanceUntilIdle()

        assertTrue(closed)
        assertNull(model.state.value.automaticSummary)
        assertEquals("saved", case.groupOf(case.origin))
        assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(case.decisions.await(case.pair(case.origin, case.target))))
        // One group per manga: the versions already in the group are confirmed too, and none is left out of sharing.
        assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(case.decisions.await(case.pair(case.origin, case.sibling))))
        assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(case.decisions.await(case.pair(case.origin, case.other))))
        assertEquals(emptySet<CrossSourceRecordKey>(), case.shares.single().second)
        coVerify { case.tracking.upsertSource(match { it.workId == "work" && it.url == case.target.url }) }
        assertEquals(CrossExtensionMatchScreenModel.AutomaticTrackSummary(false, 1, 0, 0, true), case.summaries.single())
        model.onDispose()
    }

    @Test
    fun `tracking folds both selected groups and shares the full membership`() = runAuto { dispatcher ->
        val case = autoCase()
        val stranger = case.origin.copy(id = 305, source = 75, url = "/stranger")
        val strangerLink = CrossSourceMangaLink(stranger.source, stranger.url, "elsewhere", stranger.title, 1, 1)
        case.repo.upsertCrossSourceMangaLinks(listOf(strangerLink))
        val model = case.model(dispatcher, extraTargets = listOf(stranger))
        var closed = false
        model.applyRating { closed = true }
        advanceUntilIdle()

        assertTrue(closed)
        assertNull(model.state.value.groupFeedback)
        assertEquals("saved", case.groupOf(case.origin))
        assertEquals("saved", case.groupOf(stranger))
        assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(case.decisions.await(case.pair(case.origin, stranger))))
        assertEquals(0, case.summaries.single().otherGroup)
        assertEquals(2, case.summaries.single().added)
        assertEquals(setOf(case.origin, case.target, case.sibling, case.other, stranger).map { it.recordKey() }.toSet(), case.shares.single().first)
        assertTrue(case.shares.single().second.isEmpty())
        model.onDispose()
    }

    @Test
    fun `a selected rejection blocks the entire fold before tracking`() = runAuto { dispatcher ->
        val case = autoCase()
        val wrong = case.origin.copy(id = 306, source = 76, url = "/wrong")
        case.identity.mutate(case.pair(case.origin, wrong), CrossSourceIdentityMutation.REJECT)
        val rejection = case.decisions.await(case.pair(case.origin, wrong))
        val model = case.model(dispatcher, extraTargets = listOf(wrong))
        var closed = false
        model.applyRating { closed = true }
        advanceUntilIdle()

        assertFalse(closed)
        assertEquals(MatchGroupFeedback.REJECTED, model.state.value.groupFeedback)
        assertNull(case.groupOf(wrong))
        assertEquals(rejection, case.decisions.await(case.pair(case.origin, wrong)))
        assertNull(case.groupOf(case.origin))
        assertTrue(case.shares.isEmpty())
        coVerify(exactly = 0) { case.tracking.upsertSource(any()) }
        model.onDispose()
    }

    @Test
    fun `sources already tracked together show a brief message and return from the production flow`() = runAuto { dispatcher ->
        val case = autoCase()
        case.repo.upsertCrossSourceMangaLinks(listOf(CrossSourceMangaLink(case.origin.source, case.origin.url, "saved", case.origin.title, 1, 1)))
        listOf(case.target, case.sibling, case.other).forEach {
            case.identity.mutate(case.pair(case.origin, it), CrossSourceIdentityMutation.CONFIRM)
        }
        val model = case.model(dispatcher, showAutomaticSummary = true)
        var closeCount = 0
        model.applyRating { closeCount++ }
        advanceUntilIdle()

        assertEquals(1, closeCount)
        assertNull(model.state.value.automaticSummary)
        assertNull(model.state.value.groupFeedback)
        assertEquals(CrossExtensionMatchScreenModel.AutomaticTrackSummary(true, 0, 0, 0, true), case.summaries.single())
        model.onDispose()
    }

    @Test
    fun `tracking merges into the existing origin group without a skipped source notice`() = runAuto { dispatcher ->
        val case = autoCase()
        case.repo.upsertCrossSourceMangaLinks(listOf(CrossSourceMangaLink(case.origin.source, case.origin.url, "mine", case.origin.title, 1, 1)))
        val model = case.model(dispatcher, showAutomaticSummary = true)
        var closed = false
        model.applyRating { closed = true }
        advanceUntilIdle()

        assertTrue(closed)
        assertEquals("mine", case.groupOf(case.target))
        assertEquals("mine", case.groupOf(case.sibling))
        assertEquals("mine", case.groupOf(case.other))
        assertNull(model.state.value.automaticSummary)
        assertEquals(1, case.summaries.single().added)
        model.onDispose()
    }

    @Test
    fun `sharing that keeps failing is retried once and the reader still returns`() = runAuto { dispatcher ->
        val case = autoCase()
        val model = case.model(dispatcher, sharingResult = { false })
        var closed = false
        model.applyRating { closed = true }
        advanceUntilIdle()

        assertTrue(closed)
        assertEquals(2, case.shares.size)
        assertEquals("saved", case.groupOf(case.origin))
        assertFalse(case.summaries.single().sharingComplete)
        model.onDispose()
    }

    @Test
    fun `rejection between existing siblings blocks tracking without side effects`() = runAuto { dispatcher ->
        val case = autoCase()
        case.repo.upsertCrossSourceMangaLinks(listOf(CrossSourceMangaLink(case.origin.source, case.origin.url, "mine", case.origin.title, 1, 1)))
        case.identity.mutate(case.pair(case.sibling, case.other), CrossSourceIdentityMutation.REJECT)
        val prior = case.decisions.awaitAll()
        val before = case.repo.getAllCrossSourceMangaLinks().toSet()
        val model = case.model(dispatcher)
        var closed = false
        model.applyRating { closed = true }
        advanceUntilIdle()

        assertFalse(closed)
        assertEquals(before, case.repo.getAllCrossSourceMangaLinks().toSet())
        assertEquals(prior, case.decisions.awaitAll())
        assertTrue(case.shares.isEmpty())
        coVerify(exactly = 0) { case.tracking.upsertSource(any()) }
        assertEquals(MatchGroupFeedback.REJECTED, model.state.value.groupFeedback)
        model.onDispose()
    }

    private fun AutoCase.addHereModel(
        dispatcher: CoroutineDispatcher,
        identityRepo: TasteRepository = repo,
        sharingResult: suspend () -> Boolean = { true },
        propagation: Boolean = false,
    ) = model(dispatcher, identityRepo = identityRepo, sharingResult = sharingResult, propagation = propagation).also { model ->
        @Suppress("UNCHECKED_CAST")
        val state = StateScreenModel::class.java.getDeclaredField("mutableState").apply { isAccessible = true }
            .get(model) as MutableStateFlow<CrossExtensionMatchScreenModel.State>
        state.value = state.value.copy(selectedKeys = emptySet())
    }

    @Test
    fun addHereQueuesAttachmentOnlyAfterSharingRetryCompletes() = runAuto { dispatcher ->
        val case = autoCase()
        var work: String? = null
        coEvery { case.tracking.getWorkIdBySourceUrl(case.origin.source, case.origin.url) } answers { work }
        var attempts = 0
        val model = case.addHereModel(dispatcher, sharingResult = {
            work = "shared"
            ++attempts > 1
        })
        model.joinExistingGroup(case.savedGroup())
        advanceUntilIdle()
        assertTrue(case.queued.isEmpty())
        assertTrue(case.queuedGroupJoins.isEmpty())
        model.retryGroupSetup {}
        advanceUntilIdle()
        assertTrue(case.queued.isEmpty())
        val link = case.repo.getCrossSourceMangaLinkBySourceUrl(case.origin.source, case.origin.url)
        assertEquals(listOf(Triple(case.origin.id, "shared", link)), case.queuedGroupJoins)
        model.onDispose()
    }

    private fun AutoCase.savedGroup(members: List<Manga> = listOf(target, sibling, other)) =
        CrossExtensionMatchScreenModel.ExistingGroup("saved", target.title, members.map { it.recordKey() }, true)

    @Test
    fun `Add here with no selected results joins at once and confirms the whole group`() = runAuto { dispatcher ->
        val case = autoCase()
        val model = case.addHereModel(dispatcher)
        model.joinExistingGroup(case.savedGroup())
        advanceUntilIdle()

        assertEquals("saved", case.groupOf(case.origin))
        assertEquals(case.target.title, model.state.value.joinedGroupLabel)
        assertNull(model.state.value.groupFeedback)
        assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(case.decisions.await(case.pair(case.origin, case.target))))
        // One group per manga: the versions already in the group are confirmed too, and none is left out of sharing.
        assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(case.decisions.await(case.pair(case.origin, case.sibling))))
        assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(case.decisions.await(case.pair(case.origin, case.other))))
        assertEquals(emptySet<CrossSourceRecordKey>(), case.shares.single().second)
        model.onDispose()
    }

    @Test
    fun `Add here saves nothing when the group changed and offers the current groups`() = runAuto { dispatcher ->
        val case = autoCase()
        val model = case.addHereModel(dispatcher)
        model.joinExistingGroup(case.savedGroup(listOf(case.target, case.sibling)))
        advanceUntilIdle()

        assertEquals(MatchGroupFeedback.STALE, model.state.value.groupFeedback)
        assertNull(case.groupOf(case.origin))
        assertTrue(case.decisions.awaitAll().isEmpty())
        assertTrue(case.shares.isEmpty())
        model.onDispose()
    }

    @Test
    fun `Add here reports stale when membership is removed before tracking setup acquires the lock`() = runAuto { dispatcher ->
        val case = autoCase()
        coEvery { case.tracking.getWorkIdBySourceUrl(case.origin.source, case.origin.url) } returns null
        val sharingStarted = CompletableDeferred<Unit>()
        val finishSharing = CompletableDeferred<Unit>()
        val model = case.addHereModel(
            dispatcher,
            sharingResult = {
                sharingStarted.complete(Unit)
                finishSharing.await()
                true
            },
        )
        try {
            model.joinExistingGroup(case.savedGroup())
            sharingStarted.await()
            assertEquals("saved", case.groupOf(case.origin))

            GroupTrackingMembershipCoordinator.withMembershipLock {
                // Let sharing finish while a membership writer owns the lock. Setup must wait for the removal.
                finishSharing.complete(Unit)
                runCurrent()
                assertTrue(model.state.value.isApplying)
                assertNull(model.state.value.joinedGroupLabel)
                case.repo.deleteCrossSourceMangaLink(case.origin.source, case.origin.url)
            }
            advanceUntilIdle()

            assertNull(case.groupOf(case.origin))
            assertEquals(MatchGroupFeedback.STALE, model.state.value.groupFeedback)
            assertNull(model.state.value.joinedGroupLabel)
            assertFalse(model.state.value.isApplying)
            assertFalse(model.state.value.canRetryGroupSetup)
            coVerify(exactly = 0) { case.tracking.migrateSourceRelationship(any(), any(), any()) }
            coVerify(exactly = 0) { case.tracking.upsertSource(any()) }
        } finally {
            model.onDispose()
        }
    }

    @Test
    fun `a failed Add here save keeps the screen open and changes nothing`() = runAuto { dispatcher ->
        val case = autoCase()
        val failingDecisions = object : TasteRepository by case.repo {
            override suspend fun replaceCrossSourceIdentityDecisions(
                replacements: List<tachiyomi.domain.taste.model.CrossSourceIdentityReplacement>,
            ): Boolean = false
        }
        val model = case.addHereModel(dispatcher, identityRepo = failingDecisions)
        model.joinExistingGroup(case.savedGroup())
        advanceUntilIdle()

        assertEquals(CrossSourceIdentityMutationResult.FAILED, model.state.value.identityFeedback)
        assertNull(case.groupOf(case.origin))
        assertTrue(case.decisions.awaitAll().isEmpty())
        assertTrue(case.shares.isEmpty())
        model.onDispose()
    }

    @Test
    fun `Add here tracks an untracked manga with the chosen status when the group is not tracked`() = runAuto { dispatcher ->
        val case = autoCase()
        var savedWorkId: String? = null
        coEvery { case.tracking.getWorkIdBySourceUrl(case.origin.source, case.origin.url) } answers { savedWorkId }
        coEvery { case.tracking.migrateSourceRelationship(any(), null, any()) } answers {
            savedWorkId = firstArg<LocalTrackedWorkSource>().workId
        }
        val model = case.addHereModel(dispatcher)
        model.joinExistingGroup(case.savedGroup())
        advanceUntilIdle()

        assertEquals("saved", case.groupOf(case.origin))
        val work = slot<LocalTrackedWork>()
        val source = slot<LocalTrackedWorkSource>()
        coVerify(exactly = 1) { case.tracking.migrateSourceRelationship(capture(source), null, capture(work)) }
        assertEquals(LocalTrackedWorkStatus.READING, work.captured.status)
        assertEquals(work.captured.id, source.captured.workId)
        assertEquals(case.origin.source to case.origin.url, source.captured.source to source.captured.url)
        val link = case.repo.getCrossSourceMangaLinkBySourceUrl(case.origin.source, case.origin.url)
        assertEquals(listOf(Triple(case.origin.id, source.captured.workId, link)), case.queuedGroupJoins)
        assertTrue(case.queued.isEmpty())
        coVerify(exactly = 0) { case.tracking.upsertWork(any()) }
        coVerify(exactly = 0) { case.tracking.upsertSource(any()) }
        model.onDispose()
    }

    @Test
    fun `Add here joins the group tracking entry when sharing stopped early`() = runAuto { dispatcher ->
        val case = autoCase()
        coEvery { case.tracking.getWorkIdBySourceUrl(case.origin.source, case.origin.url) } returns null
        coEvery { case.tracking.getWorkIdBySourceUrl(case.target.source, case.target.url) } returns "group-work"
        val model = case.addHereModel(dispatcher, sharingResult = { false }, propagation = true)
        model.joinExistingGroup(case.savedGroup())
        advanceUntilIdle()

        assertEquals(MatchGroupFeedback.PARTIAL, model.state.value.groupFeedback)
        coVerify(exactly = 0) { case.tracking.upsertWork(any()) }
        coVerify { case.tracking.upsertSource(match { it.workId == "group-work" && it.url == case.origin.url }) }
        model.onDispose()
    }

    @Test
    fun `Add here again completes unfinished local setup without sharing again`() = runAuto { dispatcher ->
        val case = autoCase()
        coEvery { case.tracking.getWorkIdBySourceUrl(case.origin.source, case.origin.url) } returns null
        coEvery { case.tracking.migrateSourceRelationship(any(), null, any()) } throws IllegalStateException("source write failed")
        val model = case.addHereModel(dispatcher)
        model.joinExistingGroup(case.savedGroup())
        advanceUntilIdle()

        val saved = case.repo.getAllCrossSourceMangaLinks()
        assertEquals("saved", case.groupOf(case.origin))
        assertEquals(MatchGroupFeedback.SETUP_INCOMPLETE, model.state.value.groupFeedback)
        assertTrue(model.state.value.canRetryGroupSetup)
        assertNull(model.state.value.joinedGroupLabel)

        coEvery { case.tracking.migrateSourceRelationship(any(), null, any()) } returns Unit
        model.joinExistingGroup(case.savedGroup())
        advanceUntilIdle()

        assertEquals(saved, case.repo.getAllCrossSourceMangaLinks())
        assertEquals(1, case.shares.size)
        coVerify(exactly = 2) { case.tracking.migrateSourceRelationship(any(), null, any()) }
        assertNull(model.state.value.groupFeedback)
        assertEquals(case.target.title, model.state.value.joinedGroupLabel)
        model.onDispose()
    }

    @Test
    fun `Add here Retry setup completes both failed steps and keeps tracking failure visible until saved`() = runAuto { dispatcher ->
        val case = autoCase()
        coEvery { case.tracking.getWorkIdBySourceUrl(case.origin.source, case.origin.url) } returns null
        var trackingAttempts = 0
        coEvery { case.tracking.migrateSourceRelationship(any(), null, any()) } coAnswers {
            if (++trackingAttempts < 3) error("source write failed")
        }
        val model = case.addHereModel(dispatcher, sharingResult = { case.shares.size > 1 })
        model.joinExistingGroup(case.savedGroup())
        advanceUntilIdle()

        assertEquals(1, case.shares.size)
        assertEquals(1, trackingAttempts)
        assertEquals(MatchGroupFeedback.SETUP_INCOMPLETE, model.state.value.groupFeedback)
        assertNull(model.state.value.joinedGroupLabel)

        model.retryGroupSetup { error("Add here should stay on the matcher") }
        advanceUntilIdle()

        assertEquals(2, case.shares.size)
        assertEquals(2, trackingAttempts)
        assertEquals(MatchGroupFeedback.SETUP_INCOMPLETE, model.state.value.groupFeedback)
        assertNull(model.state.value.joinedGroupLabel)

        model.retryGroupSetup { error("Add here should stay on the matcher") }
        advanceUntilIdle()

        assertEquals(2, case.shares.size)
        assertEquals(3, trackingAttempts)
        assertNull(model.state.value.groupFeedback)
        assertEquals(case.target.title, model.state.value.joinedGroupLabel)
        model.onDispose()
    }

    @Test
    fun `Add here checks external trackers without changing an already tracked entry`() = runAuto { dispatcher ->
        val case = autoCase()
        val model = case.addHereModel(dispatcher)
        model.joinExistingGroup(case.savedGroup())
        advanceUntilIdle()

        assertEquals("saved", case.groupOf(case.origin))
        assertTrue(case.queued.isEmpty())
        val link = case.repo.getCrossSourceMangaLinkBySourceUrl(case.origin.source, case.origin.url)
        assertEquals(listOf(Triple(case.origin.id, "work", link)), case.queuedGroupJoins)
        coVerify(exactly = 0) { case.tracking.upsertWork(any()) }
        coVerify(exactly = 0) { case.tracking.upsertSource(any()) }
        coVerify(exactly = 0) { case.tracking.migrateSourceRelationship(any(), any(), any()) }
        model.onDispose()
    }

    @Test
    fun `Add here does not queue tracker linking for a replaced membership`() = runAuto { dispatcher ->
        val case = autoCase()
        val model = case.addHereModel(dispatcher, sharingResult = {
            val saved = checkNotNull(case.repo.getCrossSourceMangaLinkBySourceUrl(case.origin.source, case.origin.url))
            case.repo.upsertCrossSourceMangaLinks(listOf(saved.copy(updatedAt = saved.updatedAt + 1)))
            true
        })
        model.joinExistingGroup(case.savedGroup())
        advanceUntilIdle()

        assertEquals("saved", case.groupOf(case.origin))
        assertTrue(case.queuedGroupJoins.isEmpty())
        model.onDispose()
    }
    // KMK <--

    @Test
    fun ratingMergesSelectedGroupsButProtectsOldAndConcurrentRatings() = runAuto { dispatcher ->
        val case = autoCase()
        val origin = case.origin
        val target = case.target
        val sibling = case.sibling
        val repo = case.repo
        repo.upsertCrossSourceMangaLinks(listOf(CrossSourceMangaLink(origin.source, origin.url, "mine", origin.title, 1, 1)))
        val manual = MangaTaste(target.id, target.source, target.url, target.title, MangaRating.DISLIKE.value, 1, 1)
        repo.upsertMangaTaste(manual)
        val concurrent = MangaTaste(sibling.id, sibling.source, sibling.url, sibling.title, MangaRating.LIKE.value, 2, 2)
        val manga = mockk<MangaRepository>()
        coEvery { manga.getMangaByUrlAndSourceId(sibling.url, sibling.source) } coAnswers {
            repo.upsertMangaTaste(concurrent)
            sibling
        }
        val preferences = SourcePreferences(FakePreferenceStore()).apply {
            confirmedTrackedVersionLocalTrackingPropagationEnabled().set(false)
        }
        var shared = false
        val model = matchModel(
            CrossExtensionMatchMode.Rating(MangaRating.LOVE), origin, target, repo, dispatcher,
            mockk(), mockk(), mockk(), case.tracking, GetMangaTaste(repo),
            preferences = preferences, extraTargets = listOf(sibling), insertRating = InsertMangaTasteIfAbsent(repo, manga),
        ) { id, receivers, members, excluded ->
            assertEquals("mine", id)
            assertEquals(setOf(origin, target, sibling, case.other).map { it.recordKey() }.toSet(), members)
            assertEquals(members.map { it.source to it.url }.toSet(), receivers.toSet())
            assertTrue(excluded.isEmpty())
            shared = true
            ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
        }
        try {
            model.applyRating {}
            advanceUntilIdle()
            assertTrue(shared)
            assertEquals(manual, repo.getMangaTaste(target.source, target.url))
            assertEquals(concurrent, repo.getMangaTaste(sibling.source, sibling.url))
            assertEquals("mine", case.groupOf(case.other))
            coVerify(exactly = 0) { manga.getMangaByUrlAndSourceId(target.url, target.source) }
        } finally {
            model.onDispose()
        }
    }

    @Test
    fun addHereFoldsTheDisplayedOriginGroupAndRejectsChangedMembership() = runAuto { dispatcher ->
        val case = autoCase()
        val origin = case.origin
        val peer = origin.copy(id = 305, source = 75, url = "/peer")
        case.repo.upsertCrossSourceMangaLinks(
            listOf(origin, peer).map { CrossSourceMangaLink(it.source, it.url, "mine", it.title, 1, 1) },
        )
        val model = case.addHereModel(dispatcher)
        val stale = case.savedGroup().copy(originGroup = "mine", originMembers = setOf(origin.recordKey()))
        try {
            model.joinExistingGroup(stale)
            advanceUntilIdle()
            assertEquals(MatchGroupFeedback.STALE, model.state.value.groupFeedback)
            assertEquals("mine", case.groupOf(peer))
            assertTrue(case.decisions.awaitAll().isEmpty())
            assertTrue(case.shares.isEmpty())

            model.joinExistingGroup(stale.copy(originMembers = setOf(origin.recordKey(), peer.recordKey())))
            advanceUntilIdle()
            assertEquals("saved", case.groupOf(origin))
            assertEquals("saved", case.groupOf(peer))
            assertEquals(5, case.shares.single().first.size)
            assertTrue(case.shares.single().second.isEmpty())
            assertNull(model.state.value.groupFeedback)
        } finally {
            model.onDispose()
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
        history: GetHistory = mockk(),
        preferences: SourcePreferences = SourcePreferences(FakePreferenceStore()),
        identityRepo: TasteRepository = repo,
        notify: (CrossExtensionMatchScreenModel.AutomaticTrackSummary) -> Unit = {},
        showAutomaticSummary: Boolean = false,
        extraTargets: List<Manga> = emptyList(),
        enqueue: (Long, String) -> Unit = { _, _ -> },
        enqueueGroupJoin: (Long, String, CrossSourceMangaLink) -> Unit = { _, _, _ -> },
        get: GetManga = mockk(),
        insertRating: InsertMangaTasteIfAbsent = mockk(),
        share: suspend (
            String,
            List<Pair<Long, String>>,
            Set<CrossSourceRecordKey>,
            Set<CrossSourceRecordKey>,
        ) -> ConfirmedGroupJoinSynchronizer.JoinOutcome =
            { _, _, _, _ -> error("Conflict must stop before sharing") },
    ): CrossExtensionMatchScreenModel {
        coEvery { get.await(origin.id) } returns null
        coEvery { get.await(origin.url, origin.source) } returns origin
        coEvery { get.await(target.url, target.source) } returns target
        extraTargets.forEach { extra -> coEvery { get.await(extra.url, extra.source) } returns extra }
        val decisions = GetCrossSourceIdentityDecisions(repo)
        val model = CrossExtensionMatchScreenModel(
            originMangaId = origin.id,
            mode = mode,
            sourcePreferences = preferences,
            sourceManager = mockk(),
            networkToLocalManga = mockk(),
            dispatcherHandle = DispatcherHandle(dispatcher),
            enqueue = enqueue,
            enqueueGroupJoin = enqueueGroupJoin,
            getMangaInteractor = get,
            setMangaTasteBatch = setRating,
            insertRating = lazyOf(insertRating),
            getMangaTaste = taste,
            updateManga = update,
            getCategories = mockk(),
            setMangaCategories = categories,
            libraryPreferences = mockk(),
            upsertCrossSourceMangaLinks = UpsertCrossSourceMangaLinks(repo),
            getCrossSourceMangaLinks = GetCrossSourceMangaLinks(repo),
            getCrossSourceIdentityDecisions = decisions,
            identityController = CrossSourceIdentityDecisionController(decisions, ReplaceCrossSourceIdentityDecisions(identityRepo)),
            localTrackerRepository = tracking,
            confirmedGroupLocalTrackingPropagator = propagator,
            confirmedGroupTasteRatingActions = ratingActions,
            getHistory = history,
            getChapter = mockk(),
            hasReadChapters = { false },
            shareMatcherGroup = share,
            groupRepository = { repo },
            inGroupTransaction = { it() },
            recordGroupConfirmations = { _, _ -> },
            notify = notify,
            showAutomaticSummary = showAutomaticSummary,
        )
        model.javaClass.getDeclaredField("originManga").apply { isAccessible = true }.set(model, origin)
        @Suppress("UNCHECKED_CAST")
        val state = StateScreenModel::class.java.getDeclaredField("mutableState").apply { isAccessible = true }
            .get(model) as MutableStateFlow<CrossExtensionMatchScreenModel.State>
        state.value = state.value.copy(
            items = persistentMapOf(mockk<Source>() to MatchItemResult.Success(listOf(target) + extraTargets)),
            selectedKeys = (listOf(target) + extraTargets).mapTo(mutableSetOf()) { MangaIdentityKey(it.source, it.url) },
        )
        return model
    }
}
