package eu.kanade.domain.track.interactor

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.TrackerRegistrationResult
import eu.kanade.tachiyomi.data.track.checkAutomaticBind
import exh.util.FakePreferenceStore
import exh.util.TrackWriteField
import exh.util.TrackWriteReceiptJournal
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.domain.track.repository.TrackRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.EmptyCoroutineContext

class AddTracksBindingFollowUpsSourceTest {
    private val bindSource = File("src/main/java/eu/kanade/domain/track/interactor/AddTracks.kt")
        .readText()
        .substringAfter("suspend fun bind(")
        .substringBefore("suspend fun bindEnhancedTrackers(")

    @Test
    fun automaticAdoptionImportsExistingEntryWithoutWritingNewerLocalProgressOrRunningChapterSync() {
        checkFollowUps(automatic = true, existing = true, expectedUploads = 0)
    }

    @Test
    fun manualAndNewAutomaticLinksStillUploadNewerProgress() {
        checkFollowUps(automatic = false, existing = true, expectedUploads = 1)
        checkFollowUps(automatic = true, existing = false, expectedUploads = 1)
    }

    private fun checkFollowUps(automatic: Boolean, existing: Boolean, expectedUploads: Int) {
        val remote = mockk<Tracker> {
            every { id } returns 2L
            every { isLoggedIn } returns true
            every { signInRevision } returns 12L
        }
        coEvery { remote.setRemoteLastChapterRead(any(), any()) } answers { firstArg<Track>() }
        val service = object : Tracker by remote {
            override suspend fun bind(track: Track, hasReadChapters: Boolean): Track {
                assertTrue(hasReadChapters)
                assertEquals(automatic, checkAutomaticBind(existingEntry = existing))
                return track
            }
        }
        val item = Track.create(2L).apply {
            manga_id = 10L
            remote_id = 42L
            title = "Fixture"
            status = 3L
            private = true
            last_chapter_read = 1.0
            started_reading_date = 1000L
        }
        val snapshot = checkNotNull(item.toDomainTrack(idRequired = false))
        val repository = mockk<TrackRepository>()
        val saved = snapshot.copy(id = 7L)
        coEvery { repository.getTracksByMangaId(10L) } returns listOf(saved)
        coEvery { repository.getTracksByRemoteId(2L, 42L) } returns listOf(saved)
        val scope = BatchProgressScope(repository, 10L, 2L, 42L, setOf(10L)) { true }
        val chapters = mockk<GetChaptersByMangaId>()
        coEvery { chapters.await(10L) } returns listOf(
            Chapter.create().copy(mangaId = 10L, read = true, chapterNumber = 4.0),
        )
        val insert = mockk<InsertTrack>(relaxUnitFun = true)
        val local = mockk<SyncLocalTrackingFromExternal>(relaxUnitFun = true)
        val sync = mockk<SyncChapterProgressWithTrack>()
        coEvery { sync.await(any(), any(), any()) } returns null
        val writer = AddTracks(insert, sync, chapters, mockk(), local)
        val result = runBlocking(if (automatic) scope else EmptyCoroutineContext) {
            if (automatic) writer.bind(service, item, 10L, setOf(10L), 12L) else writer.bind(service, item, 10L)
        }
        assertEquals(TrackerRegistrationResult.Linked, result)
        coVerify(exactly = 1) { insert.saveBinding(snapshot, onlyIfMissing = automatic) }
        coVerify(exactly = 1) { local.sync(snapshot, service) }
        coVerify(exactly = 0) { remote.update(any(), any()) }
        coVerify(exactly = 0) { remote.setRemoteStartDate(any(), any()) }
        coVerify(exactly = expectedUploads) { remote.setRemoteLastChapterRead(any(), any()) }
        coVerify(exactly = expectedUploads) { sync.await(any(), any(), any()) }
    }

    private fun linkWithBlankStart(
        read: Boolean = true,
        remoteStatus: Long = 1L,
        remoteChapter: Double = 1.0,
        known: LocalDate? = LocalDate.of(2021, 5, 12),
        prepare: Track.() -> Unit = {},
    ): Pair<Tracker, GetKnownStartDate> {
        val previousInjekt = Injekt
        Injekt = InjektScope(DefaultRegistrar()).apply { addSingleton(SourcePreferences(FakePreferenceStore())) }
        try {
            TrackWriteReceiptJournal.clear()
            val service = mockk<Tracker> {
                every { id } returns 2L
                every { isLoggedIn } returns true
                every { signInRevision } returns 12L
                every { supportsReadingDates } returns true
                every { getReadingStatus() } returns 1L
                every { getCompletionStatus() } returns 2L
                every { getRereadingStatus() } returns 6L
            }
            coEvery { service.bind(any(), any()) } answers { firstArg<Track>() }
            coEvery { service.setRemoteLastChapterRead(any(), any()) } answers { firstArg<Track>() }
            coEvery { service.setRemoteStartDate(any(), any()) } returns Unit
            val item = Track.create(2L).apply {
                manga_id = 10L
                remote_id = 42L
                title = "Fixture"
                status = remoteStatus
                last_chapter_read = remoteChapter
                prepare()
            }
            val saved = checkNotNull(item.toDomainTrack(idRequired = false)).copy(id = 7L)
            val repository = mockk<TrackRepository>()
            coEvery { repository.getTracksByMangaId(10L) } returns listOf(saved)
            coEvery { repository.getTracksByRemoteId(2L, 42L) } returns listOf(saved)
            val chapters = mockk<GetChaptersByMangaId>()
            coEvery { chapters.await(10L) } returns
                listOf(Chapter.create().copy(mangaId = 10L, read = read, chapterNumber = 4.0))
            val sync = mockk<SyncChapterProgressWithTrack>()
            coEvery { sync.await(any(), any(), any()) } returns null
            val starts = mockk<GetKnownStartDate>()
            coEvery { starts.await(10L, 2L, any()) } returns known
            val writer = AddTracks(mockk(relaxUnitFun = true), sync, chapters, mockk(), null, starts)
            val scope = BatchProgressScope(repository, 10L, 2L, 42L, setOf(10L)) { true }
            assertEquals(
                TrackerRegistrationResult.Linked,
                runBlocking(scope) { writer.bind(service, item, 10L, setOf(10L), 12L) },
            )
            return service to starts
        } finally {
            Injekt = previousInjekt
        }
    }

    @Test
    fun `a blank start date is filled with the oldest known one and can be undone`() {
        val day = LocalDate.of(2021, 5, 12).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val (withProgress) = linkWithBlankStart()
        coVerify(exactly = 1) {
            withProgress.setRemoteLastChapterRead(match { it.started_reading_date == day && it.start_date_changed }, 4)
        }
        coVerify(exactly = 0) { withProgress.setRemoteStartDate(any(), any()) }
        val receipt = TrackWriteReceiptJournal.snapshot().single()
        assertEquals(TrackWriteField.START_DATE to 0L, receipt.field to receipt.previousStartDate)

        // Being read on the tracker is enough, for example after moving to a new phone
        val (onlyDate) = linkWithBlankStart(read = false, remoteChapter = 40.0)
        coVerify(exactly = 1) { onlyDate.setRemoteStartDate(any(), day) }
        coVerify(exactly = 0) { onlyDate.setRemoteLastChapterRead(any(), any()) }
    }

    @Test
    fun `a start date is never replaced or guessed when linking`() {
        val exact = linkWithBlankStart(remoteChapter = 40.0) { started_reading_date = 1000L }
        val partialStart = linkWithBlankStart(remoteChapter = 40.0) { start_date_partial = true }
        val partialFinish = linkWithBlankStart(remoteChapter = 40.0) { finish_date_partial = true }
        val onlyPlanned = linkWithBlankStart(read = false, remoteStatus = 5L)
        for ((service, starts) in listOf(exact, partialStart, partialFinish, onlyPlanned)) {
            coVerify(exactly = 0) { starts.await(any(), any(), any()) }
            coVerify(exactly = 0) { service.setRemoteStartDate(any(), any()) }
        }
        val (unknown) = linkWithBlankStart(known = null)
        coVerify(exactly = 1) { unknown.setRemoteLastChapterRead(match { it.started_reading_date == 0L && !it.start_date_changed }, 4) }
        assertTrue(TrackWriteReceiptJournal.isEmpty())
    }

    @Test
    fun changingAccountsDuringChapterLookupPreventsTheRemoteRequest() {
        var revision = 12L
        val service = mockk<Tracker> {
            every { isLoggedIn } returns true
            every { signInRevision } answers { revision }
        }
        val chapters = mockk<GetChaptersByMangaId>()
        coEvery { chapters.await(10L) } answers {
            revision++
            emptyList()
        }
        val writer = AddTracks(mockk(), mockk(), chapters, mockk())
        assertThrows(TrackerBindNotStartedException::class.java) {
            runBlocking { writer.bind(service, mockk(), 10L, recipientIds = setOf(10L), expectedRevision = revision) }
        }
        coVerify(exactly = 0) { service.bind(any(), any()) }
    }

    @Test
    fun aManualGroupBindResponseCannotSaveAfterItsMembershipChanges() = runBlocking {
        var stillJoined = true
        val service = mockk<Tracker> {
            every { id } returns 2L
            every { isLoggedIn } returns true
            every { signInRevision } returns 12L
            coEvery { bind(any(), any()) } answers {
                stillJoined = false
                firstArg<Track>()
            }
        }
        val item = Track.create(2L).apply {
            manga_id = 10L
            remote_id = 42L
            title = "Fixture"
        }
        val chapters = mockk<GetChaptersByMangaId> { coEvery { await(10L) } returns emptyList() }
        val insert = mockk<InsertTrack>()
        val local = mockk<SyncLocalTrackingFromExternal>()
        val scope = BatchProgressScope(
            mockk(),
            10L,
            2L,
            42L,
            setOf(10L),
            eligible = { stillJoined },
            guardMembership = true,
        ) { true }

        val outcome = kotlinx.coroutines.withContext(scope) {
            AddTracks(insert, mockk(), chapters, mockk(), local).bind(service, item, 10L, setOf(10L), 12L)
        }

        assertEquals(TrackerRegistrationResult.RemoteAcceptedLocalSaveFailed, outcome)
        coVerify(exactly = 1) { service.bind(any(), any()) }
        coVerify(exactly = 0) { insert.saveBinding(any(), any()) }
        coVerify(exactly = 0) { local.sync(any(), any()) }
    }

    @Test
    fun `remote accepted binding persists before follow-up sync with distinct failure callbacks`() {
        val providerBind = bindSource.indexOf("val boundItem = tracker.bind(item, hasReadChapters)")
        val followUps = bindSource.indexOf("runTrackerBindingFollowUps(")
        val persist = bindSource.indexOf("persistLocalTrack = {")
        val share = bindSource.indexOf("ShareTrackerBindingWithLinkedVersions().await(track, recipientIds)")
        val synchronize = bindSource.indexOf("synchronize = {")
        val externalSync = bindSource.indexOf("syncLocalTrackingFromExternal?.sync(track, tracker)")
        val chapterSync = bindSource.indexOf("syncChapterProgressWithTrack.await(mangaId, track, tracker)")
        val localFailure = bindSource.indexOf("onLocalPersistenceFailure = { failure ->")
        val syncFailure = bindSource.indexOf("onSynchronizationFailure = { failure ->")

        assertTrue(bindSource.contains("= withNonCancellableContext"))
        assertTrue(providerBind >= 0 && providerBind < followUps)
        assertTrue(followUps < persist && persist < synchronize)
        // KMK v0.8.24: the entry is shared with linked versions only after it is saved locally, before follow-up sync
        assertTrue(persist < share && share < synchronize)
        assertTrue(synchronize < externalSync && externalSync < chapterSync)
        assertTrue(chapterSync < localFailure && localFailure < syncFailure)
        assertTrue(bindSource.contains("RemoteAcceptedLocalSaveFailed"))
        assertTrue(bindSource.contains("KMR.strings.tracking_added_sync_failed"))
    }

    // KMK --> v0.8.24: adding a tracker waits for these uploads; progress and start date share one request
    @Test
    fun `start date is resolved first and sent with the progress upload, separately only when no progress is due`() {
        val adoption = bindSource.indexOf("bindContext is AutomaticTrackerBind && bindContext.existingEntry")
        val stop = bindSource.indexOf("return@runTrackerBindingFollowUps", adoption)
        val startDate = bindSource.indexOf("val startDate = knownStartDate(tracker, track, boundItem, mangaId, hasReadChapters)")
        val withStartDate = bindSource.indexOf("val withStartDate = startDate?.let { track.copy(startDate = it) } ?: track")
        val progress = bindSource.indexOf("tracker.setRemoteLastChapterRead(")
        val onlyDate = bindSource.indexOf("} else if (startDate != null) {")
        val dateUpload = bindSource.indexOf("tracker.setRemoteStartDate(track.toDbTrack(), startDate)")

        assertTrue(adoption >= 0 && stop in adoption until startDate)
        assertTrue(startDate in 0 until withStartDate && withStartDate < progress)
        assertTrue(bindSource.indexOf("withStartDate.toDbTrack().also {") in progress until onlyDate)
        assertTrue(bindSource.indexOf("it.start_date_changed = startDate != null") in progress until onlyDate)
        assertTrue(progress < onlyDate && onlyDate < dateUpload)
        assertTrue(Regex.fromLiteral("tracker.setRemoteStartDate(").findAll(bindSource).count() == 1)
        assertTrue(Regex.fromLiteral("tracker.setRemoteLastChapterRead(").findAll(bindSource).count() == 1)
    }
    // KMK <--
}
