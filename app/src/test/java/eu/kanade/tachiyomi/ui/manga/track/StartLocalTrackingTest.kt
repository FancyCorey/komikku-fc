package eu.kanade.tachiyomi.ui.manga.track

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.SyncLocalTrackingFromExternal
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.anilist.Anilist
import exh.recs.matching.ConfirmedGroupJoinSynchronizer
import exh.recs.matching.ConfirmedGroupLocalTrackingPropagator
import exh.recs.matching.ConfirmedMangaGroupTargets
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

class StartLocalTrackingTest {
    private class BatchFixture(propagationEnabled: Boolean, useRealPropagation: Boolean = false) {
        val origin = Manga.create().copy(id = 1, source = 1, url = "/origin")
        val sibling = Manga.create().copy(id = 2, source = 2, url = "/sibling")
        val sourceIds = mutableMapOf<Pair<Long, String>, String>()
        val works = mutableMapOf<String, LocalTrackedWork>()
        val repository = mockk<LocalTrackerRepository> {
            coEvery { isLocalTrackingExcluded(any(), any()) } returns false
        }
        val targets = mockk<ConfirmedMangaGroupTargets>()
        val sync = mockk<SyncLocalTrackingFromExternal>(relaxed = true)
        val cached = mockk<GetTracks>()
        val manager = mockk<TrackerManager>()
        val links = mockk<GetCrossSourceMangaLinks>()
        val sharing = mockk<ConfirmedGroupJoinSynchronizer>()
        var failSibling = false
        var failRestart = false
        val memberLinks = mutableListOf(
            CrossSourceMangaLink(origin.source, origin.url, "group", "Origin", 1, 1),
            CrossSourceMangaLink(sibling.source, sibling.url, "group", "Sibling", 1, 1),
        )
        val identity = mockk<CrossSourceIdentityAuthorizationResolver> {
            coEvery { confirmedGroupMembers(any(), any(), any()) } answers { memberLinks.toList() }
            coEvery { isRejected(any(), any(), any(), any()) } returns false
        }
        val propagator = ConfirmedGroupLocalTrackingPropagator(
            repository,
            getLinksOverride = links,
            identityResolverOverride = identity,
        )

        var evaluation = false
        val enqueued = mutableListOf<Pair<Long, String>>()
        val chapters = mockk<GetChaptersByMangaId>().also { coEvery { it.await(any()) } returns emptyList() }
        val start = StartLocalTracking(
            enqueue = { id, work -> enqueued += id to work },
            localTrackerRepository = repository,
            sourcePreferences = mockk<SourcePreferences>().also {
                every { it.evaluationMode().get() } answers { evaluation }
                every { it.confirmedTrackedVersionLocalTrackingPropagationEnabled().get() } returns propagationEnabled
            },
            confirmedMangaGroupTargets = targets,
            confirmedGroupLocalTrackingPropagator = if (useRealPropagation) propagator else mockk(relaxed = true),
            getHistory = mockk<GetHistory>().also { coEvery { it.await(any()) } returns emptyList() },
            getChaptersByMangaId = chapters,
            getTracks = cached,
            trackerManager = manager,
            sourceManager = mockk<SourceManager>(relaxed = true),
            syncLocalTrackingFromExternal = sync,
            batchProgressReplay = { manga, current ->
                if (current()) {
                    sync.synchronizeFor(manga)
                    true
                } else {
                    false
                }
            },
            links = lazy { links },
            groupSync = lazy { sharing },
        )

        init {
            coEvery { sync.synchronizeForCapturedVersions(any(), any()) } coAnswers { arg<suspend () -> Boolean>(1)() }
            coEvery { cached.await(any<Long>()) } returns emptyList()
            every { manager.loggedInTrackers() } returns emptyList()
            coEvery { links.awaitBySourceUrl(origin.source, origin.url) } returns memberLinks.first()
            coEvery { links.awaitByGroupId("group") } answers { memberLinks.toList() }
            coEvery { sharing.resumeTrackedVersions(any(), any(), any(), any()) } returns
                ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
            coEvery { repository.upsertWork(any()) } answers {
                val work = firstArg<LocalTrackedWork>()
                works[work.id] = work
            }
            coEvery { targets.await(origin) } returns listOf(origin, sibling)
            coEvery { repository.getWorkIdBySourceUrl(any(), any()) } answers { sourceIds[firstArg<Long>() to secondArg<String>()] }
            coEvery { repository.getWork(any()) } answers { works[firstArg<String>()] }
            coEvery { repository.migrateSourceRelationship(any(), null, any()) } answers {
                if (failRestart) error("restart mapping failed")
                val work = thirdArg<LocalTrackedWork>()
                val source = firstArg<LocalTrackedWorkSource>()
                works[work.id] = work
                sourceIds[source.source to source.url] = work.id
            }
            coEvery { repository.upsertSource(any()) } answers {
                val source = firstArg<LocalTrackedWorkSource>()
                if (failSibling && source.source == sibling.source) error("sibling write failed")
                sourceIds[source.source to source.url] = source.workId
            }
        }

        fun excludeOrigin() {
            coEvery { repository.isLocalTrackingExcluded(origin.source, origin.url) } answers {
                (origin.source to origin.url) !in sourceIds
            }
        }

        fun addSiblingWork(source: Long, url: String, id: String, status: LocalTrackedWorkStatus): LocalTrackedWork {
            val saved = LocalTrackedWork(
                id = id,
                title = id,
                normalizedTitle = id,
                status = status,
                lastChapterSource = source,
                lastChapterNumber = source.toDouble(),
                lastChapterUrl = "$url/chapter",
                lastChapterLabel = "Chapter $source",
                lastProgressAt = source * 100,
                score = source.toDouble(),
                startDate = source * 10,
                finishDate = (source * 20).takeIf { status == LocalTrackedWorkStatus.COMPLETED },
                createdAt = source,
                updatedAt = source * 100,
            )
            works[id] = saved
            sourceIds[source to url] = id
            return saved
        }
    }

    @Test
    fun startQueuesOnlyNewMappingsAndHonorsEvaluation() = runTest {
        val f = BatchFixture(propagationEnabled = false)
        f.start.start(f.origin, LocalTrackedWorkStatus.READING)
        val workId = f.sourceIds.getValue(f.origin.source to f.origin.url)
        assertEquals(listOf(f.origin.id to workId), f.enqueued)
        f.start.start(f.origin, LocalTrackedWorkStatus.ON_HOLD)
        assertEquals(1, f.enqueued.size)

        val masked = BatchFixture(propagationEnabled = false)
        masked.evaluation = true
        masked.start.start(masked.origin, LocalTrackedWorkStatus.READING)
        assertTrue(masked.enqueued.isEmpty())
    }

    @Test
    fun `chapters read on an unknown day don't make today the start date`() = runTest {
        suspend fun startDate(read: Boolean, status: LocalTrackedWorkStatus = LocalTrackedWorkStatus.READING): Long? {
            val f = BatchFixture(propagationEnabled = false)
            if (read) {
                coEvery { f.chapters.await(f.origin.id) } returns listOf(
                    tachiyomi.domain.chapter.model.Chapter.create().copy(id = 1L, mangaId = f.origin.id, read = true, chapterNumber = 4.0),
                )
            }
            f.start.start(f.origin, status)
            return f.works.getValue(f.sourceIds.getValue(f.origin.source to f.origin.url)).startDate
        }
        assertEquals(null, startDate(read = true))
        assertTrue(checkNotNull(startDate(read = false)) > 0L)
        assertEquals(null, startDate(read = false, status = LocalTrackedWorkStatus.PLANNED))
    }

    @Test
    fun `tracking starts without a guessed date when the trackers can't be looked up`() = runTest {
        val f = BatchFixture(propagationEnabled = false)
        val track = mockk<Track> { every { trackerId } returns 1L }
        val service = mockk<Anilist> { every { id } returns 1L }
        every { f.manager.loggedInTrackers() } returns listOf(service)
        coEvery { f.cached.await(f.origin.id) } throws IllegalStateException("tracks") andThen listOf(track)
        f.start.create(f.origin, LocalTrackedWorkStatus.READING)
        val work = f.works.getValue(f.sourceIds.getValue(f.origin.source to f.origin.url))
        assertEquals(LocalTrackedWorkStatus.READING, work.status)
        assertNull(work.startDate)
    }

    @Test
    fun batchSetupNotifiesOnceForAnAttachmentMadeBySharing() = runTest {
        val f = BatchFixture(propagationEnabled = false)
        val setup = StartLocalTracking.BatchSetup()
        val preferences = SourcePreferences(exh.util.FakePreferenceStore())
        setup.newLinks.watch(f.origin, f.repository, preferences)
        f.addSiblingWork(f.origin.source, f.origin.url, "attached", LocalTrackedWorkStatus.READING)
        assertEquals(StartLocalTracking.BatchSetupResult.MEMBERSHIP_CHANGED, f.start.completeBatchSetup(f.origin, null, setup) { false })
        assertTrue(f.enqueued.isEmpty())
        repeat(2) {
            assertEquals(StartLocalTracking.BatchSetupResult.COMPLETE, f.start.completeBatchSetup(f.origin, null, setup) { true })
        }
        assertEquals(listOf(f.origin.id to "attached"), f.enqueued)
    }

    @Test
    fun startForANewGroupKeepsTheSavedWorkAndSkipsExcludedOrMovedEditions() = runTest {
        val f = BatchFixture(propagationEnabled = true)
        val existing = f.addSiblingWork(f.origin.source, f.origin.url, "original", LocalTrackedWorkStatus.COMPLETED)
        val excluded = Manga.create().copy(id = 3, source = 3, url = "/excluded")
        val moved = Manga.create().copy(id = 4, source = 4, url = "/moved")
        f.memberLinks += CrossSourceMangaLink(excluded.source, excluded.url, "group", "Excluded", 1, 1)
        coEvery { f.repository.isLocalTrackingExcluded(excluded.source, excluded.url) } returns true

        val started = f.start.startNewGroupMembers("group", listOf(f.origin, f.sibling, excluded, moved), LocalTrackedWorkStatus.ON_HOLD)

        assertEquals(setOf(tachiyomi.domain.taste.model.CrossSourceRecordKey(f.sibling.source, f.sibling.url)), started)
        assertEquals(existing, f.works.getValue("original"))
        assertEquals("original", f.sourceIds[f.origin.source to f.origin.url])
        assertEquals(LocalTrackedWorkStatus.ON_HOLD, f.works.getValue(f.sourceIds.getValue(f.sibling.source to f.sibling.url)).status)
        assertEquals(listOf(f.sibling.id to f.sourceIds.getValue(f.sibling.source to f.sibling.url)), f.enqueued)
        assertNull(f.sourceIds[excluded.source to excluded.url])
        assertNull(f.sourceIds[moved.source to moved.url])
    }

    @Test
    fun startForANewGroupCanRetryAfterAWriteFails() = runTest {
        val f = BatchFixture(propagationEnabled = false)
        f.failRestart = true
        assertTrue(f.start.startNewGroupMembers("group", listOf(f.origin), LocalTrackedWorkStatus.PLANNED).isEmpty())
        assertTrue(f.works.isEmpty())

        f.failRestart = false
        assertEquals(1, f.start.startNewGroupMembers("group", listOf(f.origin), LocalTrackedWorkStatus.PLANNED).size)
        val saved = f.works.values.single()
        assertEquals(LocalTrackedWorkStatus.PLANNED, saved.status)
        assertTrue(f.start.startNewGroupMembers("group", listOf(f.origin), LocalTrackedWorkStatus.READING).isEmpty())
        assertEquals(saved, f.works.values.single())
    }

    @Test
    fun restartPreservesBothIndependentWorksIncludingAnUnresolvedEdition() = runTest {
        val f = BatchFixture(propagationEnabled = true, useRealPropagation = true)
        f.excludeOrigin()
        val sibling = f.addSiblingWork(f.sibling.source, f.sibling.url, "sibling", LocalTrackedWorkStatus.ON_HOLD)
        val unresolved = f.addSiblingWork(3, "/unresolved", "unresolved", LocalTrackedWorkStatus.COMPLETED)
        f.memberLinks += CrossSourceMangaLink(3, "/unresolved", "group", "Unresolved", 1, 1)

        assertEquals(LocalTrackedWorkStatus.PLANNED, f.start.inferStatus(f.origin))
        coVerify(exactly = 0) { f.targets.await(any()) }
        f.start.start(f.origin, LocalTrackedWorkStatus.PLANNED)

        val originWork = f.works.getValue(f.sourceIds.getValue(f.origin.source to f.origin.url))
        assertEquals(LocalTrackedWorkStatus.PLANNED, originWork.status)
        assertNull(originWork.lastChapterNumber)
        assertEquals(sibling, f.works.getValue(f.sourceIds.getValue(f.sibling.source to f.sibling.url)))
        assertEquals(unresolved, f.works.getValue(f.sourceIds.getValue(3L to "/unresolved")))
        assertEquals(3, f.works.size)
        coVerify(exactly = 0) { f.repository.consolidateWork(any(), any()) }
        coVerify(exactly = 0) { f.repository.upsertWork(any()) }
        coVerify(exactly = 0) { f.cached.await(any<Long>()) }
        coVerify(exactly = 0) { f.sync.synchronizeFor(any()) }
        coVerify(exactly = 0) { f.sharing.onLocalTrackingStarted(any(), any()) }
    }

    @Test
    fun restartAttachesOnlyOriginToSingleConfirmedWorkWithoutChangingStatusOrProgress() = runTest {
        val f = BatchFixture(propagationEnabled = true, useRealPropagation = true)
        f.excludeOrigin()
        val sibling = f.addSiblingWork(f.sibling.source, f.sibling.url, "shared", LocalTrackedWorkStatus.COMPLETED)
        f.memberLinks += CrossSourceMangaLink(3, "/other", "group", "Other", 1, 1)
        val pending = StartLocalTracking.PendingStart(LocalTrackedWorkStatus.DROPPED)

        assertTrue(f.start.resumeStart(f.origin, pending))
        assertTrue(f.start.resumeStart(f.origin, pending))

        assertEquals(sibling.id, f.sourceIds[f.origin.source to f.origin.url])
        assertEquals(sibling, f.works.getValue(sibling.id))
        assertNull(f.sourceIds[3L to "/other"])
        coVerify(exactly = 1) { f.repository.upsertSource(match { it.source == f.origin.source }) }
        coVerify(exactly = 0) { f.repository.upsertWork(any()) }
        coVerify(exactly = 0) { f.cached.await(any<Long>()) }
        coVerify(exactly = 0) { f.sync.synchronizeFor(any()) }
    }

    @Test
    fun restartFailureCanRetryWithoutMutatingSiblingData() = runTest {
        val f = BatchFixture(propagationEnabled = true, useRealPropagation = true)
        f.excludeOrigin()
        val sibling = f.addSiblingWork(f.sibling.source, f.sibling.url, "sibling", LocalTrackedWorkStatus.ON_HOLD)
        val other = f.addSiblingWork(3, "/other", "other", LocalTrackedWorkStatus.COMPLETED)
        f.memberLinks += CrossSourceMangaLink(3, "/other", "group", "Other", 1, 1)
        val setup = StartLocalTracking.BatchSetup()
        f.failRestart = true

        assertEquals(StartLocalTracking.BatchSetupResult.NEEDS_STATUS, f.start.completeBatchSetup(f.origin, null, setup) { true })
        val failure = runCatching {
            f.start.completeBatchSetup(f.origin, LocalTrackedWorkStatus.READING, setup) { true }
        }.exceptionOrNull()
        assertEquals("restart mapping failed", failure?.message)
        assertNull(f.sourceIds[f.origin.source to f.origin.url])
        assertEquals(mapOf(sibling.id to sibling, other.id to other), f.works)
        f.failRestart = false

        assertEquals(
            StartLocalTracking.BatchSetupResult.COMPLETE,
            f.start.completeBatchSetup(f.origin, LocalTrackedWorkStatus.READING, setup) { true },
        )
        assertEquals(setup.workId, f.sourceIds[f.origin.source to f.origin.url])
        assertEquals(sibling, f.works.getValue(sibling.id))
        assertEquals(other, f.works.getValue(other.id))
        coVerify(exactly = 0) { f.cached.await(any<Long>()) }
        coVerify(exactly = 0) { f.sync.synchronizeFor(any()) }
    }

    @Test
    fun retryAttachesMissingSiblingAndPreservesSavedStatus() = runTest {
        val f = BatchFixture(propagationEnabled = true)
        val setup = StartLocalTracking.BatchSetup()
        f.failSibling = true
        val failure = runCatching {
            f.start.completeBatchSetup(f.origin, LocalTrackedWorkStatus.ON_HOLD, setup) { true }
        }.exceptionOrNull()
        assertEquals("sibling write failed", failure?.message)
        assertEquals(setup.workId, f.sourceIds[f.origin.source to f.origin.url])
        assertNull(f.sourceIds[f.sibling.source to f.sibling.url])
        coVerify(exactly = 0) { f.sync.synchronizeFor(any()) }

        f.failSibling = false
        assertEquals(
            StartLocalTracking.BatchSetupResult.COMPLETE,
            f.start.completeBatchSetup(f.origin, LocalTrackedWorkStatus.READING, setup) { true },
        )
        assertEquals(setup.workId, f.sourceIds[f.sibling.source to f.sibling.url])
        assertEquals(LocalTrackedWorkStatus.ON_HOLD, f.works.values.single().status)
        coVerify(exactly = 1) { f.repository.migrateSourceRelationship(any(), any(), any()) }
        coVerify(exactly = 0) { f.repository.upsertWork(any()) }
        coVerify(exactly = 1) { f.sync.synchronizeFor(f.origin) }
    }

    @Test
    fun standaloneRetryFinishesAfterMappingWasSavedWithoutCreatingASecondWork() = runTest {
        val f = BatchFixture(propagationEnabled = false)
        val pending = StartLocalTracking.PendingStart(LocalTrackedWorkStatus.ON_HOLD)
        coEvery { f.sync.synchronizeFor(f.origin) } throws IllegalStateException("replay")
        assertEquals("replay", runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull()?.message)
        assertTrue(f.enqueued.isEmpty())
        val savedId = f.sourceIds.getValue(f.origin.source to f.origin.url)
        coEvery { f.sync.synchronizeFor(f.origin) } returns Unit
        assertEquals(true, f.start.resumeStart(f.origin, pending))
        assertEquals(savedId, f.sourceIds.getValue(f.origin.source to f.origin.url))
        assertEquals(LocalTrackedWorkStatus.ON_HOLD, f.works.values.single().status)
        coVerify(exactly = 1) { f.repository.migrateSourceRelationship(any(), null, any()) }
        coVerify(exactly = 2) { f.sync.synchronizeFor(f.origin) }

        assertEquals(listOf(f.origin.id to savedId), f.enqueued)
        f.sourceIds[f.origin.source to f.origin.url] = "replacement"
        assertEquals(false, f.start.resumeStart(f.origin, pending))
        coVerify(exactly = 2) { f.sync.synchronizeFor(f.origin) }
    }

    @Test
    fun skippedSiblingCannotBeQueuedBySharedTrackingOrRetry() = runTest {
        val f = BatchFixture(propagationEnabled = true)
        val pending = StartLocalTracking.PendingStart(LocalTrackedWorkStatus.ON_HOLD)
        pending.newLinks.exclude(setOf(f.sibling.id))
        f.failSibling = true
        assertTrue(runCatching { f.start.resumeStart(f.origin, pending) }.isFailure)
        f.failSibling = false
        assertTrue(f.start.resumeStart(f.origin, pending))
        assertEquals(listOf(f.origin.id), f.enqueued.map { it.first })
    }

    @Test
    fun standaloneRetryAfterSiblingWriteDoesNotRewriteAnAlreadySavedSource() = runTest {
        val f = BatchFixture(propagationEnabled = true)
        val pending = StartLocalTracking.PendingStart(LocalTrackedWorkStatus.ON_HOLD)
        f.failSibling = true
        assertEquals("sibling write failed", runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull()?.message)
        val id = f.sourceIds.getValue(f.origin.source to f.origin.url)
        f.works[id] = f.works.getValue(id).copy(status = LocalTrackedWorkStatus.COMPLETED)
        f.failSibling = false
        coEvery { f.sync.synchronizeForCapturedVersions(listOf(f.origin, f.sibling), any()) } throws IllegalStateException("reached replay")
        assertEquals("reached replay", runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull()?.message)
        assertEquals(id, f.sourceIds.getValue(f.sibling.source to f.sibling.url))
        assertEquals(LocalTrackedWorkStatus.COMPLETED, f.works.getValue(id).status)
        coVerify(exactly = 1) { f.repository.migrateSourceRelationship(any(), null, any()) }
        coVerify(exactly = 0) { f.repository.upsertWork(any()) }
    }

    @Test
    fun retryOfAnAlreadyMappedSiblingPreservesAnInterveningEditToItsSharedWork() = runTest {
        val f = BatchFixture(propagationEnabled = true)
        val setup = StartLocalTracking.BatchSetup()
        assertEquals(
            StartLocalTracking.BatchSetupResult.COMPLETE,
            f.start.completeBatchSetup(f.origin, LocalTrackedWorkStatus.PLANNED, setup) { true },
        )
        val id = f.sourceIds.getValue(f.sibling.source to f.sibling.url)
        assertEquals(id, f.sourceIds.getValue(f.origin.source to f.origin.url))

        val pending = StartLocalTracking.PendingStart(LocalTrackedWorkStatus.ON_HOLD)
        f.failSibling = true
        assertEquals("sibling write failed", runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull()?.message)
        assertEquals(LocalTrackedWorkStatus.ON_HOLD, f.works.getValue(id).status)
        val edited = f.works.getValue(id).copy(status = LocalTrackedWorkStatus.COMPLETED, finishDate = 77L)
        f.works[id] = edited
        f.failSibling = false
        assertEquals(true, f.start.resumeStart(f.origin, pending))
        assertEquals(edited, f.works.getValue(id))
        coVerify(exactly = 1) { f.repository.upsertWork(any()) }
    }

    @Test
    fun retriesOnlyUnfinishedImportsThenReplaysOnceWithoutOptionalSharing() = runTest {
        val f = BatchFixture(propagationEnabled = false)
        val pending = StartLocalTracking.PendingStart(LocalTrackedWorkStatus.READING)
        val first = mockk<Track> { every { trackerId } returns 1L }
        val second = mockk<Track> { every { trackerId } returns 2L }
        val a = mockk<Anilist> { every { id } returns 1L }
        val b = mockk<Anilist> { every { id } returns 2L }
        every { f.manager.loggedInTrackers() } returns listOf(a, b)
        coEvery { f.cached.await(f.origin.id) } returns listOf(first, second)
        coEvery { f.sync.importForBatch(first, pending.newWorkId, a, any()) } returns true
        coEvery { f.sync.importForBatch(second, pending.newWorkId, b, any()) } throws IllegalStateException("import")
        assertEquals("import", runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull()?.message)
        coVerify(exactly = 0) { f.sync.synchronizeFor(any()) }

        coEvery { f.sync.importForBatch(second, pending.newWorkId, b, any()) } returns true
        val cancelled = CancellationException("replay cancelled")
        coEvery { f.sync.synchronizeFor(f.origin) } throws cancelled
        assertSame(cancelled, runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull())
        coEvery { f.sync.synchronizeFor(f.origin) } returns Unit
        assertEquals(true, f.start.resumeStart(f.origin, pending))
        coVerify(exactly = 1) { f.sync.importForBatch(first, any(), a, any()) }
        coVerify(exactly = 2) { f.sync.importForBatch(second, any(), b, any()) }
        // Once for the start date, then once for each import
        coVerify(exactly = 3) { f.cached.await(f.origin.id) }
        coVerify(exactly = 2) { f.sync.synchronizeFor(f.origin) }
        coVerify(exactly = 0) { f.links.awaitBySourceUrl(any(), any()) }
    }

    @Test
    fun incompleteFailedAndCancelledSiblingSharingResumeWithoutRepeatingReplay() = runTest {
        val f = BatchFixture(propagationEnabled = true)
        val pending = StartLocalTracking.PendingStart(LocalTrackedWorkStatus.ON_HOLD)
        val members = setOf(f.origin.source to f.origin.url, f.sibling.source to f.sibling.url)
        coEvery { f.sharing.resumeTrackedVersions("group", members, pending.sharingProgress, any()) } returns
            ConfirmedGroupJoinSynchronizer.JoinOutcome(false)
        assertEquals("Tracked versions sharing is incomplete", runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull()?.message)

        val failure = IllegalStateException("sharing")
        coEvery { f.sharing.resumeTrackedVersions("group", members, pending.sharingProgress, any()) } throws failure
        assertSame(failure, runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull())
        val cancelled = CancellationException("sharing cancelled")
        coEvery { f.sharing.resumeTrackedVersions("group", members, pending.sharingProgress, any()) } throws cancelled
        assertSame(cancelled, runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull())

        coEvery { f.sharing.resumeTrackedVersions("group", members, pending.sharingProgress, any()) } returns
            ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
        assertEquals(true, f.start.resumeStart(f.origin, pending))
        coVerify(exactly = 2) { f.cached.await(f.origin.id) }
        coVerify(exactly = 1) { f.sync.synchronizeForCapturedVersions(listOf(f.origin, f.sibling), any()) }
        coVerify(exactly = 4) { f.sharing.resumeTrackedVersions("group", members, pending.sharingProgress, any()) }
    }

    @Test
    fun missingGroupIsOptionalForOrdinaryFinishButInvalidatesAMultiVersionRetry() = runTest {
        val f = BatchFixture(propagationEnabled = true)
        coEvery { f.links.awaitBySourceUrl(f.origin.source, f.origin.url) } returns null
        f.start.finish(f.origin, listOf(f.origin, f.sibling))
        assertEquals(false, f.start.resumeStart(f.origin, StartLocalTracking.PendingStart(LocalTrackedWorkStatus.READING)))
        coVerify(exactly = 0) { f.sharing.onLocalTrackingStarted(any(), any()) }
        coVerify(exactly = 0) { f.sharing.resumeTrackedVersions(any(), any(), any(), any()) }
    }

    @Test
    fun disabledPropagationLeavesSiblingUntracked() = runTest {
        val f = BatchFixture(propagationEnabled = false)
        assertEquals(
            StartLocalTracking.BatchSetupResult.COMPLETE,
            f.start.completeBatchSetup(f.origin, LocalTrackedWorkStatus.PLANNED, StartLocalTracking.BatchSetup()) { true },
        )
        assertNull(f.sourceIds[f.sibling.source to f.sibling.url])
        coVerify(exactly = 0) { f.targets.await(any()) }
        coVerify(exactly = 0) { f.repository.upsertSource(any()) }
    }

    @Test
    fun groupChangeDuringStatusChoiceStopsBeforeLocalWrites() = runTest {
        val f = BatchFixture(propagationEnabled = true)
        val setup = StartLocalTracking.BatchSetup()
        assertEquals(
            StartLocalTracking.BatchSetupResult.NEEDS_STATUS,
            f.start.completeBatchSetup(f.origin, null, setup) { true },
        )
        assertEquals(
            StartLocalTracking.BatchSetupResult.MEMBERSHIP_CHANGED,
            f.start.completeBatchSetup(f.origin, LocalTrackedWorkStatus.READING, setup) { false },
        )
        coVerify(exactly = 0) { f.repository.migrateSourceRelationship(any(), any(), any()) }
        coVerify(exactly = 0) { f.repository.upsertSource(any()) }
    }

    @Test
    fun `starts the work then imports only eligible cached tracks before replay`() = runTest {
        val manga = Manga.create().copy(id = 42, source = 1, url = "/title")
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        coEvery { repository.getWorkIdBySourceUrl(manga.source, manga.url) } returns null
        val preferences = mockk<SourcePreferences>()
        every { preferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get() } returns false
        val history = mockk<GetHistory>()
        coEvery { history.await(manga.id) } returns emptyList()
        val chapters = mockk<GetChaptersByMangaId>()
        coEvery { chapters.await(manga.id) } returns emptyList()
        val loggedIn = mockk<Anilist>()
        every { loggedIn.id } returns 2L
        val manager = mockk<TrackerManager>()
        every { manager.loggedInTrackers() } returns listOf(loggedIn)
        val eligible = mockk<Track>()
        every { eligible.trackerId } returns 2L
        val loggedOut = mockk<Track>()
        every { loggedOut.trackerId } returns 3L
        val cached = mockk<GetTracks>()
        coEvery { cached.await(manga.id) } returns listOf(loggedOut, eligible)
        val sync = mockk<SyncLocalTrackingFromExternal>(relaxed = true)
        val start = StartLocalTracking(
            autoLinkExternalEnabled = { false },
            localTrackerRepository = repository,
            sourcePreferences = preferences,
            confirmedMangaGroupTargets = mockk(),
            confirmedGroupLocalTrackingPropagator = mockk(),
            getHistory = history,
            getChaptersByMangaId = chapters,
            getTracks = cached,
            trackerManager = manager,
            sourceManager = mockk<SourceManager>(relaxed = true),
            syncLocalTrackingFromExternal = sync,
        )

        start.start(manga, LocalTrackedWorkStatus.ON_HOLD)

        coVerifyOrder {
            repository.upsertWork(match { it.status == LocalTrackedWorkStatus.ON_HOLD })
            sync.sync(eligible, loggedIn)
            sync.synchronizeFor(manga)
        }
        coVerify(exactly = 0) { sync.sync(loggedOut, any()) }
        coVerify(exactly = 0) { loggedIn.refresh(any()) }
    }
}
