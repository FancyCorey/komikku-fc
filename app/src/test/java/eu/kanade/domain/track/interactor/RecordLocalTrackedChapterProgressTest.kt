package eu.kanade.domain.track.interactor

import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.source.model.SManga
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.AlternateSourceBridge
import tachiyomi.domain.taste.model.AlternateSourceBridgeKey
import tachiyomi.domain.taste.model.AlternateSourceBridgeMapping
import tachiyomi.domain.taste.model.AlternateSourceBridgeMappingKey
import tachiyomi.domain.taste.model.AlternateSourceBridgeMappingRelation
import tachiyomi.domain.taste.model.AlternateSourceBridgeMappingState
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.repository.AlternateSourceBridgeRepository
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceProgress
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

class RecordLocalTrackedChapterProgressTest {

    @Test
    fun `refresh applies a duplicate chapter boundary deterministically and respects opt out`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val savedWork = work("shared-work", "Shared").copy(
            lastChapterSource = 1L,
            lastChapterNumber = 4.1,
            lastChapterUrl = "/origin/ch-4.1",
            lastChapterLabel = "Chapter 4.1",
            lastProgressAt = 20L,
            startDate = 10L,
        )
        val sources = listOf(
            source(savedWork.id, 1L, "/origin", "Origin"),
            source(savedWork.id, 2L, "/target", "Target"),
        )
        val confirmedMembers = listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        val target = manga(2L, "/target")
        var chapters = listOf(
            chapter(2L, "/target/ch-1").copy(id = 21L, chapterNumber = 1.0),
            chapter(2L, "/target/ch-4.1-alpha").copy(id = 22L, chapterNumber = 4.1),
            chapter(2L, "/target/ch-4.1-gamma").copy(id = 23L, chapterNumber = 4.1),
            chapter(2L, "/target/ch-4.2").copy(id = 24L, chapterNumber = 4.2),
        )
        coEvery { repository.getAllWorksAsFlow() } returns flowOf(listOf(savedWork))
        coEvery { repository.getSources(savedWork.id) } returns sources
        coEvery { repository.getWorkIdBySourceUrl(2L, "/target") } returns savedWork.id
        coEvery { repository.getWork(savedWork.id) } returns savedWork
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/target", 2L) } returns target
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)
        val linkReader = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        coEvery { linkReader.awaitBySourceUrl(1L, "/origin") } returns confirmedMembers.first()
        coEvery { linkReader.awaitByGroupId("group") } returns confirmedMembers
        coEvery { identityResolver.confirmedGroupMembers(1L, "/origin", any()) } returns confirmedMembers
        coEvery { chapterRepository.getChapterByMangaId(2L) } answers { chapters }
        coEvery { chapterRepository.getChapterByUrlAndMangaId(any(), 2L) } answers {
            chapters.firstOrNull { it.url == firstArg<String>() }
        }
        coEvery { chapterRepository.updateAll(any()) } answers {
            val updates = firstArg<List<tachiyomi.domain.chapter.model.ChapterUpdate>>()
            chapters = chapters.map { chapter ->
                if (updates.any { it.id == chapter.id && it.read == true }) chapter.copy(read = true) else chapter
            }
        }
        val interactor = RecordLocalTrackedChapterProgress(
            repository,
            TrackPreferences(FakePreferenceStore()),
            getCrossSourceMangaLinks = linkReader,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = mockk(relaxed = true),
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        )

        interactor.synchronize()
        assertEquals(listOf(21L, 22L, 23L), chapters.filter { it.read }.map { it.id })
        interactor.synchronize()
        coVerify(exactly = 1) { chapterRepository.updateAll(any()) }

        chapters = chapters.map { it.copy(read = false) }
        coEvery { repository.getSources(savedWork.id) } returns sources.map {
            if (it.source == 2L) it.copy(inheritanceOptedOut = true) else it
        }
        coEvery { repository.getSourceProgressForWork(savedWork.id) } returns listOf(
            LocalTrackedWorkSourceProgress(
                workId = savedWork.id,
                source = 2L,
                url = "/target",
                chapterNumber = 3.2,
                chapterUrl = chapters[1].url,
                chapterLabel = chapters[1].name,
                progressAt = 20L,
                inheritedFromSource = 1L,
                inheritedFromUrl = "/origin",
                updatedAt = 20L,
            ),
        )
        interactor.synchronize()
        assertEquals(emptyList<Long>(), chapters.filter { it.read }.map { it.id })
    }

    @Test
    fun `status and start date updates retain the newly read chapter in stored work`() = runTest {
        for (initialStatus in listOf(LocalTrackedWorkStatus.PLANNED, LocalTrackedWorkStatus.READING)) {
            val repository = mockk<LocalTrackerRepository>(relaxed = true)
            var storedWork = work("origin-work", "Origin").copy(
                status = initialStatus,
                lastChapterNumber = 1.0,
                startDate = null,
            )
            coEvery { repository.getWorkIdBySourceUrl(1L, "/origin") } returns storedWork.id
            coEvery { repository.getWork("origin-work") } answers { storedWork }
            coEvery { repository.upsertWork(any()) } answers { storedWork = firstArg() }
            coEvery { repository.recordProgress(any(), any(), any(), any(), any(), any()) } answers {
                storedWork = storedWork.copy(
                    lastChapterSource = arg(1),
                    lastChapterNumber = arg(2),
                    lastChapterUrl = arg(3),
                    lastChapterLabel = arg(4),
                    lastProgressAt = arg(5),
                    updatedAt = arg(5),
                )
            }
            val preferences = TrackPreferences(FakePreferenceStore()).also {
                it.autoInheritLocalProgress().set(false)
            }
            val interactor = RecordLocalTrackedChapterProgress(
                repository,
                preferences,
                getCrossSourceMangaLinks = mockk(relaxed = true),
                identityAuthorizationResolver = mockk(relaxed = true),
                alternateSourceBridgeRepository = mockk(relaxed = true),
                mangaRepository = mockk(relaxed = true),
                chapterRepository = mockk(relaxed = true),
            )
            val origin = manga(1L, "/origin")
            val fractionalChapter = chapter(1L, "/origin/ch-4.1").copy(
                name = "Chapter 4.1",
                chapterNumber = 4.1,
            )

            interactor.await(origin, fractionalChapter, 20L)

            assertEquals(4.1, storedWork.lastChapterNumber)
            assertEquals(fractionalChapter.url, storedWork.lastChapterUrl)
            assertEquals(20L, storedWork.lastProgressAt)
            assertEquals(20L, storedWork.startDate)
            assertEquals(LocalTrackedWorkStatus.READING, storedWork.status)

            interactor.await(origin, fractionalChapter.copy(chapterNumber = 5.2, url = "/origin/ch-5.2"), 21L)
            assertEquals(5.2, storedWork.lastChapterNumber)
            assertEquals(20L, storedWork.startDate)
        }
    }

    @Test
    fun `synchronize replays persisted progress to confirmed versions`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(true)
        }
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)
        val originWork = work("origin-work", "Origin").copy(
            lastChapterSource = 1L,
            lastChapterNumber = 12.0,
            lastChapterUrl = "/origin/ch-12",
            lastChapterLabel = "Chapter 12",
            lastProgressAt = 20L,
        )
        val originSource = source("origin-work", 1L, "/origin", "Origin")
        val target = manga(2L, "/target")
        val targetChapter = chapter(2L, "/target/ch-13").copy(name = "Chapter 13", chapterNumber = 13.0)
        val targetWork = work("target-work", "Target").copy(status = LocalTrackedWorkStatus.PLANNED)
        val targetSource = LocalTrackedWorkSource(
            workId = "target-work",
            source = 2L,
            url = "/target",
            title = "Target",
            confidence = 100,
            confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
            createdAt = 1L,
            updatedAt = 1L,
        )
        val originProgress = LocalTrackedWorkSourceProgress(
            workId = "origin-work",
            source = 1L,
            url = "/origin",
            chapterNumber = 12.0,
            chapterUrl = "/origin/ch-12",
            chapterLabel = "Chapter 12",
            progressAt = 20L,
            updatedAt = 20L,
        )
        coEvery { repository.getAllWorksAsFlow() } returns flowOf(listOf(originWork))
        coEvery { repository.getSourceProgressForWork("origin-work") } returns listOf(originProgress)
        coEvery { repository.getSources("origin-work") } returns listOf(originSource)
        coEvery { repository.getWorkIdBySourceUrl(2L, "/target") } returns "target-work"
        coEvery { repository.getWork("target-work") } returns targetWork
        coEvery { repository.getSources("target-work") } returns listOf(targetSource)
        coEvery { linksInteractor.awaitBySourceUrl(1L, "/origin") } returns
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L)
        coEvery { linksInteractor.awaitByGroupId("group") } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { identityResolver.confirmedGroupMembers(1L, "/origin", any()) } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { bridgeRepository.getAllBridges() } returns listOf(bridge())
        coEvery { bridgeRepository.getAllMappings() } returns listOf(mapping())
        coEvery { chapterRepository.getChapterByMangaId(2L) } returns listOf(targetChapter)
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/target", 2L) } returns target
        coEvery { chapterRepository.getChapterByUrlAndMangaId("/target/ch-13", 2L) } returns targetChapter
        coEvery { chapterRepository.getChapterByMangaId(2L) } returns listOf(targetChapter)
        val numericFallbackChapter = chapter(2L, "/target/ch-12").copy(id = 12L)
        coEvery { chapterRepository.getChapterByMangaId(2L) } returns listOf(numericFallbackChapter, targetChapter)

        RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        ).synchronize()

        coVerify {
            repository.recordSourceProgress(
                match {
                    it.workId == "target-work" && it.chapterUrl == "/target/ch-13" &&
                        it.inheritedFromSource == 1L && it.inheritedFromUrl == "/origin"
                },
            )
        }
    }

    @Test
    fun `disabled preference records origin only`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val origin = manga(1L, "/origin")
        val chapter = chapter(1L, "/origin/ch-12")
        coEvery { repository.getWorkIdBySourceUrl(1L, "/origin") } returns "origin-work"
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(false)
        }
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)

        RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        ).await(origin, chapter, 20L)

        coVerify(exactly = 1) { repository.recordProgress("origin-work", 1L, 12.0, "/origin/ch-12", "Chapter 12", 20L) }
        coVerify(exactly = 1) { repository.recordSourceProgress(any()) }
        coVerify(exactly = 0) { repository.getWorkIdBySourceUrl(2L, any()) }
    }

    @Test
    fun `reading an unattached confirmed sibling records progress in its existing work`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(true)
        }
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)
        val sibling = manga(2L, "/sibling")
        val siblingChapter = chapter(2L, "/sibling/ch-12")
        val work = work("shared-work", "Shared")

        coEvery { repository.getWorkIdBySourceUrl(2L, "/sibling") } returns null
        coEvery { repository.getWorkIdBySourceUrl(1L, "/origin") } returns "shared-work"
        coEvery { repository.getWork("shared-work") } returns work
        coEvery { linksInteractor.awaitBySourceUrl(2L, "/sibling") } returns
            CrossSourceMangaLink(2L, "/sibling", "group", "Sibling", 1L, 1L)
        coEvery { linksInteractor.awaitByGroupId("group") } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/sibling", "group", "Sibling", 1L, 1L),
        )
        coEvery { identityResolver.confirmedGroupMembers(2L, "/sibling", any()) } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/sibling", "group", "Sibling", 1L, 1L),
        )
        coEvery { bridgeRepository.getAllBridges() } returns emptyList()
        coEvery { bridgeRepository.getAllMappings() } returns emptyList()
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/origin", 1L) } returns null

        RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        ).await(sibling, siblingChapter, 20L)

        coVerify {
            repository.upsertSource(
                match {
                    it.workId == "shared-work" && it.source == 2L && it.url == "/sibling" &&
                        it.confirmation == LocalTrackedWorkSourceConfirmation.USER_CONFIRMED
                },
            )
        }
        coVerify {
            repository.recordProgress(
                "shared-work",
                2L,
                12.0,
                "/sibling/ch-12",
                "Chapter 12",
                20L,
            )
        }
    }

    @Test
    fun `progress resumes active local statuses while preserving completed metadata`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val origin = manga(1L, "/origin")
        val chapter = chapter(1L, "/origin/ch-12")
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(false)
        }
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)

        coEvery { repository.getWorkIdBySourceUrl(1L, "/origin") } returns "origin-work"
        coEvery { repository.getWork("origin-work") } returnsMany listOf(
            work("origin-work", "Origin").copy(
                status = LocalTrackedWorkStatus.PLANNED,
                finishDate = 10L,
            ),
            work("origin-work", "Origin").copy(status = LocalTrackedWorkStatus.COMPLETED),
        )

        val interactor = RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        )

        interactor.await(origin, chapter, 20L)
        interactor.await(origin, chapter, 21L)

        coVerify {
            repository.upsertWork(
                match {
                    it.status == LocalTrackedWorkStatus.READING && it.startDate == 20L && it.finishDate == null
                },
            )
        }
        coVerify(exactly = 1) {
            repository.upsertWork(match { it.status == LocalTrackedWorkStatus.COMPLETED })
        }
    }

    @Test
    fun `reading the semantic final chapter of completed manga completes local tracking`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val origin = manga(1L, "/origin").copy(ogStatus = SManga.COMPLETED.toLong())
        val chapter8 = chapter(1L, "/origin/ch-8").copy(name = "Chapter 8", chapterNumber = 8.0)
        val chapter10 = chapter(1L, "/origin/ch-10").copy(name = "Chapter 10", chapterNumber = 10.0)
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(false)
        }
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)

        coEvery { repository.getWorkIdBySourceUrl(1L, "/origin") } returns "origin-work"
        coEvery { repository.getWork("origin-work") } returns work("origin-work", "Origin")
        coEvery { chapterRepository.getChapterByMangaId(1L) } returns listOf(chapter8, chapter10)

        RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        ).await(origin, chapter10, 20L)

        coVerify {
            repository.upsertWork(
                match {
                    it.status == LocalTrackedWorkStatus.COMPLETED && it.finishDate == 20L &&
                        it.startDate == 20L
                },
            )
        }
    }

    @Test
    fun `progress policy clears stale finish date when inherited work resumes`() {
        val target = work("target-work", "Target").copy(
            status = LocalTrackedWorkStatus.ON_HOLD,
            finishDate = 10L,
        )

        val updated = tachiyomi.domain.tracker.model.LocalTrackedProgressInheritancePolicy.apply(
            target = target,
            update = tachiyomi.domain.tracker.model.MappedLocalTrackedProgress(
                targetSource = 2L,
                targetUrl = "/target",
                targetChapterUrl = "/target/ch-13",
                targetLabel = "Chapter 13",
                chapterNumber = 13.0,
                progressAt = 20L,
            ),
        )

        assertEquals(LocalTrackedWorkStatus.READING, updated?.status)
        assertEquals(null, updated?.finishDate)
    }

    @Test
    fun `stale same chapter progress does not advance aggregate local state`() {
        val target = work("target-work", "Target").copy(
            status = LocalTrackedWorkStatus.ON_HOLD,
            lastChapterNumber = 12.0,
            lastProgressAt = 30L,
        )

        assertEquals(
            false,
            tachiyomi.domain.tracker.model.LocalTrackedProgressInheritancePolicy.acceptsAggregateProgress(
                target = target,
                chapterNumber = 12.0,
                progressAt = 20L,
            ),
        )
    }

    @Test
    fun `enabled confirmed mapped target receives target chapter identity and provenance`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val origin = manga(1L, "/origin")
        val target = manga(2L, "/target")
        val originChapter = chapter(1L, "/origin/ch-12")
        val priorTargetChapter = chapter(2L, "/target/ch-12").copy(id = 20L, chapterNumber = 12.0)
        val targetChapter = chapter(2L, "/target/ch-13").copy(name = "Chapter 13", chapterNumber = 13.0)
        val targetWork = work("target-work", "Target")
        val targetSource = LocalTrackedWorkSource(
            workId = "target-work",
            source = 2L,
            url = "/target",
            title = "Target",
            confidence = 100,
            confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
            createdAt = 1L,
            updatedAt = 1L,
        )
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(true)
        }
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)
        coEvery { repository.getWorkIdBySourceUrl(1L, "/origin") } returns "origin-work"
        coEvery { repository.getWorkIdBySourceUrl(2L, "/target") } returns "target-work"
        coEvery { repository.getWork("origin-work") } returns work("origin-work", "Origin")
        coEvery { repository.getWork("target-work") } returns targetWork
        coEvery { repository.getSources("target-work") } returns listOf(targetSource)
        coEvery { linksInteractor.awaitBySourceUrl(1L, "/origin") } returns
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L)
        coEvery { linksInteractor.awaitBySourceUrl(2L, "/target") } returns null
        coEvery { linksInteractor.awaitByGroupId("group") } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/target", 2L) } returns target
        coEvery { chapterRepository.getChapterByUrlAndMangaId("/target/ch-13", 2L) } returns targetChapter
        coEvery { chapterRepository.getChapterByMangaId(2L) } returns listOf(priorTargetChapter, targetChapter)
        coEvery { identityResolver.confirmedGroupMembers(1L, "/origin", any()) } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { bridgeRepository.getAllBridges() } returns listOf(bridge())
        coEvery { bridgeRepository.getAllMappings() } returns listOf(mapping())

        RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        ).await(origin, originChapter, 20L)

        coVerify {
            repository.recordSourceProgress(
                LocalTrackedWorkSourceProgress(
                    workId = "target-work",
                    source = 2L,
                    url = "/target",
                    chapterNumber = 13.0,
                    chapterUrl = "/target/ch-13",
                    chapterLabel = "Chapter 13",
                    progressAt = 20L,
                    inheritedFromSource = 1L,
                    inheritedFromUrl = "/origin",
                    updatedAt = 20L,
                ),
            )
        }
        coVerify {
            repository.upsertInheritedWork(
                match {
                    it.id == "target-work" && it.lastChapterUrl == "/target/ch-13" && it.lastChapterNumber == 13.0 &&
                        it.status == LocalTrackedWorkStatus.READING && it.startDate == 20L
                },
            )
        }
        coVerify {
            chapterRepository.updateAll(
                match { updates -> updates.size == 2 && updates.all { it.read == true } },
            )
        }
        assertEquals("target-work", targetWork.id)
    }

    @Test
    fun `copying a chapter from another version keeps a dropped or on hold status`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val origin = manga(1L, "/origin")
        val target = manga(2L, "/target")
        val originChapter = chapter(1L, "/origin/ch-12")
        val priorTargetChapter = chapter(2L, "/target/ch-12").copy(id = 20L, chapterNumber = 12.0)
        val targetChapter = chapter(2L, "/target/ch-13").copy(name = "Chapter 13", chapterNumber = 13.0)
        val targetWork = work("target-work", "Target").copy(status = LocalTrackedWorkStatus.DROPPED)
        val targetSource = LocalTrackedWorkSource(
            workId = "target-work",
            source = 2L,
            url = "/target",
            title = "Target",
            confidence = 100,
            confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
            createdAt = 1L,
            updatedAt = 1L,
        )
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(true)
        }
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)
        coEvery { repository.getWorkIdBySourceUrl(1L, "/origin") } returns "origin-work"
        coEvery { repository.getWorkIdBySourceUrl(2L, "/target") } returns "target-work"
        coEvery { repository.getWork("origin-work") } returns work("origin-work", "Origin")
        coEvery { repository.getWork("target-work") } returns targetWork
        coEvery { repository.getSources("target-work") } returns listOf(targetSource)
        coEvery { linksInteractor.awaitBySourceUrl(1L, "/origin") } returns
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L)
        coEvery { linksInteractor.awaitBySourceUrl(2L, "/target") } returns null
        coEvery { linksInteractor.awaitByGroupId("group") } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/target", 2L) } returns target
        coEvery { chapterRepository.getChapterByUrlAndMangaId("/target/ch-13", 2L) } returns targetChapter
        coEvery { chapterRepository.getChapterByMangaId(2L) } returns listOf(priorTargetChapter, targetChapter)
        coEvery { identityResolver.confirmedGroupMembers(1L, "/origin", any()) } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { bridgeRepository.getAllBridges() } returns listOf(bridge())
        coEvery { bridgeRepository.getAllMappings() } returns listOf(mapping())

        RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        ).await(origin, originChapter, 20L)

        coVerify {
            repository.recordSourceProgress(
                LocalTrackedWorkSourceProgress(
                    workId = "target-work",
                    source = 2L,
                    url = "/target",
                    chapterNumber = 13.0,
                    chapterUrl = "/target/ch-13",
                    chapterLabel = "Chapter 13",
                    progressAt = 20L,
                    inheritedFromSource = 1L,
                    inheritedFromUrl = "/origin",
                    updatedAt = 20L,
                ),
            )
        }
        coVerify {
            repository.upsertInheritedWork(
                match {
                    it.id == "target-work" && it.lastChapterUrl == "/target/ch-13" && it.lastChapterNumber == 13.0 &&
                        it.status == LocalTrackedWorkStatus.DROPPED
                },
            )
        }
        coVerify {
            chapterRepository.updateAll(
                match { updates -> updates.size == 2 && updates.all { it.read == true } },
            )
        }
        assertEquals("target-work", targetWork.id)
    }

    @Test
    fun `missing confirmed mapped target falls back to unique numeric chapter`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(true)
        }
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)
        val origin = manga(1L, "/origin")
        val target = manga(2L, "/target")
        val originChapter = chapter(1L, "/origin/ch-12")
        val numericFallbackChapter = chapter(2L, "/target/ch-12")
        val targetWork = work("target-work", "Target")
        val targetSource = source("target-work", 2L, "/target", "Target")

        coEvery { repository.getWorkIdBySourceUrl(1L, "/origin") } returns "origin-work"
        coEvery { repository.getWorkIdBySourceUrl(2L, "/target") } returns "target-work"
        coEvery { repository.getWork("origin-work") } returns work("origin-work", "Origin")
        coEvery { repository.getWork("target-work") } returns targetWork
        coEvery { repository.getSources("target-work") } returns listOf(targetSource)
        coEvery { linksInteractor.awaitBySourceUrl(1L, "/origin") } returns
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L)
        coEvery { linksInteractor.awaitByGroupId("group") } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { identityResolver.confirmedGroupMembers(1L, "/origin", any()) } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { bridgeRepository.getAllBridges() } returns listOf(bridge())
        coEvery { bridgeRepository.getAllMappings() } returns listOf(mapping())
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/target", 2L) } returns target
        coEvery { chapterRepository.getChapterByUrlAndMangaId("/target/ch-13", 2L) } returns null
        coEvery { chapterRepository.getChapterByUrlAndMangaId("/target/ch-12", 2L) } returns numericFallbackChapter
        coEvery { chapterRepository.getChapterByMangaId(2L) } returns listOf(numericFallbackChapter)

        RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        ).await(origin, originChapter, 20L)

        coVerify(exactly = 1) { repository.recordSourceProgress(match { it.source == 1L }) }
        coVerify {
            repository.recordSourceProgress(
                match { it.source == 2L && it.chapterUrl == "/target/ch-12" && it.chapterNumber == 12.0 },
            )
        }
        coVerify {
            repository.upsertInheritedWork(
                match { it.id == "target-work" && it.lastChapterNumber == 12.0 && it.lastChapterUrl == "/target/ch-12" },
            )
        }
        coVerify {
            chapterRepository.updateAll(
                match { updates -> updates.size == 1 && updates.single().id == numericFallbackChapter.id && updates.single().read == true },
            )
        }
    }

    // KMK v0.8.24: a linked version without its own record joins the origin's record instead of getting a separate one
    @Test
    fun `enabled confirmed mapped target joins the origin local work`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val origin = manga(1L, "/origin")
        val target = manga(2L, "/target")
        val originChapter = chapter(1L, "/origin/ch-12")
        val targetChapter = chapter(2L, "/target/ch-13").copy(name = "Chapter 13", chapterNumber = 13.0)
        val originWork = work("origin-work", "Origin")
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(true)
        }
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)
        coEvery { repository.getWorkIdBySourceUrl(1L, "/origin") } returns "origin-work"
        coEvery { repository.getWork("origin-work") } returns originWork
        coEvery { repository.getWorkIdBySourceUrl(2L, "/target") } returns null
        coEvery { linksInteractor.awaitBySourceUrl(1L, "/origin") } returns
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L)
        coEvery { linksInteractor.awaitByGroupId("group") } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { identityResolver.confirmedGroupMembers(1L, "/origin", any()) } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { bridgeRepository.getAllBridges() } returns listOf(bridge())
        coEvery { bridgeRepository.getAllMappings() } returns listOf(mapping())
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/target", 2L) } returns target
        coEvery { chapterRepository.getChapterByUrlAndMangaId("/target/ch-13", 2L) } returns targetChapter

        RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        ).await(origin, originChapter, 20L)

        coVerify {
            repository.upsertSource(
                match {
                    it.workId == "origin-work" && it.source == 2L && it.url == "/target" &&
                        it.confirmation == LocalTrackedWorkSourceConfirmation.USER_CONFIRMED
                },
            )
        }
        coVerify(exactly = 0) {
            repository.upsertWork(match { it.title == target.title })
        }
        coVerify {
            repository.recordSourceProgress(
                match {
                    it.workId == "origin-work" && it.source == 2L && it.url == "/target" &&
                        it.chapterNumber == 13.0 && it.inheritedFromSource == 1L
                },
            )
        }
    }

    @Test
    fun `same work-level chapter still fills missing target source progress`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(true)
        }
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)
        val origin = manga(1L, "/origin")
        val target = manga(2L, "/target")
        val originChapter = chapter(1L, "/origin/ch-12")
        val targetChapter = chapter(2L, "/target/ch-13").copy(name = "Chapter 13", chapterNumber = 13.0)
        val originWork = work("origin-work", "Origin")
        val targetWork = work("target-work", "Target").copy(
            status = LocalTrackedWorkStatus.PLANNED,
            lastChapterNumber = 13.0,
            finishDate = 10L,
        )
        val targetSource = LocalTrackedWorkSource(
            workId = "target-work",
            source = 2L,
            url = "/target",
            title = "Target",
            confidence = 100,
            confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
            createdAt = 1L,
            updatedAt = 1L,
        )
        coEvery { repository.getWorkIdBySourceUrl(1L, "/origin") } returns "origin-work"
        coEvery { repository.getWorkIdBySourceUrl(2L, "/target") } returns "target-work"
        coEvery { repository.getWork("origin-work") } returns originWork
        coEvery { repository.getWork("target-work") } returns targetWork
        coEvery { repository.getSources("target-work") } returns listOf(targetSource)
        coEvery { repository.getSourceProgress("target-work", 2L, "/target") } returns null
        coEvery { linksInteractor.awaitBySourceUrl(1L, "/origin") } returns
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L)
        coEvery { linksInteractor.awaitByGroupId("group") } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { identityResolver.confirmedGroupMembers(1L, "/origin", any()) } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/target", 2L) } returns target
        coEvery { chapterRepository.getChapterByUrlAndMangaId("/target/ch-13", 2L) } returns targetChapter
        coEvery { bridgeRepository.getAllBridges() } returns listOf(bridge())
        coEvery { bridgeRepository.getAllMappings() } returns listOf(mapping())

        RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        ).await(origin, originChapter, 20L)

        coVerify {
            repository.recordSourceProgress(
                match {
                    it.workId == "target-work" && it.source == 2L &&
                        it.url == "/target" && it.chapterUrl == "/target/ch-13" &&
                        it.inheritedFromSource == 1L
                },
            )
        }
        coVerify {
            repository.upsertInheritedWork(
                match {
                    it.id == "target-work" && it.status == LocalTrackedWorkStatus.READING &&
                        it.startDate == 20L && it.finishDate == null
                },
            )
        }
    }

    @Test
    fun `synchronize replays newer aggregate progress when source row is stale`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(true)
        }
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)
        val origin = manga(1L, "/origin")
        val target = manga(2L, "/target")
        val originWork = work("origin-work", "Origin").copy(
            lastChapterSource = 1L,
            lastChapterNumber = 37.0,
            lastChapterUrl = "/origin/ch-37",
            lastChapterLabel = "Chapter 37",
            lastProgressAt = 40L,
        )
        val targetWork = work("target-work", "Target").copy(
            lastChapterSource = 2L,
            lastChapterNumber = 37.0,
            lastChapterUrl = "/target/ch-37",
            lastChapterLabel = "Chapter 37",
            lastProgressAt = 40L,
        )
        val originSource = source("origin-work", 1L, "/origin", "Origin")
        val targetSource = source("target-work", 2L, "/target", "Target")
        val staleOriginProgress = sourceProgress("origin-work", 1L, "/origin", 36.0, "/origin/ch-36", 30L)
        val staleTargetProgress = sourceProgress("target-work", 2L, "/target", 36.0, "/target/ch-36", 30L)
        val targetChapter = chapter(2L, "/target/ch-37").copy(name = "Chapter 37", chapterNumber = 37.0)

        coEvery { repository.getAllWorksAsFlow() } returns flowOf(listOf(originWork, targetWork))
        coEvery { repository.getSourceProgressForWork("origin-work") } returns listOf(staleOriginProgress)
        coEvery { repository.getSourceProgressForWork("target-work") } returns listOf(staleTargetProgress)
        coEvery { repository.getSources("origin-work") } returns listOf(originSource)
        coEvery { repository.getSources("target-work") } returns listOf(targetSource)
        coEvery { repository.getWorkIdBySourceUrl(2L, "/target") } returns "target-work"
        coEvery { repository.getWork("target-work") } returns targetWork
        coEvery { repository.getSourceProgress("target-work", 2L, "/target") } returns staleTargetProgress
        coEvery { linksInteractor.awaitBySourceUrl(1L, "/origin") } returns
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L)
        coEvery { linksInteractor.awaitBySourceUrl(2L, "/target") } returns null
        coEvery { linksInteractor.awaitByGroupId("group") } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { identityResolver.confirmedGroupMembers(1L, "/origin", any()) } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { bridgeRepository.getAllBridges() } returns emptyList()
        coEvery { bridgeRepository.getAllMappings() } returns emptyList()
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/target", 2L) } returns target
        coEvery { chapterRepository.getChapterByMangaId(2L) } returns listOf(targetChapter)

        RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        ).synchronize()

        coVerify {
            repository.recordSourceProgress(
                match {
                    it.workId == "origin-work" && it.source == 1L && it.chapterNumber == 37.0 &&
                        it.chapterUrl == "/origin/ch-37" && it.progressAt == 40L
                },
            )
        }
        coVerify {
            repository.recordSourceProgress(
                match {
                    it.workId == "target-work" && it.source == 2L && it.chapterNumber == 37.0 &&
                        it.chapterUrl == "/target/ch-37" && it.inheritedFromSource == 1L
                },
            )
        }
    }

    @Test
    fun `confirmed version is reattached to an existing local work`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(true)
        }
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)
        val origin = manga(1L, "/origin")
        val target = manga(2L, "/target")
        val originChapter = chapter(1L, "/origin/ch-12")
        val targetChapter = chapter(2L, "/target/ch-13").copy(name = "Chapter 13", chapterNumber = 13.0)
        val originWork = work("origin-work", "Origin")
        val targetWork = work("target-work", "Target")
        coEvery { repository.getWorkIdBySourceUrl(1L, "/origin") } returns "origin-work"
        coEvery { repository.getWorkIdBySourceUrl(2L, "/target") } returns "target-work"
        coEvery { repository.getWork("origin-work") } returns originWork
        coEvery { repository.getWork("target-work") } returns targetWork
        coEvery { repository.getSources("target-work") } returns emptyList()
        coEvery { linksInteractor.awaitBySourceUrl(1L, "/origin") } returns
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L)
        coEvery { linksInteractor.awaitByGroupId("group") } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { identityResolver.confirmedGroupMembers(1L, "/origin", any()) } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { bridgeRepository.getAllBridges() } returns listOf(bridge())
        coEvery { bridgeRepository.getAllMappings() } returns listOf(mapping())
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/target", 2L) } returns target
        coEvery { chapterRepository.getChapterByUrlAndMangaId("/target/ch-13", 2L) } returns targetChapter

        RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        ).await(origin, originChapter, 20L)

        coVerify {
            repository.upsertSource(
                match {
                    it.workId == "target-work" && it.source == 2L &&
                        it.url == "/target" &&
                        it.confirmation == LocalTrackedWorkSourceConfirmation.USER_CONFIRMED
                },
            )
        }
        coVerify {
            repository.recordSourceProgress(
                match {
                    it.workId == "target-work" && it.source == 2L &&
                        it.chapterNumber == 13.0 && it.inheritedFromSource == 1L
                },
            )
        }
    }

    @Test
    fun `enabled propagation respects target opt out`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(true)
        }
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)
        val origin = manga(1L, "/origin")
        val target = manga(2L, "/target")
        val originChapter = chapter(1L, "/origin/ch-12")
        val targetChapter = chapter(2L, "/target/ch-13").copy(name = "Chapter 13", chapterNumber = 13.0)
        val targetWork = work("target-work", "Target")
        val targetSource = LocalTrackedWorkSource(
            workId = "target-work",
            source = 2L,
            url = "/target",
            title = "Target",
            confidence = 100,
            confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
            inheritanceOptedOut = true,
            createdAt = 1L,
            updatedAt = 1L,
        )
        coEvery { repository.getWorkIdBySourceUrl(1L, "/origin") } returns "origin-work"
        coEvery { repository.getWorkIdBySourceUrl(2L, "/target") } returns "target-work"
        coEvery { repository.getWork("origin-work") } returns work("origin-work", "Origin")
        coEvery { repository.getWork("target-work") } returns targetWork
        coEvery { repository.getSources("target-work") } returns listOf(targetSource)
        coEvery { linksInteractor.awaitBySourceUrl(1L, "/origin") } returns
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L)
        coEvery { linksInteractor.awaitByGroupId("group") } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { identityResolver.confirmedGroupMembers(1L, "/origin", any()) } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { bridgeRepository.getAllBridges() } returns listOf(bridge())
        coEvery { bridgeRepository.getAllMappings() } returns listOf(mapping())
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/target", 2L) } returns target
        coEvery { chapterRepository.getChapterByUrlAndMangaId("/target/ch-13", 2L) } returns targetChapter

        RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        ).await(origin, originChapter, 20L)

        coVerify(exactly = 1) { repository.recordSourceProgress(match { it.source == 1L }) }
        coVerify(exactly = 0) { repository.upsertWork(match { it.id == "target-work" }) }
        coVerify(exactly = 0) { repository.upsertSourceProgress(match { it.source == 2L }) }
        coVerify(exactly = 0) { chapterRepository.updateAll(any()) }
    }

    @Test
    fun `unconfirmed group member is excluded before target lookup`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(true)
        }
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)
        val origin = manga(1L, "/origin")
        val originChapter = chapter(1L, "/origin/ch-12")
        coEvery { repository.getWorkIdBySourceUrl(1L, "/origin") } returns "origin-work"
        coEvery { repository.getWork("origin-work") } returns work("origin-work", "Origin")
        coEvery { linksInteractor.awaitBySourceUrl(1L, "/origin") } returns
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L)
        coEvery { linksInteractor.awaitByGroupId("group") } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { identityResolver.confirmedGroupMembers(1L, "/origin", any()) } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
        )

        RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        ).await(origin, originChapter, 20L)

        coVerify(exactly = 1) { repository.recordSourceProgress(match { it.source == 1L }) }
        coVerify(exactly = 0) { repository.getWorkIdBySourceUrl(2L, any()) }
        coVerify(exactly = 0) { repository.upsertWork(match { it.id == "target-work" }) }
    }

    @Test
    fun `confirmed group exact chapter number falls back when mapping is not confirmed`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(true)
        }
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)
        val origin = manga(1L, "/origin")
        val target = manga(2L, "/target")
        val originChapter = chapter(1L, "/origin/ch-12")
        val targetChapter = chapter(2L, "/target/ch-12")

        coEvery { repository.getWorkIdBySourceUrl(1L, "/origin") } returns "origin-work"
        coEvery { repository.getWork("origin-work") } returns work("origin-work", "Origin")
        coEvery { repository.getWorkIdBySourceUrl(2L, "/target") } returns "target-work"
        coEvery { repository.getWork("target-work") } returns work("target-work", "Target")
        coEvery { linksInteractor.awaitBySourceUrl(1L, "/origin") } returns
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L)
        coEvery { linksInteractor.awaitByGroupId("group") } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { identityResolver.confirmedGroupMembers(1L, "/origin", any()) } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { bridgeRepository.getAllBridges() } returns listOf(bridge())
        coEvery { bridgeRepository.getAllMappings() } returns emptyList()
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/target", 2L) } returns target
        coEvery { chapterRepository.getChapterByMangaId(2L) } returns listOf(targetChapter)

        RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        ).await(origin, originChapter, 20L)

        coVerify {
            repository.recordSourceProgress(
                match {
                    it.workId == "target-work" && it.source == 2L &&
                        it.chapterUrl == "/target/ch-12" && it.chapterNumber == 12.0 &&
                        it.inheritedFromSource == 1L
                },
            )
        }
    }

    @Test
    fun `shorter confirmed source records chapter 110 while shared aggregate remains at 126`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(true)
        }
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)
        val origin = manga(1L, "/origin")
        val target = manga(2L, "/target")
        val originChapter = chapter(1L, "/origin/ch-126").copy(chapterNumber = 126.0, name = "Chapter 126")
        val targetChapters = listOf(
            chapter(2L, "/target/ch-109").copy(id = 109L, chapterNumber = 109.0, name = "Chapter 109"),
            chapter(2L, "/target/ch-110-a").copy(id = 110L, chapterNumber = 110.0, name = "Chapter 110", sourceOrder = 110L),
            chapter(2L, "/target/ch-110-b").copy(id = 111L, chapterNumber = 110.0, name = "Chapter 110", sourceOrder = 111L),
            chapter(2L, "/target/ch-127").copy(id = 112L, chapterNumber = 127.0, name = "Chapter 127"),
        )
        val sharedWork = work("shared-work", "Shared").copy(
            lastChapterSource = 1L,
            lastChapterNumber = 126.0,
            lastChapterUrl = "/origin/ch-126",
            lastChapterLabel = "Chapter 126",
            lastProgressAt = 20L,
            startDate = 1L,
        )
        val members = listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )

        coEvery { repository.getWorkIdBySourceUrl(1L, "/origin") } returns "shared-work"
        coEvery { repository.getWorkIdBySourceUrl(2L, "/target") } returns "shared-work"
        coEvery { repository.getWork("shared-work") } returns sharedWork
        coEvery { repository.getSources("shared-work") } returns listOf(
            source("shared-work", 1L, "/origin", "Origin"),
            source("shared-work", 2L, "/target", "Target"),
        )
        coEvery { repository.getSourceProgress("shared-work", 2L, "/target") } returns null
        coEvery { linksInteractor.awaitBySourceUrl(1L, "/origin") } returns members.first()
        coEvery { linksInteractor.awaitByGroupId("group") } returns members
        coEvery { identityResolver.confirmedGroupMembers(1L, "/origin", any()) } returns members
        coEvery { bridgeRepository.getAllBridges() } returns emptyList()
        coEvery { bridgeRepository.getAllMappings() } returns emptyList()
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/target", 2L) } returns target
        coEvery { chapterRepository.getChapterByMangaId(2L) } returns targetChapters
        coEvery { chapterRepository.getChapterByUrlAndMangaId("/target/ch-110-a", 2L) } returns targetChapters[1]
        coEvery { chapterRepository.updateAll(any()) } answers { }

        RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        ).await(origin, originChapter, 20L)

        coVerify {
            repository.recordSourceProgress(
                match {
                    it.workId == "shared-work" && it.source == 2L && it.chapterNumber == 110.0 &&
                        it.chapterUrl == "/target/ch-110-a" && it.inheritedFromSource == 1L
                },
            )
        }
        coVerify(exactly = 1) {
            chapterRepository.updateAll(
                match { updates -> updates.map { it.id }.toSet() == setOf(109L, 110L, 111L) && updates.all { it.read == true } },
            )
        }
        coVerify(exactly = 0) { repository.upsertWork(any()) }
        coVerify(exactly = 0) { repository.upsertInheritedWork(any()) }
        assertEquals(126.0, sharedWork.lastChapterNumber)
        assertEquals("/origin/ch-126", sharedWork.lastChapterUrl)
    }

    @Test
    fun `synchronize repairs target chapter read state after propagation write failure`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoInheritLocalProgress().set(true)
        }
        val linksInteractor = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        coEvery { identityResolver.isRejected(any(), any(), any(), any()) } returns false
        val bridgeRepository = mockk<AlternateSourceBridgeRepository>()
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapterRepository = mockk<ChapterRepository>(relaxed = true)
        val origin = manga(1L, "/origin")
        val target = manga(2L, "/target")
        val originWork = work("origin-work", "Origin").copy(
            lastChapterSource = 1L,
            lastChapterNumber = 12.0,
            lastChapterUrl = "/origin/ch-12",
            lastChapterLabel = "Chapter 12",
            lastProgressAt = 20L,
        )
        val targetWork = work("target-work", "Target")
        val originSource = source("origin-work", 1L, "/origin", "Origin")
        val targetSource = source("target-work", 2L, "/target", "Target")
        val targetChapter = chapter(2L, "/target/ch-12")
        var savedTargetWork = targetWork
        var savedTargetProgress: LocalTrackedWorkSourceProgress? = null
        var updateAttempts = 0
        var targetRead = false

        coEvery { repository.getAllWorksAsFlow() } returns flowOf(listOf(originWork))
        coEvery { repository.getSources("origin-work") } returns listOf(originSource)
        coEvery { repository.getSources("target-work") } returns listOf(targetSource)
        coEvery { repository.getSourceProgressForWork("origin-work") } returns emptyList()
        coEvery { repository.getWorkIdBySourceUrl(2L, "/target") } returns "target-work"
        coEvery { repository.getWork("target-work") } answers { savedTargetWork }
        coEvery { repository.upsertInheritedWork(any()) } answers { savedTargetWork = firstArg() }
        coEvery { repository.recordSourceProgress(any()) } answers {
            val progress = firstArg<LocalTrackedWorkSourceProgress>()
            if (progress.workId == "target-work") savedTargetProgress = progress
        }
        coEvery { repository.getSourceProgress("target-work", 2L, "/target") } answers { savedTargetProgress }
        coEvery { linksInteractor.awaitBySourceUrl(1L, "/origin") } returns
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L)
        coEvery { linksInteractor.awaitByGroupId("group") } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { identityResolver.confirmedGroupMembers(1L, "/origin", any()) } returns listOf(
            CrossSourceMangaLink(1L, "/origin", "group", "Origin", 1L, 1L),
            CrossSourceMangaLink(2L, "/target", "group", "Target", 1L, 1L),
        )
        coEvery { bridgeRepository.getAllBridges() } returns emptyList()
        coEvery { bridgeRepository.getAllMappings() } returns emptyList()
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/target", 2L) } returns target
        coEvery { chapterRepository.getChapterByUrlAndMangaId("/target/ch-12", 2L) } answers {
            targetChapter.copy(read = targetRead)
        }
        coEvery { chapterRepository.getChapterByMangaId(2L) } answers {
            listOf(targetChapter.copy(read = targetRead))
        }
        coEvery { chapterRepository.updateAll(any()) } answers {
            updateAttempts++
            if (updateAttempts == 1) error("chapter write failed")
            targetRead = true
        }

        val interactor = RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = linksInteractor,
            identityAuthorizationResolver = identityResolver,
            alternateSourceBridgeRepository = bridgeRepository,
            mangaRepository = mangaRepository,
            chapterRepository = chapterRepository,
        )

        var firstFailure: Throwable? = null
        try {
            interactor.synchronize()
        } catch (e: Throwable) {
            firstFailure = e
        }
        assertEquals("chapter write failed", firstFailure?.message)
        val progressAfterFailure = savedTargetProgress
        coVerify(exactly = 1) {
            repository.recordSourceProgress(match { it.source == 2L && it.chapterUrl == "/target/ch-12" })
        }

        interactor.synchronize()

        assertEquals(true, targetRead)
        assertEquals(2, updateAttempts)
        assertEquals(progressAfterFailure, savedTargetProgress)
        coVerify(exactly = 2) {
            repository.recordSourceProgress(match { it.source == 2L && it.chapterUrl == "/target/ch-12" })
        }
        coVerify(exactly = 1) { repository.upsertInheritedWork(any()) }
    }

    private fun scopedReplay(repository: LocalTrackerRepository): RecordLocalTrackedChapterProgress {
        val bridges = mockk<AlternateSourceBridgeRepository>()
        coEvery { bridges.getAllBridges() } returns emptyList()
        coEvery { bridges.getAllMappings() } returns emptyList()
        return RecordLocalTrackedChapterProgress(
            repository,
            TrackPreferences(FakePreferenceStore()),
            getCrossSourceMangaLinks = mockk(),
            identityAuthorizationResolver = mockk(),
            alternateSourceBridgeRepository = bridges,
            mangaRepository = mockk(relaxed = true),
            chapterRepository = mockk(relaxed = true),
        )
    }

    @Test
    fun `replaying for one work leaves every other tracked work alone`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        coEvery { repository.getAllWorksAsFlow() } returns flowOf(listOf(work("work-a", "A"), work("work-b", "B")))
        coEvery { repository.getSourceProgressForWork(any()) } returns emptyList()
        coEvery { repository.getSources(any()) } returns emptyList()
        val replay = scopedReplay(repository)

        replay.synchronize(setOf("work-a"))
        coVerify(exactly = 1) { repository.getSourceProgressForWork("work-a") }
        coVerify(exactly = 0) { repository.getSourceProgressForWork("work-b") }

        replay.synchronize()
        coVerify(exactly = 1) { repository.getSourceProgressForWork("work-b") }
    }

    @Test
    fun `an empty set of works replays nothing and does not even read them`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        scopedReplay(repository).synchronize(emptySet())
        coVerify(exactly = 0) { repository.getAllWorksAsFlow() }
    }

    @Test
    fun `explicit rejection excludes a still attached shared tracker source`() = runTest {
        for (replay in listOf(false, true)) verifySharedTrackerRejection(rejected = true, replay = replay)
    }

    @Test
    fun `independently shared tracking without a link group still propagates absent rejection`() = runTest {
        for (replay in listOf(false, true)) verifySharedTrackerRejection(rejected = false, replay = replay)
    }

    private suspend fun verifySharedTrackerRejection(rejected: Boolean, replay: Boolean) {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val identityRepository = exh.util.FakeTasteRepository()
        val decisions = tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions(identityRepository)
        if (rejected) {
            exh.recs.matching.CrossSourceIdentityDecisionController(
                decisions,
                tachiyomi.domain.taste.interactor.ReplaceCrossSourceIdentityDecisions(identityRepository),
            ).mutate(
                tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy.canonicalPair(
                    CrossSourceRecordKey(1L, "/origin"),
                    CrossSourceRecordKey(2L, "/target"),
                ),
                exh.recs.matching.CrossSourceIdentityMutation.REJECT,
            )
            exh.util.CrossSourceIdentityUndoJournal.clear()
        }
        val sharedWork = work("shared-work", "Shared").copy(
            lastChapterSource = 1L,
            lastChapterNumber = 12.0,
            lastChapterUrl = "/origin/ch-12",
            lastChapterLabel = "Chapter 12",
            lastProgressAt = 20L,
            startDate = 1L,
        )
        val attached = listOf(source(sharedWork.id, 1L, "/origin", "Origin"), source(sharedWork.id, 2L, "/target", "Target"))
        coEvery { repository.getAllWorksAsFlow() } returns flowOf(listOf(sharedWork))
        coEvery { repository.getWorkIdBySourceUrl(any(), any()) } returns sharedWork.id
        coEvery { repository.getWork(sharedWork.id) } returns sharedWork
        coEvery { repository.getSources(sharedWork.id) } returns attached
        coEvery { repository.getSourceProgressForWork(sharedWork.id) } returns emptyList()
        coEvery { repository.getSourceProgress(sharedWork.id, 2L, "/target") } returns null
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapters = mockk<ChapterRepository>(relaxed = true)
        val targetChapter = chapter(2L, "/target/ch-12")
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/target", 2L) } returns manga(2L, "/target")
        coEvery { chapters.getChapterByMangaId(2L) } returns listOf(targetChapter)
        coEvery { chapters.getChapterByUrlAndMangaId(targetChapter.url, 2L) } returns targetChapter
        val interactor = RecordLocalTrackedChapterProgress(
            repository,
            TrackPreferences(FakePreferenceStore()).also { it.autoInheritLocalProgress().set(true) },
            getCrossSourceMangaLinks = GetCrossSourceMangaLinks(identityRepository),
            identityAuthorizationResolver = CrossSourceIdentityAuthorizationResolver(decisions),
            alternateSourceBridgeRepository = mockk(relaxed = true),
            mangaRepository = mangaRepository,
            chapterRepository = chapters,
        )
        if (replay) {
            interactor.synchronize()
        } else {
            interactor.await(manga(1L, "/origin"), chapter(1L, "/origin/ch-12"), progressAt = 20L)
        }
        coVerify(exactly = if (rejected) 0 else 1) {
            repository.recordSourceProgress(match { it.source == 2L && it.url == "/target" && it.inheritedFromSource == 1L })
        }
        coVerify(exactly = if (rejected) 0 else 1) {
            chapters.updateAll(match { updates -> updates.any { it.id == targetChapter.id && it.read == true } })
        }
        coVerify(exactly = 0) { repository.deleteSource(any(), any(), any()) }
        coVerify(exactly = 0) { repository.deleteSourceProgress(any(), any(), any()) }
        coVerify(exactly = 0) { repository.deleteWork(any()) }
        assertEquals(attached, repository.getSources(sharedWork.id))
    }

    @Test
    fun `refresh and scoped refresh do not replay inherited progress from a now rejected origin`() = runTest {
        for (scoped in listOf(false, true)) verifyPersistedProgressRejection(inherited = true, rejected = true, scoped = scoped)
    }

    @Test
    fun `refresh and scoped refresh preserve direct source progress despite rejection of another source`() = runTest {
        for (scoped in listOf(false, true)) verifyPersistedProgressRejection(inherited = false, rejected = true, scoped = scoped)
    }

    @Test
    fun `refresh and scoped refresh still replay inherited progress without rejection`() = runTest {
        for (scoped in listOf(false, true)) verifyPersistedProgressRejection(inherited = true, rejected = false, scoped = scoped)
    }

    private suspend fun verifyPersistedProgressRejection(inherited: Boolean, rejected: Boolean, scoped: Boolean) {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val identityRepository = exh.util.FakeTasteRepository()
        val decisions = tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions(identityRepository)
        if (rejected) {
            exh.recs.matching.CrossSourceIdentityDecisionController(
                decisions,
                tachiyomi.domain.taste.interactor.ReplaceCrossSourceIdentityDecisions(identityRepository),
            ).mutate(
                tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy.canonicalPair(
                    CrossSourceRecordKey(1L, "/origin"),
                    CrossSourceRecordKey(2L, "/target"),
                ),
                exh.recs.matching.CrossSourceIdentityMutation.REJECT,
            )
            exh.util.CrossSourceIdentityUndoJournal.clear()
        }
        val saved = sourceProgress("shared", 2L, "/target", 12.0, "/target/ch-12", 20L).copy(
            inheritedFromSource = if (inherited) 1L else null,
            inheritedFromUrl = if (inherited) "/origin" else null,
        )
        // The aggregate points at the excluded row too: it must not recreate it as direct progress.
        val sharedWork = work("shared", "Shared").copy(
            lastChapterSource = 2L,
            lastChapterNumber = saved.chapterNumber,
            lastChapterUrl = saved.chapterUrl,
            lastChapterLabel = saved.chapterLabel,
            lastProgressAt = saved.progressAt,
            startDate = 1L,
        )
        val attached = listOf(source("shared", 1L, "/origin", "Origin"), source("shared", 2L, "/target", "Target"))
        coEvery { repository.getAllWorksAsFlow() } returns flowOf(listOf(sharedWork))
        coEvery { repository.getWorkIdBySourceUrl(2L, "/target") } returns "shared"
        coEvery { repository.getWork("shared") } returns sharedWork
        coEvery { repository.getSources("shared") } returns attached
        coEvery { repository.getSourceProgressForWork("shared") } returns listOf(saved)
        val mangaRepository = mockk<MangaRepository>(relaxed = true)
        val chapters = mockk<ChapterRepository>(relaxed = true)
        var targetChapters = listOf(
            chapter(2L, "/target/ch-1").copy(id = 21L, chapterNumber = 1.0, read = true),
            chapter(2L, "/target/ch-12").copy(id = 22L, read = false),
        )
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/target", 2L) } returns manga(2L, "/target")
        coEvery { mangaRepository.getMangaByUrlAndSourceId("/origin", 1L) } returns null
        coEvery { chapters.getChapterByMangaId(2L) } answers { targetChapters }
        coEvery { chapters.getChapterByUrlAndMangaId(saved.chapterUrl, 2L) } answers { targetChapters.last() }
        coEvery { chapters.updateAll(any()) } answers {
            val updates = firstArg<List<tachiyomi.domain.chapter.model.ChapterUpdate>>()
            targetChapters = targetChapters.map { chapter ->
                updates.firstOrNull { it.id == chapter.id }?.read?.let { chapter.copy(read = it) } ?: chapter
            }
        }
        val interactor = RecordLocalTrackedChapterProgress(
            repository,
            TrackPreferences(FakePreferenceStore()).also { it.autoInheritLocalProgress().set(true) },
            getCrossSourceMangaLinks = GetCrossSourceMangaLinks(identityRepository),
            identityAuthorizationResolver = CrossSourceIdentityAuthorizationResolver(decisions),
            alternateSourceBridgeRepository = mockk(relaxed = true),
            mangaRepository = mangaRepository,
            chapterRepository = chapters,
        )
        if (scoped) interactor.synchronizeFor(manga(2L, "/target")) else interactor.synchronize()
        assertEquals(true, targetChapters.first().read, "existing read history must not be cleared")
        assertEquals(!(inherited && rejected), targetChapters.last().read)
        assertEquals(listOf(saved), repository.getSourceProgressForWork("shared"))
        assertEquals(attached, repository.getSources("shared"))
        coVerify(exactly = 0) { repository.deleteSource(any(), any(), any()) }
        coVerify(exactly = 0) { repository.deleteSourceProgress(any(), any(), any()) }
        coVerify(exactly = 0) { repository.deleteWork(any()) }
        if (inherited && rejected) {
            coVerify(exactly = 0) { chapters.updateAll(any()) }
            coVerify(exactly = 0) { repository.recordSourceProgress(any()) }
            coVerify(exactly = 0) { repository.upsertSourceProgress(any()) }
        }
    }

    @Test
    fun guardedBatchReplaySkipsPeersWhenTrackingPropagationIsDisabled() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val links = mockk<GetCrossSourceMangaLinks>()
        val origin = manga(1L, "/origin")
        val saved = work("saved", "Origin").copy(
            lastChapterSource = origin.source,
            lastChapterNumber = 12.0,
            lastChapterUrl = "/origin/ch-12",
            lastChapterLabel = "Chapter 12",
            lastProgressAt = 20L,
        )
        coEvery { repository.getWorkIdBySourceUrl(origin.source, origin.url) } returns saved.id
        coEvery { repository.getAllWorksAsFlow() } returns flowOf(listOf(saved))
        coEvery { repository.getSources(saved.id) } returns listOf(source(saved.id, origin.source, origin.url, origin.title))
        coEvery { repository.getSourceProgressForWork(saved.id) } returns emptyList()

        val interactor = RecordLocalTrackedChapterProgress(
            repository,
            TrackPreferences(FakePreferenceStore()).also { it.autoInheritLocalProgress().set(true) },
            getCrossSourceMangaLinks = links,
            identityAuthorizationResolver = mockk(),
            alternateSourceBridgeRepository = mockk(relaxed = true),
            mangaRepository = mockk(relaxed = true),
            chapterRepository = mockk(relaxed = true),
        )
        assertEquals(false, interactor.synchronizeForCurrentMembership(listOf(origin), allowCrossSource = false) { false })
        coVerify(exactly = 0) { repository.getAllWorksAsFlow() }
        assertEquals(true, interactor.synchronizeForCurrentMembership(listOf(origin), allowCrossSource = false) { true })
        coVerify(exactly = 1) { repository.getAllWorksAsFlow() }
        coVerify(exactly = 0) { links.awaitBySourceUrl(any(), any()) }
        coVerify(exactly = 0) { repository.upsertSource(any()) }
    }

    @Test
    fun `read sharing marks a matched chapter without enrolling the other version`() = runTest {
        val origin = manga(1L, "/origin")
        val target = manga(2L, "/target")
        val targetChapter = chapter(target.id, "/target/12")
        val saved = work("work", "Origin").copy(
            lastChapterSource = origin.source,
            lastChapterNumber = 12.0,
            lastChapterUrl = "/origin/12",
            lastChapterLabel = "Chapter 12",
            lastProgressAt = 20L,
            startDate = 1L,
        )
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        coEvery { repository.getAllWorksAsFlow() } returns flowOf(listOf(saved))
        coEvery { repository.getWorkIdBySourceUrl(origin.source, origin.url) } returns saved.id
        coEvery { repository.getWorkIdBySourceUrl(target.source, target.url) } returns null
        coEvery { repository.getWork(saved.id) } returns saved
        coEvery { repository.getSources(saved.id) } returns listOf(source(saved.id, origin.source, origin.url, origin.title))

        val group = listOf(origin, target).map { CrossSourceMangaLink(it.source, it.url, "g", it.title, 1L, 1L) }
        val links = mockk<GetCrossSourceMangaLinks>()
        val identity = mockk<CrossSourceIdentityAuthorizationResolver>()
        for (manga in listOf(origin, target)) {
            coEvery { links.awaitBySourceUrl(manga.source, manga.url) } returns group.first { it.source == manga.source }
            coEvery { identity.confirmedGroupMembers(manga.source, manga.url, group) } returns group
        }
        coEvery { links.awaitByGroupId("g") } returns group
        coEvery { identity.isRejected(any(), any(), any(), any()) } returns false

        val mangaRepository = mockk<MangaRepository>()
        coEvery { mangaRepository.getMangaByUrlAndSourceId(origin.url, origin.source) } returns null
        coEvery { mangaRepository.getMangaByUrlAndSourceId(target.url, target.source) } returns target
        val chapters = mockk<ChapterRepository>(relaxed = true)
        coEvery { chapters.getChapterByMangaId(target.id) } returns listOf(targetChapter)
        coEvery { chapters.getChapterByUrlAndMangaId(targetChapter.url, target.id) } returns targetChapter
        val preferences = TrackPreferences(FakePreferenceStore())
        val replay = RecordLocalTrackedChapterProgress(
            repository,
            preferences,
            getCrossSourceMangaLinks = links,
            identityAuthorizationResolver = identity,
            alternateSourceBridgeRepository = mockk(relaxed = true),
            mangaRepository = mangaRepository,
            chapterRepository = chapters,
        )

        preferences.autoInheritLocalProgress().set(false)
        replay.synchronizeForCurrentMembership(listOf(origin, target), attachUntrackedVersions = false) { true }
        coVerify(exactly = 0) { chapters.updateAll(any()) }

        preferences.autoInheritLocalProgress().set(true)
        replay.synchronizeForCurrentMembership(listOf(origin, target), attachUntrackedVersions = false) { true }
        coVerify(exactly = 1) { chapters.updateAll(match { it.single().id == targetChapter.id && it.single().read == true }) }
        coVerify(exactly = 0) { repository.upsertWork(any()) }
        coVerify(exactly = 0) { repository.upsertSource(any()) }
        coVerify(exactly = 0) { repository.recordSourceProgress(match { it.source == target.source }) }
    }

    private fun manga(source: Long, url: String) = Manga.create().copy(id = source, source = source, url = url, ogTitle = url)

    private fun source(workId: String, source: Long, url: String, title: String) = LocalTrackedWorkSource(
        workId = workId,
        source = source,
        url = url,
        title = title,
        confidence = 100,
        confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
        createdAt = 1L,
        updatedAt = 1L,
    )

    private fun sourceProgress(
        workId: String,
        source: Long,
        url: String,
        chapterNumber: Double,
        chapterUrl: String,
        progressAt: Long,
    ) = LocalTrackedWorkSourceProgress(
        workId = workId,
        source = source,
        url = url,
        chapterNumber = chapterNumber,
        chapterUrl = chapterUrl,
        chapterLabel = "Chapter ${chapterNumber.toInt()}",
        progressAt = progressAt,
        updatedAt = progressAt,
    )

    private fun chapter(mangaId: Long, url: String) = Chapter.create().copy(
        id = mangaId,
        mangaId = mangaId,
        url = url,
        name = "Chapter 12",
        chapterNumber = 12.0,
    )

    private fun work(id: String, title: String) = LocalTrackedWork(
        id = id,
        title = title,
        normalizedTitle = title.lowercase(),
        status = LocalTrackedWorkStatus.READING,
        lastChapterSource = null,
        lastChapterNumber = null,
        lastChapterUrl = null,
        lastChapterLabel = null,
        lastProgressAt = null,
        createdAt = 1L,
        updatedAt = 1L,
    )

    private fun bridge() = AlternateSourceBridge(
        key = AlternateSourceBridgeKey(
            CrossSourceRecordKey(1L, "/origin"),
            CrossSourceRecordKey(2L, "/target"),
        ),
        version = 2,
        createdAt = 1L,
        updatedAt = 1L,
    )

    private fun mapping() = AlternateSourceBridgeMapping(
        key = AlternateSourceBridgeMappingKey(bridge().key, "00000000-0000-4000-8000-000000000001"),
        primaryChapterUrl = "/origin/ch-12",
        alternateChapterUrl = "/target/ch-13",
        relation = AlternateSourceBridgeMappingRelation.OFFSET,
        state = AlternateSourceBridgeMappingState.CONFIRMED,
        offsetMilli = 1L,
        version = 2,
        createdAt = 1L,
        updatedAt = 1L,
    )
}
