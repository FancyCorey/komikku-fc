package eu.kanade.domain.track.interactor

import eu.kanade.domain.chapter.interactor.SetReadStatus
import eu.kanade.domain.track.store.DelayedTrackingStore
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.Tracker
import exh.recs.TestInjektSupport
import exh.recs.matching.ConfirmedMangaGroupTargets
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.manga.interactor.GetMergedMangaById
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceProgress
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import java.io.IOException

class ReadAgainTest {
    private val sent = mutableListOf<Triple<String, Long, Double>>()
    private val works = mutableListOf<LocalTrackedWork>()
    private val tracks = mockk<GetTracks>()
    private val setRead = mockk<SetReadStatus> {
        coEvery { resetForReread(any()) } returns SetReadStatus.Result.Success
    }
    private val local = mockk<LocalTrackerRepository>(relaxUnitFun = true)
    private val delayed = mockk<DelayedTrackingStore>(relaxUnitFun = true)
    private var offline = false
    private lateinit var manga: Manga
    private lateinit var version: Manga
    private lateinit var trackers: Map<Long, Tracker>
    private lateinit var readAgain: ReadAgain

    private fun tracker(name: String, rereading: Long): Tracker = mockk<Tracker> {
        every { isLoggedIn } returns true
        every { this@mockk.name } returns name
        every { getRereadingStatus() } returns rereading
        every { getReadingStatus() } returns 1L
        coEvery { setRemoteStatus(any(), any()) } answers {
            if (offline) throw IOException()
            val track = firstArg<eu.kanade.tachiyomi.data.database.models.Track>()
            sent += Triple(name, secondArg<Long>(), track.last_chapter_read)
        }
    }

    private fun track(mangaId: Long, trackerId: Long) = Track(
        id = mangaId * 10 + trackerId, mangaId = mangaId, trackerId = trackerId, remoteId = 500, libraryId = 1,
        title = "", lastChapterRead = 120.0, totalChapters = 120, status = 2, score = 8.0, remoteUrl = "",
        startDate = 0, finishDate = 0, private = false,
    )

    @BeforeEach
    fun setUp() {
        TestInjektSupport.ensureCustomMangaInfoBound()
        manga = Manga.create().copy(id = 1, source = 1, url = "/1")
        version = Manga.create().copy(id = 2, source = 2, url = "/2")
        val server = mockk<Tracker>(moreInterfaces = arrayOf(EnhancedTracker::class)) { every { isLoggedIn } returns true }
        trackers = mapOf(1L to tracker("Knows rereading", 6L), 2L to tracker("Doesn't", -1L), 3L to server)
        coEvery { tracks.getByMangaId(1) } returns listOf(track(1, 1), track(1, 2), track(1, 3))
        // The same entry as the first manga
        coEvery { tracks.getByMangaId(2) } returns listOf(track(2, 1))
        coEvery { local.getWorkIdBySourceUrl(any(), any()) } returns "work"
        coEvery { local.getWork("work") } returns LocalTrackedWork(
            id = "work", title = "T", normalizedTitle = "t", status = LocalTrackedWorkStatus.COMPLETED,
            lastChapterSource = 1, lastChapterNumber = 120.0, lastChapterUrl = "/c", lastChapterLabel = "Ch. 120",
            lastProgressAt = 5, score = 8.0, startDate = 3, finishDate = 5, createdAt = 1, updatedAt = 5,
        )
        coEvery { local.getSourceProgressForWork("work") } returns listOf(
            LocalTrackedWorkSourceProgress("work", 2, "/2", 120.0, "/c", "Ch. 120", progressAt = 5, updatedAt = 5),
        )
        coEvery { local.upsertWork(capture(works)) } returns Unit
        readAgain = ReadAgain(
            getTracks = tracks,
            getTracker = { trackers[it] },
            setReadStatus = setRead,
            localTrackerRepository = local,
            groupTargets = mockk { coEvery { await(any()) } returns listOf(manga, version) },
            getMergedMangaById = mockk<GetMergedMangaById> { coEvery { await(any()) } returns emptyList() },
            delayedTrackingStore = delayed,
            now = { 100 },
        )
    }

    @Test
    fun `everything that would mark the chapters as read again starts over`(): Unit = runBlocking {
        readAgain.trackers(manga).map { it.name } shouldBe listOf("Knows rereading", "Doesn't")
        readAgain.await(manga) shouldBe ReadAgain.Result.Done

        sent shouldBe listOf(Triple("Knows rereading", 6L, 0.0), Triple("Doesn't", 1L, 0.0))
        verify(exactly = 2) { delayed.removeIfAtMost(any(), Double.MAX_VALUE) }
        coVerify { local.deleteSourceProgress("work", 2, "/2") }
        val work = works.single()
        work.status shouldBe LocalTrackedWorkStatus.READING
        listOf(work.lastChapterNumber, work.lastChapterUrl, work.lastProgressAt, work.finishDate) shouldBe
            listOf(null, null, null, null)
        (work.score to work.startDate) shouldBe (8.0 to 3L)
        coVerify(exactly = 1) { setRead.resetForReread(listOf(manga, version)) }
    }

    @Test
    fun `a failed tracker leaves chapters alone and a retry skips the saved reset`(): Unit = runBlocking {
        val other = trackers.getValue(2L)
        coEvery { other.setRemoteStatus(any(), any()) } throws IOException()
        readAgain.await(manga) shouldBe ReadAgain.Result.Incomplete(listOf("Knows rereading"), listOf("Doesn't"))
        coVerify(exactly = 0) { setRead.resetForReread(any()) }
        works shouldBe emptyList()

        coEvery { tracks.getByMangaId(1) } returns listOf(
            track(1, 1).copy(status = 6L, lastChapterRead = 0.0),
            track(1, 2),
        )
        coEvery { other.setRemoteStatus(any(), any()) } returns Unit
        readAgain.await(manga) shouldBe ReadAgain.Result.Done
        sent.size shouldBe 1
        coVerify(exactly = 2) { other.setRemoteStatus(any(), any()) }
    }

    @Test
    fun `the chapter reset uses one write for all editions`(): Unit = runBlocking {
        val first = Chapter.create().copy(id = 11, mangaId = manga.id, read = true)
        val second = Chapter.create().copy(id = 22, mangaId = version.id, lastPageRead = 3)
        val chapters = mockk<ChapterRepository>(relaxUnitFun = true) {
            coEvery { getChapterByMangaId(manga.id) } returns listOf(first)
            coEvery { getChapterByMangaId(version.id) } returns listOf(second)
            coEvery { getChapterById(first.id) } returns first
            coEvery { getChapterById(second.id) } returns second
        }
        val status = SetReadStatus(
            downloadPreferences = mockk(),
            deleteDownload = mockk(),
            mangaRepository = mockk(),
            chapterRepository = chapters,
            getMergedChaptersByMangaId = mockk(),
            recordLocalTrackedChapterProgress = mockk(),
        )
        status.resetForReread(listOf(manga, version, manga)) shouldBe SetReadStatus.Result.Success
        coVerify(exactly = 1) { chapters.updateAll(any()) }
        coVerify { chapters.updateAll(match { rows -> rows.map { it.id } == listOf(first.id, second.id) }) }
    }

    @Test
    fun `a chapter write error never reports success`(): Unit = runBlocking {
        coEvery { setRead.resetForReread(listOf(manga, version)) } returns SetReadStatus.Result.InternalError(IOException())
        readAgain.await(manga) shouldBe ReadAgain.Result.Incomplete(listOf("Knows rereading", "Doesn't"))
    }

    @Test
    fun `a failed local reset is retryable before any chapters change`(): Unit = runBlocking {
        coEvery { local.getWork("work") } throws IOException()
        readAgain.await(manga) shouldBe ReadAgain.Result.Incomplete(listOf("Knows rereading", "Doesn't"))
        coVerify(exactly = 0) { setRead.resetForReread(any()) }
    }

    @Test
    fun `without a connection no chapter is marked as unread`(): Unit = runBlocking {
        offline = true
        readAgain.await(manga) shouldBe ReadAgain.Result.Incomplete(emptyList(), listOf("Knows rereading", "Doesn't"))
        coVerify(exactly = 0) { setRead.resetForReread(any()) }
        works shouldBe emptyList()
    }
}
