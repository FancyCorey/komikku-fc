package exh.recs.matching

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.service.TrackPreferences
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceProgress
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

class ConfirmedGroupLocalTrackingPropagatorTest {
    private val repository = mockk<LocalTrackerRepository>(relaxed = true)
    private val links = mockk<tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks>()
    private val identity = mockk<CrossSourceIdentityAuthorizationResolver>()
    private val members = listOf(
        CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
        CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
    )

    init {
        coEvery { links.awaitBySourceUrl(any(), any()) } answers { members.first { it.source == firstArg<Long>() } }
        coEvery { links.awaitByGroupId("group") } returns members
        coEvery { identity.confirmedGroupMembers(any(), any(), any()) } returns members
        coEvery { identity.isRejected(any(), any(), any(), any()) } returns false
    }

    private val propagator = ConfirmedGroupLocalTrackingPropagator(
        repository,
        getLinksOverride = links,
        identityResolverOverride = identity,
    )

    @Test
    fun `no existing local work leaves group unchanged`() = runTest {
        val origin = manga(1, "/origin")
        val target = manga(2, "/target")
        coEvery { repository.getWorkIdBySourceUrl(any(), any()) } returns null

        assertFalse(propagator.propagateIfAnyTracked(listOf(origin, target), enabled = true))
        coVerify(exactly = 0) { repository.upsertWork(any()) }
        coVerify(exactly = 0) { repository.upsertSource(any()) }
    }

    @Test
    fun `untracked confirmed sibling is attached to existing work`() = runTest {
        val origin = manga(1, "/origin")
        val target = manga(2, "/target")
        val work = LocalTrackedWork(
            id = "work-1",
            title = "Origin",
            normalizedTitle = "origin",
            status = tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.READING,
            lastChapterSource = 1,
            lastChapterNumber = 4.0,
            lastChapterUrl = "/chapter-4",
            lastChapterLabel = "Chapter 4",
            lastProgressAt = 10L,
            createdAt = 1L,
            updatedAt = 10L,
        )
        coEvery { repository.getWorkIdBySourceUrl(1, "/origin") } returns "work-1"
        coEvery { repository.getWorkIdBySourceUrl(2, "/target") } returns null
        coEvery { repository.getWork("work-1") } returns work

        assertTrue(propagator.propagateIfAnyTracked(listOf(origin, target), enabled = true))
        coVerify { repository.upsertSource(match { it.workId == "work-1" && it.source == 2L && it.url == "/target" }) }
        coVerify(exactly = 0) { repository.upsertWork(any()) }
    }

    @Test
    fun `a title newly attached to a tracked group takes the group rating`() = runTest {
        val origin = manga(1, "/origin")
        val target = manga(2, "/target")
        val ratingActions = mockk<ConfirmedGroupTasteRatingActions>(relaxed = true)
        val withRating = ConfirmedGroupLocalTrackingPropagator(
            repository,
            ratingActionsOverride = ratingActions,
            getLinksOverride = links,
            identityResolverOverride = identity,
        )
        coEvery { repository.getWorkIdBySourceUrl(1, "/origin") } returns "work-1"
        coEvery { repository.getWorkIdBySourceUrl(2, "/target") } returns null
        coEvery { repository.getWork("work-1") } returns work("work-1", "Origin", updatedAt = 10L)

        assertTrue(withRating.propagateIfAnyTracked(listOf(origin, target), enabled = true))

        coVerify(exactly = 1) { ratingActions.applyGroupRatingToJoinedMember(any(), target) }
        coVerify(exactly = 0) { ratingActions.applyGroupRatingToJoinedMember(any(), origin) }
    }

    @Test
    fun `separate existing works are consolidated before propagation`() = runTest {
        val origin = manga(1, "/origin")
        val target = manga(2, "/target")
        val canonical = work("work-1", "Origin", updatedAt = 20L).copy(createdAt = 1L)
        val duplicate = work("work-2", "Target", updatedAt = 30L).copy(createdAt = 2L, score = 8.5)
        val targetSource = source("work-2", 2, "/target")
        val targetProgress = LocalTrackedWorkSourceProgress(
            workId = "work-2",
            source = 2,
            url = "/target",
            chapterNumber = 12.0,
            chapterUrl = "/target/ch-12",
            chapterLabel = "Chapter 12",
            progressAt = 30L,
            updatedAt = 30L,
        )
        coEvery { repository.getWorkIdBySourceUrl(1, "/origin") } returns "work-1"
        coEvery { repository.getWorkIdBySourceUrl(2, "/target") } returns "work-2"
        coEvery { repository.getWork("work-1") } returns canonical
        coEvery { repository.getWork("work-2") } returns duplicate
        coEvery { repository.getSources("work-1") } returns emptyList()
        coEvery { repository.getSources("work-2") } returns listOf(targetSource)
        coEvery { repository.getSourceProgress("work-2", 2, "/target") } returns targetProgress
        coEvery { repository.getLists(any()) } returns emptyList()

        assertFalse(propagator.propagateIfAnyTracked(listOf(origin, target), enabled = true))
        coVerify(exactly = 0) { repository.consolidateWork(any(), any()) }

        assertTrue(propagator.propagateIfAnyTracked(listOf(origin, target), enabled = true, consolidateExistingWorks = true))

        coVerify(exactly = 1) { repository.consolidateWork("work-1", "work-2") }
        coVerify(exactly = 0) { repository.upsertSource(any()) }
    }

    @Test
    fun `matcher sharing preserves independently tracked works`() = runTest {
        val origin = manga(1, "/origin")
        val target = manga(2, "/target")
        coEvery { repository.getWorkIdBySourceUrl(1, "/origin") } returns "work-1"
        coEvery { repository.getWorkIdBySourceUrl(2, "/target") } returns "work-2"

        assertFalse(
            propagator.propagateIfAnyTracked(listOf(origin, target), enabled = true, consolidateExistingWorks = false) {},
        )
        coVerify(exactly = 0) { repository.consolidateWork(any(), any()) }
        coVerify(exactly = 0) { repository.upsertSource(any()) }
    }

    @Test
    fun `target order does not change oldest canonical identity`() = runTest {
        val origin = manga(1, "/origin")
        val target = manga(2, "/target")
        val older = work("work-older", "Origin", updatedAt = 20L).copy(createdAt = 1L)
        val newer = work("work-newer", "Target", updatedAt = 30L).copy(createdAt = 2L)

        suspend fun consolidateInOrder(targets: List<Manga>) {
            val orderRepository = mockk<LocalTrackerRepository>(relaxed = true)
            val orderPropagator = ConfirmedGroupLocalTrackingPropagator(
                orderRepository,
                getLinksOverride = links,
                identityResolverOverride = identity,
            )
            coEvery { orderRepository.getWorkIdBySourceUrl(1, "/origin") } returns "work-older"
            coEvery { orderRepository.getWorkIdBySourceUrl(2, "/target") } returns "work-newer"
            coEvery { orderRepository.getWork("work-older") } returns older
            coEvery { orderRepository.getWork("work-newer") } returns newer

            assertTrue(orderPropagator.propagateIfAnyTracked(targets, enabled = true, consolidateExistingWorks = true))
            coVerify(exactly = 1) { orderRepository.consolidateWork("work-older", "work-newer") }
        }

        consolidateInOrder(listOf(origin, target))
        consolidateInOrder(listOf(target, origin))
    }

    @Test
    fun `disabled propagation never attaches or consolidates confirmed versions`() = runTest {
        val origin = manga(1, "/origin")
        val target = manga(2, "/target")

        assertFalse(propagator.propagateIfAnyTracked(listOf(origin, target), enabled = false))

        coVerify(exactly = 0) { repository.getWorkIdBySourceUrl(any(), any()) }
        coVerify(exactly = 0) { repository.upsertSource(any()) }
        coVerify(exactly = 0) { repository.consolidateWork(any(), any()) }
    }

    @Test
    fun `rating an already tracked manga respects disabled linked-version propagation`() = runTest {
        val preferences = SourcePreferences(FakePreferenceStore()).also {
            it.confirmedTrackedVersionLocalTrackingPropagationEnabled().set(false)
        }
        val ratingPropagator = ConfirmedGroupLocalTrackingPropagator(repository, preferences)
        val origin = manga(1, "/origin")
        val target = manga(2, "/target")
        coEvery { repository.getWorkIdBySourceUrl(1, "/origin") } returns "work-1"
        coEvery { repository.getWorkIdBySourceUrl(2, "/target") } returns null

        assertTrue(ratingPropagator.ensureTrackedForRating(listOf(origin, target)))

        coVerify(exactly = 0) { repository.upsertSource(any()) }
        coVerify(exactly = 0) { repository.consolidateWork(any(), any()) }
    }

    @Test
    fun `rating creates only primary tracking when linked-version propagation is disabled`() = runTest {
        val store = FakePreferenceStore()
        val preferences = SourcePreferences(store).also {
            it.confirmedTrackedVersionLocalTrackingPropagationEnabled().set(false)
        }
        val queued = mutableListOf<Pair<Long, String>>()
        var saved: String? = null
        coEvery { repository.upsertSource(any()) } answers { saved = firstArg<LocalTrackedWorkSource>().workId }
        val ratingPropagator = ConfirmedGroupLocalTrackingPropagator(
            repository = repository,
            enqueue = { id, work -> queued += id to work },
            sourcePreferencesOverride = preferences,
            trackPreferencesOverride = TrackPreferences(store),
            getHistoryOverride = mockk<GetHistory>(relaxed = true),
            getChapterOverride = mockk<GetChapter>(relaxed = true),
            getChaptersByMangaIdOverride = mockk<GetChaptersByMangaId>(relaxed = true),
        )
        val origin = manga(1, "/origin").copy(id = 101L)
        val target = manga(2, "/target")
        coEvery { repository.getWorkIdBySourceUrl(any(), any()) } answers { saved }

        assertTrue(ratingPropagator.ensureTrackedForRating(listOf(origin, target)))
        assertTrue(ratingPropagator.ensureTrackedForRating(listOf(origin, target)))
        assertEquals(listOf(origin.id to checkNotNull(saved)), queued)

        coVerify(exactly = 1) { repository.upsertWork(any()) }
        coVerify(exactly = 1) {
            repository.upsertSource(match { it.source == origin.source && it.url == origin.url })
        }
        coVerify(exactly = 0) {
            repository.upsertSource(match { it.source == target.source && it.url == target.url })
        }
    }

    private fun manga(source: Long, url: String) = Manga.create().copy(source = source, url = url, ogTitle = url)

    private fun source(workId: String, source: Long, url: String) = LocalTrackedWorkSource(
        workId = workId,
        source = source,
        url = url,
        title = url,
        confidence = 100,
        confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
        createdAt = 1L,
        updatedAt = 1L,
    )

    private fun work(id: String, title: String, updatedAt: Long) = LocalTrackedWork(
        id = id,
        title = title,
        normalizedTitle = title.lowercase(),
        status = tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.READING,
        lastChapterSource = null,
        lastChapterNumber = null,
        lastChapterUrl = null,
        lastChapterLabel = null,
        lastProgressAt = null,
        createdAt = 1L,
        updatedAt = updatedAt,
    )
}
