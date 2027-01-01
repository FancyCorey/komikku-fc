package eu.kanade.tachiyomi.ui.manga.track

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.track.TrackerManager
import exh.recs.matching.ConfirmedGroupLocalTrackingPropagator
import exh.recs.matching.ConfirmedMangaGroupTargets
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.history.model.History
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import java.util.Date

class LocalTrackingGroupHistorySourceTest {

    @Test
    fun `starting tracks confirmed targets and stores the latest read on the version that supplied it`() = runTest {
        val fixture = GroupFixture(propagationEnabled = true)
        val targets = fixture.start.create(fixture.origin, LocalTrackedWorkStatus.READING)

        assertEquals(listOf(fixture.origin, fixture.confirmed), targets)
        fixture.assertConfirmedGroupSeed(fixture.createdWork.captured)
        coVerify(exactly = 1) { fixture.repository.upsertWork(any()) }
    }

    @Test
    fun `batch setup creates the same confirmed group seed`() = runTest {
        val fixture = GroupFixture(propagationEnabled = true)
        val result = fixture.start.completeBatchSetup(
            fixture.origin,
            LocalTrackedWorkStatus.READING,
            StartLocalTracking.BatchSetup(),
        ) { true }

        assertEquals(StartLocalTracking.BatchSetupResult.COMPLETE, result)
        fixture.assertConfirmedGroupSeed(fixture.createdWork.captured)
        coVerify(exactly = 1) { fixture.repository.migrateSourceRelationship(any(), null, any()) }
    }

    @Test
    fun `disabling propagation seeds only from the origin even when a confirmed sibling was read later`() = runTest {
        val fixture = GroupFixture(propagationEnabled = false)
        val targets = fixture.start.create(fixture.origin, LocalTrackedWorkStatus.READING)

        assertEquals(listOf(fixture.origin), targets)
        assertEquals(fixture.origin.source, fixture.createdWork.captured.lastChapterSource)
        assertEquals(fixture.originChapter.url, fixture.createdWork.captured.lastChapterUrl)
        assertEquals(setOf(fixture.origin.source to fixture.origin.url), fixture.savedSources.keys)
        coVerify(exactly = 0) { fixture.history.await(fixture.confirmed.id) }
        coVerify(exactly = 0) { fixture.chapters.await(fixture.confirmed.id) }
    }

    private class GroupFixture(propagationEnabled: Boolean) {
        val origin = manga(1)
        val confirmed = manga(2)
        private val legacyOnly = manga(3)
        private val rejected = manga(4)
        val originChapter = chapter(origin, id = 11, number = 50.0)
        private val confirmedChapter = chapter(confirmed, id = 21, number = 8.0)
        private val earlierConfirmedChapter = chapter(confirmed, id = 22, number = 7.0)

        val createdWork = slot<LocalTrackedWork>()
        val savedSources = mutableMapOf<Pair<Long, String>, String>()
        val repository = mockk<LocalTrackerRepository> {
            coEvery { isLocalTrackingExcluded(any(), any()) } returns false
        }
        val history = mockk<GetHistory>()
        val chapters = mockk<GetChaptersByMangaId>()
        private val links = mockk<GetCrossSourceMangaLinks>()
        private val getManga = mockk<GetManga>()
        private val getDecisions = mockk<GetCrossSourceIdentityDecisions>()
        private val resolver = CrossSourceIdentityAuthorizationResolver(getDecisions)
        private val preferences = SourcePreferences(FakePreferenceStore()).apply {
            confirmedTrackedVersionLocalTrackingPropagationEnabled().set(propagationEnabled)
        }

        val start = StartLocalTracking(
            localTrackerRepository = repository,
            sourcePreferences = preferences,
            confirmedMangaGroupTargets = ConfirmedMangaGroupTargets(links, getManga, resolver),
            confirmedGroupLocalTrackingPropagator = ConfirmedGroupLocalTrackingPropagator(
                repository = repository,
                sourcePreferencesOverride = preferences,
                getLinksOverride = links,
                identityResolverOverride = resolver,
            ),
            getHistory = history,
            getChaptersByMangaId = chapters,
            getTracks = mockk<GetTracks>().also { coEvery { it.await(any<Long>()) } returns emptyList() },
            trackerManager = mockk<TrackerManager>().also { every { it.loggedInTrackers() } returns emptyList() },
            sourceManager = mockk<SourceManager>(relaxed = true),
            syncLocalTrackingFromExternal = mockk(relaxed = true),
            // The external-link opt-in is off; do not read whichever TrackPreferences another test registered.
            autoLinkExternalEnabled = { false },
            batchProgressReplay = { _, isCurrent -> isCurrent() },
        )

        init {
            val mangas = listOf(origin, confirmed, legacyOnly, rejected)
            val members = mangas.map { CrossSourceMangaLink(it.source, it.url, "group", it.title, 1, 1) }
            coEvery { links.awaitBySourceUrl(origin.source, origin.url) } returns members.first()
            coEvery { links.awaitByGroupId("group") } returns members
            for (manga in mangas) {
                coEvery { getManga.await(manga.url, manga.source) } returns manga
            }

            val decisions = listOf(
                decision(origin, confirmed, CrossSourceIdentityDecisionValue.USER_CONFIRMED),
                decision(confirmed, rejected, CrossSourceIdentityDecisionValue.USER_CONFIRMED),
                decision(origin, rejected, CrossSourceIdentityDecisionValue.USER_REJECTED),
            ).associateBy { it.pair }
            coEvery { getDecisions.await(any()) } answers { decisions[firstArg()] }

            coEvery { history.await(origin.id) } returns listOf(read(originChapter.id, at = DAY + 300))
            coEvery { history.await(confirmed.id) } returns listOf(
                read(earlierConfirmedChapter.id, at = DAY + 100),
                read(confirmedChapter.id, at = DAY + 500),
                read(chapterId = 999, at = DAY + 900),
            )
            coEvery { chapters.await(origin.id) } returns listOf(originChapter)
            coEvery { chapters.await(confirmed.id) } returns listOf(confirmedChapter, earlierConfirmedChapter)
            for (excluded in listOf(legacyOnly, rejected)) {
                val newer = chapter(excluded, id = 100 + excluded.id, number = 90.0)
                coEvery { chapters.await(excluded.id) } returns listOf(newer)
                coEvery { history.await(excluded.id) } returns listOf(read(newer.id, at = DAY + 2_000))
            }

            coEvery { repository.getWorkIdBySourceUrl(any(), any()) } answers {
                savedSources[firstArg<Long>() to secondArg<String>()]
            }
            coEvery { repository.upsertWork(capture(createdWork)) } returns Unit
            coEvery { repository.upsertSource(any()) } answers { saveSource(firstArg()) }
            coEvery { repository.migrateSourceRelationship(any(), null, capture(createdWork)) } answers { saveSource(firstArg()) }
        }

        fun assertConfirmedGroupSeed(work: LocalTrackedWork) {
            assertEquals(confirmed.source, work.lastChapterSource)
            assertEquals(confirmedChapter.url, work.lastChapterUrl)
            assertEquals(confirmedChapter.name, work.lastChapterLabel)
            assertEquals(confirmedChapter.chapterNumber, work.lastChapterNumber)
            assertEquals(DAY + 500L, work.lastProgressAt)
            assertEquals(DAY + 100L, work.startDate)
            assertEquals(
                mapOf((origin.source to origin.url) to work.id, (confirmed.source to confirmed.url) to work.id),
                savedSources,
            )
            coVerify(exactly = 0) {
                history.await(legacyOnly.id)
                history.await(rejected.id)
                chapters.await(legacyOnly.id)
                chapters.await(rejected.id)
            }
        }

        private fun saveSource(source: LocalTrackedWorkSource) {
            savedSources[source.source to source.url] = source.workId
        }
    }

    companion object {
        // Days before 1990 are ignored as broken
        const val DAY = 1_600_000_000_000L

        private fun manga(id: Long) = Manga.create().copy(id = id, source = id + 100, url = "/version-$id")

        private fun chapter(manga: Manga, id: Long, number: Double) = Chapter.create().copy(
            id = id,
            mangaId = manga.id,
            chapterNumber = number,
            name = "Chapter $number",
            url = "${manga.url}/chapter-$id",
            read = true,
        )

        private fun read(chapterId: Long, at: Long) = History(chapterId, chapterId, Date(at), 1L)

        private fun decision(first: Manga, second: Manga, value: CrossSourceIdentityDecisionValue) =
            CrossSourceIdentityDecisionPolicy.userDecision(
                pair = CrossSourceIdentityDecisionPolicy.canonicalPair(
                    CrossSourceRecordKey(first.source, first.url),
                    CrossSourceRecordKey(second.source, second.url),
                ),
                value = value,
                previous = null,
                timestamp = 1L,
            )
    }
}
