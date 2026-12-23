package eu.kanade.domain.track.interactor

import android.content.Context
import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.domain.track.store.DelayedTrackingStore
import eu.kanade.tachiyomi.data.track.BaseTracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.domain.track.model.Track

class TrackChapterTest {

    @Test
    fun `remote progress already ahead of request is persisted without redundant upload`() = runTest {
        val track = track(lastChapterRead = 4.0)
        val refreshedTrack = track.copy(lastChapterRead = 11.0)
        val tracker = mockk<BaseTracker>()
        val trackerManager = mockk<TrackerManager>()
        val getTracks = mockk<GetTracks>()
        val insertTrack = mockk<InsertTrack>()
        coEvery { insertTrack.isCurrent(any()) } returns true
        val delayedStore = mockk<DelayedTrackingStore>(relaxed = true)
        coEvery { getTracks.await(1L) } returns listOf(track)
        every { trackerManager.get(track.trackerId) } returns tracker
        every { tracker.isLoggedIn } returns true
        every { tracker.signInRevision } returns 1L
        coEvery { tracker.refresh(any()) } returns refreshedTrack.toDbTrack()
        coEvery { tracker.update(any(), true) } returns refreshedTrack.toDbTrack()
        coEvery { insertTrack.updateIfUnchanged(any(), any()) } returns true

        TrackChapter(getTracks, trackerManager, insertTrack, delayedStore).await(
            context = mockk<Context>(),
            mangaId = 1L,
            chapterNumber = 8.0,
            setupJobOnFailure = false,
        )

        coVerify(exactly = 0) { tracker.update(any(), true) }
        coVerifyOrder {
            insertTrack.updateIfUnchanged(any(), match { it.lastChapterRead == 11.0 })
            delayedStore.removeIfAtMost(track, 11.0)
        }
        coVerify(exactly = 0) { delayedStore.add(any(), any()) }
        coVerify(exactly = 0) { delayedStore.remove(any()) }
    }

    @Test
    fun `queued target already satisfied remotely is persisted and cleared without upload`() = runTest {
        val track = track(lastChapterRead = 4.0)
        val tracker = mockk<BaseTracker>()
        val trackerManager = mockk<TrackerManager>()
        val getTracks = mockk<GetTracks>()
        val insertTrack = mockk<InsertTrack>()
        coEvery { insertTrack.isCurrent(any()) } returns true
        val delayedStore = mockk<DelayedTrackingStore>(relaxed = true)
        coEvery { getTracks.await(1L) } returns listOf(track)
        every { trackerManager.get(track.trackerId) } returns tracker
        every { tracker.isLoggedIn } returns true
        every { tracker.signInRevision } returns 1L
        coEvery { tracker.refresh(any()) } returns track.copy(lastChapterRead = 9.0).toDbTrack()
        every { delayedStore.getTarget(track) } returns 8.0
        coEvery { insertTrack.updateIfUnchanged(any(), any()) } returns true

        TrackChapter(getTracks, trackerManager, insertTrack, delayedStore).await(
            context = mockk<Context>(),
            mangaId = 1L,
            chapterNumber = 6.0,
            setupJobOnFailure = false,
        )

        coVerify(exactly = 0) { tracker.update(any(), true) }
        coVerifyOrder {
            insertTrack.updateIfUnchanged(any(), match { it.lastChapterRead == 9.0 })
            delayedStore.removeIfAtMost(track, 9.0)
        }
    }

    @Test
    fun `lower reader update leaves a higher pending target for conditional cleanup`() = runTest {
        val track = track(lastChapterRead = 4.0)
        val tracker = mockk<BaseTracker>()
        val trackerManager = mockk<TrackerManager>()
        val getTracks = mockk<GetTracks>()
        val insertTrack = mockk<InsertTrack>()
        coEvery { insertTrack.isCurrent(any()) } returns true
        val delayedStore = mockk<DelayedTrackingStore>(relaxed = true)
        coEvery { getTracks.await(1L) } returns listOf(track)
        every { trackerManager.get(track.trackerId) } returns tracker
        every { tracker.isLoggedIn } returns true
        every { tracker.signInRevision } returns 1L
        coEvery { tracker.refresh(any()) } returns track.toDbTrack()
        coEvery { tracker.update(any(), true) } returns track.copy(lastChapterRead = 8.0).toDbTrack()
        coEvery { insertTrack.updateIfUnchanged(any(), any()) } returns true

        TrackChapter(getTracks, trackerManager, insertTrack, delayedStore).await(
            context = mockk<Context>(),
            mangaId = 1L,
            chapterNumber = 8.0,
            setupJobOnFailure = false,
        )

        coVerify { delayedStore.removeIfAtMost(track, 8.0) }
        coVerify(exactly = 0) { delayedStore.remove(any()) }
    }

    @Test
    fun `remote update failure retains delayed target for retry`() = runTest {
        val track = track(lastChapterRead = 4.0)
        val tracker = mockk<BaseTracker>()
        val trackerManager = mockk<TrackerManager>()
        val getTracks = mockk<GetTracks>()
        val insertTrack = mockk<InsertTrack>()
        coEvery { insertTrack.isCurrent(any()) } returns true
        val delayedStore = mockk<DelayedTrackingStore>(relaxed = true)
        coEvery { getTracks.await(1L) } returns listOf(track)
        every { trackerManager.get(track.trackerId) } returns tracker
        every { tracker.isLoggedIn } returns true
        every { tracker.signInRevision } returns 1L
        coEvery { tracker.refresh(any()) } returns track.toDbTrack()
        coEvery { tracker.update(any(), true) } throws IllegalStateException("offline")

        TrackChapter(getTracks, trackerManager, insertTrack, delayedStore).await(
            context = mockk<Context>(),
            mangaId = 1L,
            chapterNumber = 8.0,
            setupJobOnFailure = false,
        )

        coVerify { delayedStore.add(track, 8.0) }
        coVerify(exactly = 0) { insertTrack.updateIfUnchanged(any(), any()) }
        coVerify(exactly = 0) { delayedStore.remove(any()) }
    }

    @Test
    fun `local save failure keeps a target for a refresh-first retry`() = runTest {
        val track = track(lastChapterRead = 4.0)
        val tracker = mockk<BaseTracker>()
        val trackerManager = mockk<TrackerManager>()
        val getTracks = mockk<GetTracks>()
        val insertTrack = mockk<InsertTrack>()
        coEvery { insertTrack.isCurrent(any()) } returns true
        val delayedStore = mockk<DelayedTrackingStore>(relaxed = true)
        coEvery { getTracks.await(1L) } returns listOf(track)
        every { trackerManager.get(track.trackerId) } returns tracker
        every { tracker.isLoggedIn } returns true
        every { tracker.signInRevision } returns 1L
        coEvery { tracker.refresh(any()) } returns track.toDbTrack()
        coEvery { tracker.update(any(), true) } returns track.copy(lastChapterRead = 8.0).toDbTrack()
        coEvery { insertTrack.updateIfUnchanged(any(), any()) } throws IllegalStateException("local insert failed")

        TrackChapter(getTracks, trackerManager, insertTrack, delayedStore).await(
            context = mockk<Context>(),
            mangaId = 1L,
            chapterNumber = 8.0,
            setupJobOnFailure = false,
        )

        coVerify { tracker.update(match { it.last_chapter_read == 8.0 }, true) }
        coVerify { delayedStore.add(track, 8.0) }
        coVerify(exactly = 0) { delayedStore.remove(any()) }
        coVerify(exactly = 0) { delayedStore.removeIfAtMost(any(), any()) }
    }

    // KMK --> v0.8.24: reading one version updates the other versions bound to the same remote entry
    @Test
    fun `reading one version updates other versions bound to the same tracker entry`() = runTest {
        val track = track(lastChapterRead = 4.0)
        val sibling = track(lastChapterRead = 4.0).copy(id = 2L, mangaId = 2L)
        val unrelated = track(lastChapterRead = 1.0).copy(id = 3L, mangaId = 3L, remoteId = 99L)
        val tracker = mockk<BaseTracker>()
        val trackerManager = mockk<TrackerManager>()
        val getTracks = mockk<GetTracks>()
        val insertTrack = mockk<InsertTrack>()
        coEvery { insertTrack.isCurrent(any()) } returns true
        val delayedStore = mockk<DelayedTrackingStore>(relaxed = true)
        coEvery { getTracks.await(1L) } returns listOf(track)
        coEvery { getTracks.awaitByRemoteId(10L, 20L) } returns listOf(track, sibling)
        every { trackerManager.get(track.trackerId) } returns tracker
        every { tracker.isLoggedIn } returns true
        every { tracker.signInRevision } returns 1L
        coEvery { tracker.refresh(any()) } returns track.toDbTrack()
        coEvery { tracker.update(any(), true) } answers { firstArg() }
        coEvery { insertTrack.updateIfUnchanged(any(), any()) } returns true

        TrackChapter(getTracks, trackerManager, insertTrack, delayedStore).await(
            context = mockk<Context>(),
            mangaId = 1L,
            chapterNumber = 8.0,
            setupJobOnFailure = false,
        )

        coVerify { insertTrack.updateIfUnchanged(any(), match { it.id == 1L && it.lastChapterRead == 8.0 }) }
        coVerify { insertTrack.updateIfUnchanged(any(), match { it.id == 2L && it.mangaId == 2L && it.lastChapterRead == 8.0 }) }
        coVerify(exactly = 0) { insertTrack.updateIfUnchanged(any(), match { it.id == unrelated.id }) }
    }

    @Test
    fun `a failure updating linked versions never affects the main update`() = runTest {
        val track = track(lastChapterRead = 4.0)
        val tracker = mockk<BaseTracker>()
        val trackerManager = mockk<TrackerManager>()
        val getTracks = mockk<GetTracks>()
        val insertTrack = mockk<InsertTrack>()
        coEvery { insertTrack.isCurrent(any()) } returns true
        val delayedStore = mockk<DelayedTrackingStore>(relaxed = true)
        coEvery { getTracks.await(1L) } returns listOf(track)
        coEvery { getTracks.awaitByRemoteId(any(), any()) } throws IllegalStateException("db")
        every { trackerManager.get(track.trackerId) } returns tracker
        every { tracker.isLoggedIn } returns true
        every { tracker.signInRevision } returns 1L
        coEvery { tracker.refresh(any()) } returns track.toDbTrack()
        coEvery { tracker.update(any(), true) } answers { firstArg() }
        coEvery { insertTrack.updateIfUnchanged(any(), any()) } returns true

        TrackChapter(getTracks, trackerManager, insertTrack, delayedStore).await(
            context = mockk<Context>(),
            mangaId = 1L,
            chapterNumber = 8.0,
            setupJobOnFailure = false,
        )

        coVerify { insertTrack.updateIfUnchanged(any(), match { it.id == 1L && it.lastChapterRead == 8.0 }) }
        coVerify(exactly = 0) { delayedStore.add(any(), any()) }
    }
    // KMK <--

    @Test
    fun `retry only updates its saved binding and persists the adapter response`() = runTest {
        val track = track(lastChapterRead = 4.0)
        val completed = track.copy(lastChapterRead = 8.0, status = 2L, finishDate = 1234L)
        val tracker = mockk<BaseTracker>()
        val manager = mockk<TrackerManager>()
        val getTracks = mockk<GetTracks>()
        val insertTrack = mockk<InsertTrack>()
        val store = mockk<DelayedTrackingStore>(relaxed = true)
        every { tracker.isLoggedIn } returns true
        every { tracker.signInRevision } returns 1L
        every { manager.get(track.trackerId) } returns tracker
        coEvery { getTracks.awaitByRemoteId(track.trackerId, track.remoteId) } returns emptyList()
        coEvery { insertTrack.isCurrent(track) } returns true
        coEvery { insertTrack.updateIfUnchanged(track, completed) } returns true
        coEvery { tracker.refresh(any()) } returns track.toDbTrack()
        coEvery { tracker.update(any(), true) } returns completed.toDbTrack()

        TrackChapter(getTracks, manager, insertTrack, store).retry(mockk(), track, DelayedTrackingStore.DelayedTrackingItem(track, 8F))

        coVerify(exactly = 0) { getTracks.await(track.mangaId) }
        coVerify(exactly = 1) { tracker.update(any(), true) }
        coVerifyOrder {
            insertTrack.updateIfUnchanged(track, completed)
            store.removeIfAtMost(track, 8.0)
        }
    }

    @Test
    fun `a binding changed during refresh stops the reader upload`() = runTest {
        val track = track(lastChapterRead = 4.0)
        val tracker = mockk<BaseTracker>()
        val manager = mockk<TrackerManager>()
        val insertTrack = mockk<InsertTrack>()
        val store = mockk<DelayedTrackingStore>(relaxed = true)
        every { tracker.isLoggedIn } returns true
        every { tracker.signInRevision } returns 1L
        every { manager.get(track.trackerId) } returns tracker
        coEvery { insertTrack.isCurrent(track) } returnsMany listOf(true, false)
        coEvery { tracker.refresh(any()) } returns track.toDbTrack()

        TrackChapter(mockk(), manager, insertTrack, store).retry(mockk(), track, DelayedTrackingStore.DelayedTrackingItem(track, 8F))

        coVerify(exactly = 0) { tracker.update(any(), any()) }
        coVerify(exactly = 0) { insertTrack.updateIfUnchanged(any(), any()) }
        coVerify(exactly = 0) { store.removeIfAtMost(any(), any()) }
    }

    @Test
    fun `a chapter ten upload cannot overtake an in flight chapter twelve upload`() = runTest {
        val snapshot = track(lastChapterRead = 4.0)
        var saved = snapshot
        val firstUpload = CompletableDeferred<Unit>()
        val releaseUpload = CompletableDeferred<Unit>()
        val tracker = mockk<BaseTracker>()
        val manager = mockk<TrackerManager>()
        val getTracks = mockk<GetTracks>()
        val insert = mockk<InsertTrack>()
        val store = mockk<DelayedTrackingStore>(relaxed = true)
        every { tracker.isLoggedIn } returns true
        every { tracker.signInRevision } returns 1L
        every { manager.get(snapshot.trackerId) } returns tracker
        coEvery { getTracks.await(snapshot.mangaId) } returns listOf(snapshot)
        coEvery { getTracks.awaitByRemoteId(snapshot.trackerId, snapshot.remoteId) } returns emptyList()
        coEvery { insert.isCurrent(any()) } answers { firstArg<Track>() == saved }
        coEvery { insert.findSavedBinding(snapshot) } answers { saved }
        coEvery { insert.updateIfUnchanged(any(), any()) } answers {
            saved = secondArg<Track>()
            true
        }
        coEvery { tracker.refresh(any()) } answers { saved.toDbTrack() }
        coEvery { tracker.update(any(), true) } coAnswers {
            if (firstArg<eu.kanade.tachiyomi.data.database.models.Track>().last_chapter_read == 12.0) {
                firstUpload.complete(Unit)
                releaseUpload.await()
            }
            firstArg()
        }
        val interactor = TrackChapter(getTracks, manager, insert, store)

        val newer = launch { interactor.await(mockk(), snapshot.mangaId, 12.0, setupJobOnFailure = false) }
        firstUpload.await()
        val older = launch(start = CoroutineStart.UNDISPATCHED) {
            interactor.await(mockk(), snapshot.mangaId, 10.0, setupJobOnFailure = false)
        }
        releaseUpload.complete(Unit)
        newer.join()
        older.join()

        coVerify(exactly = 1) { tracker.refresh(any()) }
        coVerify(exactly = 0) { tracker.update(match { it.last_chapter_read == 10.0 }, true) }
        org.junit.jupiter.api.Assertions.assertEquals(12.0, saved.lastChapterRead)
    }

    private fun track(lastChapterRead: Double) = Track(
        id = 1L,
        mangaId = 1L,
        trackerId = 10L,
        remoteId = 20L,
        libraryId = null,
        title = "Manga",
        lastChapterRead = lastChapterRead,
        totalChapters = 0L,
        status = 1L,
        score = 0.0,
        remoteUrl = "https://tracker.example/manga",
        startDate = 0L,
        finishDate = 0L,
        private = false,
    )
}
