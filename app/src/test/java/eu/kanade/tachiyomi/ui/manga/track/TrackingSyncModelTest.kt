package eu.kanade.tachiyomi.ui.manga.track

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.RefreshTracks
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.data.track.BaseTracker
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.test.DummyTracker
import exh.util.FakePreferenceStore
import exh.util.NonUndoableEventJournal
import exh.util.TrackWriteField
import exh.util.TrackWriteReceiptJournal
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.EarlierTrackingValue
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.EarlierTrackingValueRepository
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import eu.kanade.tachiyomi.data.database.models.Track as DbTrack

/** Runs the sheet's own model against simulated services. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30])
class TrackingSyncModelTest {
    private val day = 86_400_000L
    private val works = MutableStateFlow(
        LocalTrackedWork(
            id = "work", title = "Work", normalizedTitle = "work", status = LocalTrackedWorkStatus.READING, lastChapterSource = null,
            lastChapterNumber = 42.0, lastChapterUrl = null, lastChapterLabel = null, lastProgressAt = null, createdAt = 1L, updatedAt = 1L,
        ),
    )
    private val saved = MutableStateFlow<List<Track>>(emptyList())
    private val earlier = mutableListOf<EarlierTrackingValue>()

    private inner class Service(id: Long, private val dummy: DummyTracker = DummyTracker(id, "Service $id", supportsReadingDates = true)) :
        Tracker by dummy {
        override val isLoggedIn = true
        override var signInRevision = 1L
        var offline = false
        val writes = mutableListOf<Pair<TrackWriteField, Any>>()
        var remote = Track(
            id = id, mangaId = 1L, trackerId = id, remoteId = id, libraryId = null, title = "T", lastChapterRead = 42.0,
            totalChapters = 0, status = 1L, score = 0.0, remoteUrl = "", startDate = 0L, finishDate = 0L, private = false,
        )

        override fun get10PointScore(track: Track) = track.score

        var partialStart = false

        override suspend fun refreshExisting(track: DbTrack): DbTrack {
            check(!offline)
            return DbTrack.create(id).also {
                it.id = track.id
                it.manga_id = 1L
                it.remote_id = remote.remoteId
                it.title = remote.title
                it.last_chapter_read = remote.lastChapterRead
                it.status = remote.status
                it.score = remote.score
                it.started_reading_date = remote.startDate
                it.start_date_partial = partialStart
                it.finished_reading_date = remote.finishDate
            }
        }

        private fun write(field: TrackWriteField, value: Any, change: Track.() -> Track) {
            writes += field to value
            remote = remote.change()
            saved.value = saved.value.map { if (it.trackerId == id) remote else it }
        }

        override suspend fun setRemoteStatusOnly(track: DbTrack, status: Long) = setRemoteStatus(track, status)
        override suspend fun setRemoteStatus(track: DbTrack, status: Long) = write(TrackWriteField.STATUS, status) { copy(status = status) }
        override suspend fun setRemoteStartDate(track: DbTrack, epochMillis: Long) =
            write(TrackWriteField.START_DATE, epochMillis) { copy(startDate = epochMillis) }
        override suspend fun setRemoteScore(track: DbTrack, scoreString: String) =
            write(TrackWriteField.SCORE, scoreString) { copy(score = scoreString.toDouble()) }
        override suspend fun setRemoteLastChapterRead(track: DbTrack, chapterNumber: Int): DbTrack {
            write(TrackWriteField.CHAPTER_PROGRESS, chapterNumber) { copy(lastChapterRead = chapterNumber.toDouble()) }
            return track
        }
    }

    private val first = Service(2L)
    private val second = Service(3L)

    // The model only uses them as Tracker
    @Suppress("UNCHECKED_CAST")
    private val services = listOf(first, second) as List<BaseTracker>

    private fun model(): TrackInfoDialogHomeScreen.Model {
        saved.value = listOf(first.remote, second.remote)
        val manga = Manga.create().copy(id = 1L, source = 9L, url = "/x")
        val repository = mockk<LocalTrackerRepository>(relaxed = true) {
            every { observeWorkIdBySourceUrl(9L, "/x") } returns flowOf("work")
            every { getAllWorksAsFlow() } returns works.map { listOf(it) }
            coEvery { getWorkIdBySourceUrl(9L, "/x") } returns "work"
            coEvery { getWork("work") } answers { works.value }
            coEvery { upsertWork(any()) } answers { works.value = firstArg() }
        }
        return TrackInfoDialogHomeScreen.Model(
            mangaId = 1L,
            sourceId = 9L,
            getTracks = mockk<GetTracks> {
                every { subscribe(1L) } returns saved
                coEvery { await(1L) } answers { saved.value }
            },
            trackerManager = mockk { every { loggedInTrackers() } returns services },
            trackPreferences = TrackPreferences(FakePreferenceStore()).also { it.sendLocalEditsToTrackers().set(false) },
            sourceManager = mockk(relaxed = true),
            localTrackerRepository = repository,
            getHistory = mockk(),
            getChapter = mockk(),
            getChaptersByMangaId = mockk(),
            sourcePreferences = SourcePreferences(FakePreferenceStore()),
            confirmedMangaGroupTargets = mockk(),
            recordLocalTrackedChapterProgress = mockk(relaxUnitFun = true),
            startLocalTracking = mockk(),
            application = ApplicationProvider.getApplicationContext(),
            getMangaById = mockk<GetManga> { coEvery { await(1L) } returns manga },
            refreshTracks = lazy {
                mockk<RefreshTracks> {
                    coEvery { await(1L) } answers {
                        saved.value = listOf(first, second).map { service ->
                            if (service.offline) saved.value.first { it.trackerId == service.id } else service.remote
                        }
                        emptyList()
                    }
                }
            },
            refreshOnOpen = false,
            earlierTrackingValues = lazy {
                mockk<EarlierTrackingValueRepository> { coEvery { getForManga(1L, "work") } answers { earlier.toList() } }
            },
        )
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() {
        Dispatchers.resetMain()
        NonUndoableEventJournal.clear()
        TrackWriteReceiptJournal.clear()
    }

    @Test
    fun oneFailedServiceIsTheOnlyOneTriedAgain() {
        works.value = works.value.copy(startDate = 19_000 * day)
        second.offline = true
        val model = model()
        model.openLocalReconciliationDialog()
        model.syncWithTrackers()

        assertEquals(1, first.writes.size)
        assertEquals(setOf(3L), model.state.value.syncFailed)
        assertTrue(model.state.value.showLocalReconciliationDialog)
        assertFalse(model.state.value.isLocalTrackingActionInProgress)

        second.offline = false
        model.syncWithTrackers()
        assertEquals("already updated, so not sent again", 1, first.writes.size)
        assertEquals(listOf(TrackWriteField.START_DATE), second.writes.map { it.first })
        assertFalse(model.state.value.showLocalReconciliationDialog)
    }

    @Test
    fun differentDatesAreWrittenOnlyAfterAChoice() {
        works.value = works.value.copy(startDate = 19_000 * day)
        first.remote = first.remote.copy(startDate = 18_000 * day)
        second.remote = second.remote.copy(startDate = 19_000 * day)
        val model = model()
        model.openLocalReconciliationDialog()
        model.syncWithTrackers()
        assertEquals(emptyList<Any>(), first.writes + second.writes)
        assertEquals(19_000 * day, works.value.startDate)

        model.chooseSyncValue(TrackWriteField.START_DATE, TrackingSyncPolicy.Value.Day(18_000 * day))
        model.syncWithTrackers()
        assertEquals(18_000 * day, works.value.startDate)
        assertEquals(emptyList<Any>(), first.writes)
        assertEquals(listOf(TrackWriteField.START_DATE), second.writes.map { it.first })
    }

    @Test
    fun aDateAddedOnTheSiteMeanwhileIsNotReplaced() {
        works.value = works.value.copy(startDate = 19_000 * day)
        second.remote = second.remote.copy(startDate = 19_000 * day)
        val model = model()
        first.remote = first.remote.copy(startDate = 17_000 * day)
        model.openLocalReconciliationDialog()
        model.syncWithTrackers()

        assertEquals(emptyList<Any>(), first.writes)
        assertEquals(17_000 * day, first.remote.startDate)
        // The new date is now shown as a choice
        val state = model.state.value
        assertTrue(TrackingSyncPolicy.differences(state.localWork!!, state.trackItems).single().needsChoice)
    }

    @Test
    fun aChoiceMadeForOneAccountIsNeverSentToAnother() {
        works.value = works.value.copy(startDate = 19_000 * day)
        first.remote = first.remote.copy(startDate = 18_000 * day)
        val model = model()
        model.openLocalReconciliationDialog()
        model.chooseSyncValue(TrackWriteField.START_DATE, TrackingSyncPolicy.Value.Day(18_000 * day))
        first.signInRevision++
        model.syncWithTrackers()
        assertEquals(emptyList<Any>(), first.writes + second.writes)
        assertEquals(19_000 * day, works.value.startDate)
        assertTrue(model.state.value.showLocalReconciliationDialog)
        assertEquals("the new account needs its own choice", emptyMap<Any, Any>(), model.state.value.syncChoices)

        model.chooseSyncValue(TrackWriteField.START_DATE, TrackingSyncPolicy.Value.Day(18_000 * day))
        model.syncWithTrackers()
        assertEquals(18_000 * day, works.value.startDate)
        assertEquals(listOf(TrackWriteField.START_DATE), second.writes.map { it.first })
    }

    @Test
    fun aDateClearedHereComesBackOnlyWhenAskedFor() {
        first.remote = first.remote.copy(startDate = 18_000 * day)
        second.remote = second.remote.copy(startDate = 18_000 * day, lastChapterRead = 40.0)
        earlier += EarlierTrackingValue(null, null, EarlierTrackingValue.Field.START_DATE, "${19_000 * day}", 1L)
        val model = model()
        model.openLocalReconciliationDialog()
        assertEquals(setOf(TrackWriteField.START_DATE), model.state.value.syncSkipped)
        model.syncWithTrackers()
        assertEquals(null, works.value.startDate)
        assertEquals(listOf(TrackWriteField.CHAPTER_PROGRESS), second.writes.map { it.first })

        model.openLocalReconciliationDialog()
        model.skipSyncField(TrackWriteField.START_DATE, false)
        model.syncWithTrackers()
        assertEquals(18_000 * day, works.value.startDate)
    }

    @Test
    fun aChangedRawStatusBlocksRestore() {
        val old = EarlierTrackingValue(2L, 2L, EarlierTrackingValue.Field.STATUS, "2", 1L)
        earlier += old
        val model = model()
        model.openEarlierValues()
        assertTrue(old in model.state.value.earlierValues.orEmpty())
        first.remote = first.remote.copy(status = 17L)
        model.restoreEarlierValue(old)
        assertTrue(first.writes.isEmpty())
    }

    @Test
    fun aNewerRemoteDateBlocksRestore() {
        first.remote = first.remote.copy(startDate = 19_000 * day)
        val old = EarlierTrackingValue(2L, 2L, EarlierTrackingValue.Field.START_DATE, "${18_000 * day}", 1L)
        earlier += old
        val model = model()
        model.openEarlierValues()
        first.remote = first.remote.copy(startDate = 20_000 * day)
        model.restoreEarlierValue(old)
        assertTrue(first.writes.isEmpty())
    }

    @Test
    fun partialRemoteDateIsNotAnEmptyDate() {
        works.value = works.value.copy(startDate = 19_000 * day)
        first.partialStart = true
        val model = model()
        model.openLocalReconciliationDialog()
        model.syncWithTrackers()
        assertTrue(first.writes.isEmpty())
        assertEquals(1, second.writes.size)
    }

    @Test
    fun anEarlierValueGoesBackWhereItCameFrom() {
        first.remote = first.remote.copy(startDate = 19_000 * day)
        val old = EarlierTrackingValue(2L, 2L, EarlierTrackingValue.Field.START_DATE, "${18_000 * day}", 1L)
        val here = EarlierTrackingValue(null, null, EarlierTrackingValue.Field.SCORE, "80.0", 1L)
        earlier += listOf(old, here)
        val model = model()
        model.openEarlierValues()
        assertEquals(listOf(old, here), model.state.value.earlierValues)

        model.restoreEarlierValue(old)
        assertEquals(listOf<Any>(TrackWriteField.START_DATE to 18_000 * day), first.writes)
        assertEquals(null, works.value.startDate)

        model.restoreEarlierValue(here)
        assertEquals(80.0, works.value.score)
        assertEquals(1, first.writes.size)
        assertEquals(emptyList<Any>(), second.writes)
    }

    @Test
    fun aFailedRestoreChangesNothing() {
        first.remote = first.remote.copy(startDate = 19_000 * day)
        first.offline = true
        val model = model()
        model.restoreEarlierValue(EarlierTrackingValue(2L, 2L, EarlierTrackingValue.Field.START_DATE, "${18_000 * day}", 1L))
        assertEquals(emptyList<Any>(), first.writes)
        assertFalse(model.state.value.isLocalTrackingActionInProgress)

        works.value = works.value.copy(finishDate = 10_000 * day)
        model.restoreEarlierValue(EarlierTrackingValue(null, null, EarlierTrackingValue.Field.START_DATE, "${18_000 * day}", 1L))
        assertEquals("a start after the finish can't be saved", null, works.value.startDate)
    }
}
