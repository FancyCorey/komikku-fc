package exh.recs.tracking

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.track.BaseTracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import exh.util.FakePreferenceStore
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.MangaTaste
import tachiyomi.domain.taste.repository.TasteRepository
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import tachiyomi.i18n.MR

// KMK: a failed undo must keep the saved status so a later start can put it back.
class RatingDropsTrackingRestoreTest {

    private val store = FakePreferenceStore()
    private val saved = store.getStringSet("rating_dropped_previous_statuses", emptySet())

    // Counts every write of the saved statuses, including writes of an unchanged value, so a test can wait
    // until a restore or drop has actually finished instead of sleeping.
    private val writes = java.util.concurrent.atomic.AtomicInteger()
    private val countingStore = object : PreferenceStore by store {
        override fun getStringSet(key: String, defaultValue: Set<String>): Preference<Set<String>> {
            val inner = store.getStringSet(key, defaultValue)
            return object : Preference<Set<String>> by inner {
                override fun set(value: Set<String>) {
                    inner.set(value)
                    writes.incrementAndGet()
                }
            }
        }
    }
    private val tastes = MutableStateFlow<List<MangaTaste>>(emptyList())
    private var work = LocalTrackedWork(
        id = "w1",
        title = "Manga 1",
        normalizedTitle = "manga 1",
        status = LocalTrackedWorkStatus.READING,
        lastChapterSource = null,
        lastChapterNumber = null,
        lastChapterUrl = null,
        lastProgressAt = null,
        lastChapterLabel = null,
        createdAt = 0L,
        updatedAt = 0L,
    )
    private var failUpserts = false
    private var failTrackLookup = false
    private val local = mockk<LocalTrackerRepository> {
        coEvery { getWorkIdBySourceUrl(1L, "/m1") } returns "w1"
        coEvery { getWork("w1") } answers { work }
        coEvery { upsertWork(any()) } answers {
            if (failUpserts) error("offline")
            work = firstArg()
        }
    }

    // Tracker 5: status 1 = Reading, 3 = Completed, 4 = Dropped.
    private var links = emptyList<Track>()
    private var linksWhenDropping = emptyList<Track>()
    private val lookups = java.util.concurrent.atomic.AtomicInteger()
    private val tracker = mockk<BaseTracker>(relaxUnitFun = true) {
        every { isLoggedIn } returns true
        every { getStatusList() } returns listOf(1L, 3L, 4L)
        every { getCompletionStatus() } returns 3L
        every { getStatus(any()) } answers { if (firstArg<Long>() == 4L) MR.strings.dropped else null }
    }

    private fun link(remoteId: Long, status: Long, url: String = "") = Track(
        id = remoteId, mangaId = 1L, trackerId = 5L, remoteId = remoteId, libraryId = null, title = "Manga 1",
        lastChapterRead = 0.0, totalChapters = 0L, status = status, score = 0.0, remoteUrl = url,
        startDate = 0L, finishDate = 0L, private = false,
    )

    private fun tracking() = RatingDropsTracking(
        tasteRepository = mockk<TasteRepository> { every { getAllMangaTastesAsFlow() } returns tastes },
        getTracks = mockk<GetTracks> {
            coEvery { await(any<Long>()) } answers { linksWhenDropping }
            coEvery { getByMangaId(any()) } answers {
                try {
                    if (failTrackLookup) error("database busy") else links
                } finally {
                    lookups.incrementAndGet()
                }
            }
        },
        trackerManager = mockk<TrackerManager> { every { get(5L) } returns tracker },
        localTrackerRepository = local,
        sourcePreferences = SourcePreferences(FakePreferenceStore()),
        preferenceStore = countingStore,
    )

    private fun dislike() = MangaTaste(1L, 1L, "/m1", "Manga 1", MangaRating.DISLIKE.value, System.currentTimeMillis(), System.currentTimeMillis())

    private fun until(condition: () -> Boolean) = runBlocking {
        withTimeout(5_000) { while (!condition()) delay(10) }
    }

    @Test
    fun `failed undo keeps the saved status and the next start restores it`() {
        val first = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        tracking().start(first)
        until { tastes.subscriptionCount.value > 0 }
        Thread.sleep(200)

        tastes.value = listOf(dislike())
        until { work.status == LocalTrackedWorkStatus.DROPPED && saved.get().isNotEmpty() }

        failUpserts = true
        val beforeUndo = writes.get()
        tastes.value = emptyList()
        until { writes.get() > beforeUndo } // the failed undo has run and saved what is left
        work.status shouldBe LocalTrackedWorkStatus.DROPPED
        saved.get().size shouldBe 1
        first.cancel()

        failUpserts = false
        val second = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        tracking().start(second)
        until { work.status == LocalTrackedWorkStatus.READING }
        until { saved.get().isEmpty() }
        second.cancel()
    }

    @Test
    fun `a status changed by hand is not overwritten and is forgotten`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        tracking().start(scope)
        until { tastes.subscriptionCount.value > 0 }
        Thread.sleep(200)

        tastes.value = listOf(dislike())
        until { work.status == LocalTrackedWorkStatus.DROPPED && saved.get().isNotEmpty() }

        work = work.copy(status = LocalTrackedWorkStatus.ON_HOLD)
        tastes.value = emptyList()
        until { saved.get().isEmpty() }
        work.status shouldBe LocalTrackedWorkStatus.ON_HOLD
        coVerify(exactly = 1) { local.upsertWork(any()) }
        scope.cancel()
    }

    @Test
    fun `a failed tracker lookup keeps tracker entries and still restores the local work`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        tracking().start(scope)
        until { tastes.subscriptionCount.value > 0 }
        Thread.sleep(200)

        tastes.value = listOf(dislike())
        until { work.status == LocalTrackedWorkStatus.DROPPED && saved.get().isNotEmpty() }
        val pending = RememberedStatus(1L, RememberedStatus.Kind.TRACKER, "5/77", "1").encode()
        saved.set(saved.get() + pending)

        failTrackLookup = true
        tastes.value = emptyList()
        until { work.status == LocalTrackedWorkStatus.READING }
        until { saved.get() == setOf(pending) }
        scope.cancel()
    }

    @Test
    fun `disliking again keeps an unresolved entry for another tracker`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        tracking().start(scope)
        until { tastes.subscriptionCount.value > 0 }
        Thread.sleep(200)

        val pending = RememberedStatus(1L, RememberedStatus.Kind.TRACKER, "5/77", "1").encode()
        saved.set(setOf(pending))
        tastes.value = listOf(dislike())
        until { work.status == LocalTrackedWorkStatus.DROPPED && saved.get().size == 2 }
        (pending in saved.get()) shouldBe true
        scope.cancel()
    }

    @Test
    fun `entries from 0_9_5 and new entries share a slot per tracker`() {
        RememberedStatus(1L, RememberedStatus.Kind.TRACKER, "5", "1").slot shouldBe "TRACKER:5"
        RememberedStatus(1L, RememberedStatus.Kind.TRACKER, "5/77", "1").slot shouldBe "TRACKER:5"
        RememberedStatus(1L, RememberedStatus.Kind.LOCAL, "w1", "READING").slot shouldBe "LOCAL:w1"
    }

    private fun undoOnStart(entry: RememberedStatus) {
        saved.set(setOf(entry.encode()))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val before = writes.get()
        tracking().start(scope)
        until { writes.get() > before } // the start-up restore has finished and saved what is left
        scope.cancel()
    }

    @Test
    fun `a 0_9_5 entry without a remote ID never writes to a relinked entry and is kept`() {
        links = listOf(link(remoteId = 99L, status = 4L))
        val legacy = RememberedStatus(1L, RememberedStatus.Kind.TRACKER, "5", "1")
        undoOnStart(legacy)
        coVerify(exactly = 0) { tracker.setRemoteStatus(any(), any()) }
        saved.get() shouldBe setOf(legacy.encode())
    }

    @Test
    fun `a 0_9_5 entry is forgotten once its link is no longer Dropped`() {
        links = listOf(link(remoteId = 99L, status = 1L))
        undoOnStart(RememberedStatus(1L, RememberedStatus.Kind.TRACKER, "5", "1"))
        coVerify(exactly = 0) { tracker.setRemoteStatus(any(), any()) }
        until { saved.get().isEmpty() }
    }

    @Test
    fun `an entry with a remote ID restores only that entry`() {
        links = listOf(link(remoteId = 99L, status = 4L))
        undoOnStart(RememberedStatus(1L, RememberedStatus.Kind.TRACKER, "5/77", "1"))
        coVerify(exactly = 0) { tracker.setRemoteStatus(any(), any()) }
        until { saved.get().isEmpty() } // entry 77 is gone, so nothing is left to restore

        links = listOf(link(remoteId = 77L, status = 4L))
        undoOnStart(RememberedStatus(1L, RememberedStatus.Kind.TRACKER, "5/77", "1"))
        coVerify(exactly = 1) { tracker.setRemoteStatus(match { it.remote_id == 77L }, 1L) }
        until { saved.get().isEmpty() }
    }

    @Test
    fun `an entry from a URL-only tracker restores only the entry with that URL`() {
        // Relinked to an entry with a numeric ID that kept the same URL: not the saved entry.
        links = listOf(link(remoteId = 99L, status = 4L, url = "https://example.test/a"))
        undoOnStart(RememberedStatus(1L, RememberedStatus.Kind.TRACKER, "5/url:https://example.test/a", "1"))
        coVerify(exactly = 0) { tracker.setRemoteStatus(any(), any()) }
        saved.get() shouldBe emptySet() // the saved entry is gone, so nothing is left to restore

        links = listOf(link(remoteId = 0L, status = 4L, url = "https://example.test/b"))
        undoOnStart(RememberedStatus(1L, RememberedStatus.Kind.TRACKER, "5/url:https://example.test/a", "1"))
        coVerify(exactly = 0) { tracker.setRemoteStatus(any(), any()) }
        saved.get() shouldBe emptySet() // the saved entry is gone, so nothing is left to restore

        links = listOf(link(remoteId = 0L, status = 4L, url = "https://example.test/a"))
        undoOnStart(RememberedStatus(1L, RememberedStatus.Kind.TRACKER, "5/url:https://example.test/a", "1"))
        coVerify(exactly = 1) { tracker.setRemoteStatus(match { it.tracking_url == "https://example.test/a" }, 1L) }
        until { saved.get().isEmpty() }
    }

    @Test
    fun `disliking saves the linked entry by remote ID and replaces a 0_9_5 entry for that tracker`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val legacy = RememberedStatus(1L, RememberedStatus.Kind.TRACKER, "5", "3").encode()
        saved.set(setOf(legacy))
        // At start the 0.9.5 entry cannot be matched safely, so it is kept.
        links = listOf(link(remoteId = 99L, status = 4L))
        linksWhenDropping = listOf(link(remoteId = 77L, status = 1L))
        val before = writes.get()
        tracking().start(scope)
        until { writes.get() > before }
        saved.get() shouldBe setOf(legacy)

        tastes.value = listOf(dislike())
        val keyed = RememberedStatus(1L, RememberedStatus.Kind.TRACKER, "5/77", "1").encode()
        until { keyed in saved.get() }
        (legacy in saved.get()) shouldBe false
        coVerify(exactly = 1) { tracker.setRemoteStatus(match { it.remote_id == 77L }, 4L) }
        scope.cancel()
    }

    @Test
    fun `a link with neither a remote ID nor a URL is saved by tracker only and never written back`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        linksWhenDropping = listOf(link(remoteId = 0L, status = 1L, url = ""))
        tracking().start(scope)
        until { tastes.subscriptionCount.value > 0 }
        Thread.sleep(200)
        tastes.value = listOf(dislike())
        val bare = RememberedStatus(1L, RememberedStatus.Kind.TRACKER, "5", "1").encode()
        until { bare in saved.get() }
        scope.cancel()

        links = listOf(link(remoteId = 0L, status = 4L, url = ""))
        tastes.value = emptyList()
        undoOnStart(RememberedStatus(1L, RememberedStatus.Kind.TRACKER, "5", "1"))
        coVerify(exactly = 0) { tracker.setRemoteStatus(any(), 1L) }
        saved.get() shouldBe setOf(bare)
    }

    @Test
    fun `a saved entry whose suffix names no valid entry is forgotten without a write`() {
        links = listOf(link(remoteId = 0L, status = 4L, url = ""))
        undoOnStart(RememberedStatus(1L, RememberedStatus.Kind.TRACKER, "5/url:", "1"))
        coVerify(exactly = 0) { tracker.setRemoteStatus(any(), any()) }
        saved.get() shouldBe emptySet()
    }
}
