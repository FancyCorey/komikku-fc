package eu.kanade.domain.track.service

import android.content.Context
import androidx.work.WorkerParameters
import eu.kanade.domain.track.interactor.TrackChapter
import eu.kanade.domain.track.store.DelayedTrackingStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.model.Track

class DelayedTrackingUpdateJobTest {

    @Test
    fun `satisfied queued target is removed without starting another tracker update`() = runTest {
        val context = mockk<Context>(relaxed = true)
        val getTracks = mockk<GetTracks>()
        val trackChapter = mockk<TrackChapter>(relaxed = true)
        val delayedStore = mockk<DelayedTrackingStore>(relaxed = true)
        every { delayedStore.getItems() } returns listOf(
            DelayedTrackingStore.DelayedTrackingItem(track(lastChapterRead = 4.0), 8F),
        )
        coEvery { getTracks.getById(1L) } returns track(lastChapterRead = 9.0)

        DelayedTrackingUpdateJob(context, mockk<WorkerParameters>(relaxed = true))
            .processQueuedItems(getTracks, trackChapter, delayedStore)

        coVerify { delayedStore.removeIfAtMost(track(lastChapterRead = 9.0), 9.0) }
        coVerify(exactly = 0) { trackChapter.retry(any(), any(), any()) }
    }

    @Test
    fun `target above persisted progress remains queued and goes through existing retry owner`() = runTest {
        val context = mockk<Context>(relaxed = true)
        val getTracks = mockk<GetTracks>()
        val trackChapter = mockk<TrackChapter>(relaxed = true)
        val delayedStore = mockk<DelayedTrackingStore>(relaxed = true)
        every { delayedStore.getItems() } returns listOf(
            DelayedTrackingStore.DelayedTrackingItem(track(lastChapterRead = 4.0), 9F),
        )
        coEvery { getTracks.getById(1L) } returns track(lastChapterRead = 7.0)

        DelayedTrackingUpdateJob(context, mockk<WorkerParameters>(relaxed = true))
            .processQueuedItems(getTracks, trackChapter, delayedStore)

        coVerify {
            trackChapter.retry(
                context,
                track(lastChapterRead = 7.0),
                DelayedTrackingStore.DelayedTrackingItem(track(lastChapterRead = 4.0), 9F),
            )
        }
        coVerify(exactly = 0) { delayedStore.removeIfAtMost(any(), any()) }
    }

    @Test
    fun `a read failure keeps the queue entry for retry`() = runTest {
        val context = mockk<Context>(relaxed = true)
        val getTracks = mockk<GetTracks>()
        val trackChapter = mockk<TrackChapter>()
        val store = mockk<DelayedTrackingStore>(relaxed = true)
        every { store.getItems() } returns listOf(DelayedTrackingStore.DelayedTrackingItem(track(lastChapterRead = 4.0), 9F))
        coEvery { getTracks.getById(1L) } throws IllegalStateException("temporary database failure")

        DelayedTrackingUpdateJob(context, mockk<WorkerParameters>(relaxed = true))
            .processQueuedItems(getTracks, trackChapter, store)

        coVerify(exactly = 0) { store.remove(any()) }
        coVerify(exactly = 0) { trackChapter.retry(any(), any(), any()) }
    }

    @Test
    fun `a restored binding reusing the queued row ID is never replayed`() = runTest {
        val context = mockk<Context>(relaxed = true)
        val getTracks = mockk<GetTracks>()
        val trackChapter = mockk<TrackChapter>()
        val store = mockk<DelayedTrackingStore>(relaxed = true)
        val original = track(lastChapterRead = 7.0)
        val item = DelayedTrackingStore.DelayedTrackingItem(original, 10F)
        every { store.getItems() } returns listOf(item)
        coEvery { getTracks.getById(original.id) } returns original.copy(mangaId = 43L, remoteId = 21L)

        DelayedTrackingUpdateJob(context, mockk<WorkerParameters>(relaxed = true))
            .processQueuedItems(getTracks, trackChapter, store)

        coVerify { store.remove(item) }
        coVerify(exactly = 0) { trackChapter.retry(any(), any(), any()) }
    }

    private fun track(lastChapterRead: Double) = Track(
        id = 1L,
        mangaId = 42L,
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
