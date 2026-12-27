package exh.recs.links

import eu.kanade.domain.track.interactor.AddTracks
import eu.kanade.domain.track.interactor.BatchProgressScope
import eu.kanade.domain.track.interactor.ReuseConfirmedGroupTrackerLink
import eu.kanade.domain.track.interactor.TrackerBindNotStartedException
import eu.kanade.tachiyomi.data.track.AutomaticTrackerSearch
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.TrackerRegistrationResult
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import java.io.File

class BatchTrackerLinkModelTest {

    @AfterEach
    fun tearDown() = TrackerAutoLinker.resetForTest()

    private fun result(title: String, id: Long) = TrackSearch.create(1).apply {
        this.title = title
        remote_id = id
        tracking_url = "https://tracker.invalid/$id"
    }

    @TempDir
    lateinit var device: File

    private fun newJournal() = TrackerAutoLinker.ReviewJournal(File(device, "tracker-auto-link"))

    private var revision = 10L
    private val tracker = mockk<Tracker> {
        every { id } returns 1L
        every { signInRevision } answers { revision }
        every { isLoggedIn } returns true
    }
    private val second = mockk<Tracker> {
        every { id } returns 2L
        every { signInRevision } returns 20L
        every { isLoggedIn } returns true
    }
    private val tracks = mockk<TrackRepository> {
        coEvery { getTracksByMangaIds(any()) } returns emptyList()
    }
    private val reuse = mockk<ReuseConfirmedGroupTrackerLink> {
        coEvery { canDispatch(any(), any(), any(), any()) } returns true
        coEvery { tryReuse(any(), any(), any()) } returns ReuseConfirmedGroupTrackerLink.Decision.NO_LINK
    }
    private val titles = mockk<GetManga> {
        coEvery { await(any<Long>()) } answers {
            Manga.create().copy(id = firstArg<Long>(), ogTitle = "Title ${firstArg<Long>()}")
        }
    }
    private val add = mockk<AddTracks> {
        coEvery { bind(any(), any(), any(), recipientIds = any(), expectedRevision = any()) } returns
            TrackerRegistrationResult.Linked
    }
    private var services = listOf(tracker)
    private var aliases = emptyList<String>()

    private fun linker(timeout: Long = 1_000) = object : TrackerAutoLinker.Linker(
        tracks = lazyOf(this@BatchTrackerLinkModelTest.tracks),
        getManga = lazyOf(titles),
        groupLink = lazyOf(reuse),
        addTracks = lazyOf(add),
        journal = lazyOf(newJournal()),
        searchTimeoutMs = timeout,
    ) {
        override fun trackers() = services
        override suspend fun groupTitles(manga: Manga) = aliases
    }

    private val latest get() = checkNotNull(TrackerAutoLinker.run.value)

    private fun verifyNoWrites() {
        coVerify(exactly = 0) { add.bind(any(), any(), any(), recipientIds = any(), expectedRevision = any()) }
    }

    @Test
    fun automaticLinksDefaultOnAndRespectAnExplicitOptOut() {
        val store = exh.util.FakePreferenceStore()
        val settings = eu.kanade.domain.track.service.TrackPreferences(store)
        assertTrue(settings.autoLinkExternalTrackersFromLocalTracking().get())
        settings.autoLinkExternalTrackersFromLocalTracking().set(false)
        assertFalse(eu.kanade.domain.track.service.TrackPreferences(store).autoLinkExternalTrackersFromLocalTracking().get())
    }

    @Test
    fun savedTitlesDrainOnceDuringAnActiveLookup() = runBlocking {
        val ready = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val seen = mutableListOf<Long>()
        val complete = CompletableDeferred<Unit>()
        val drain = LocalLinkDrain(this) {
            seen += it.id
            ready.complete(Unit)
            resume.await()
            if (it.id == 3L) complete.complete(Unit)
        }
        val request = LocalLinkRequest(1, "work", null, mapOf(1L to revision))
        drain.offer(request)
        withTimeout(5_000) { ready.await() }
        drain.offer(request)
        drain.offer(request.copy(id = 2))
        drain.offer(request.copy(id = 3))
        resume.complete(Unit)
        withTimeout(5_000) { complete.await() }
        assertEquals(listOf(1L, 2L, 3L), seen)
    }

    @Test
    fun savedLinksDoNotReplaceTheForegroundRetryOrAddSkippedSiblings() = runBlocking {
        coEvery { tracker.search("Title 1") } throws java.io.IOException("offline")
        coEvery { tracker.search("Title 2") } returns listOf(result("Title 2", 21))
        TrackerAutoLinker.linkAll(listOf(1), linker())
        val before = latest
        assertEquals(1, before.failed)
        val request = LocalLinkRequest(2, "work", null, mapOf(1L to revision))
        TrackerAutoLinker.linkSaved(request, linker(), { true }, { true })
        assertTrue(before === latest)
        coVerify(exactly = 1) { add.bind(tracker, any(), 2L, recipientIds = setOf(2L), expectedRevision = revision) }
    }

    @Test
    fun manualGroupJoinRechecksAMissReusesAnotherTrackerAndLeavesUncertainResultsManual() = runBlocking {
        val link = CrossSourceMangaLink(11, "/a", "group", "Title 1", 1, 1)
        services = listOf(tracker, second)
        coEvery { tracker.search("Title 1") } returns listOf(result("Different title", 13))
        coEvery { reuse.tryReuse(1L, second, any()) } returns ReuseConfirmedGroupTrackerLink.Decision.LINKED
        val request = LocalLinkRequest(1, "work", null, mapOf(1L to revision, 2L to 20L))
        val linker = linker()

        TrackerAutoLinker.linkSaved(request, linker, { true }, { true })
        TrackerAutoLinker.linkSaved(request, linker, { true }, { true })
        coVerify(exactly = 1) { tracker.search("Title 1") }
        val manualJoin = request.copy(manualGroupJoin = link)
        TrackerAutoLinker.linkSaved(manualJoin, linker, { true }, { false })
        coVerify(exactly = 1) { tracker.search("Title 1") }

        TrackerAutoLinker.linkSaved(manualJoin, linker, { true }, { true })

        coVerify(exactly = 2) { tracker.search("Title 1") }
        coVerify(exactly = 3) { reuse.tryReuse(1L, second, any()) }
        coVerify(exactly = 0) { second.search(any()) }
        verifyNoWrites()
    }

    @Test
    fun undoDisabledSettingAndSwitchedAccountBlockBackgroundLinks() = runBlocking {
        val request = LocalLinkRequest(1, "work", null, mapOf(1L to revision))
        TrackerAutoLinker.linkSaved(request, linker(), { false }, { true })
        TrackerAutoLinker.linkSaved(request.copy(revisions = mapOf(1L to revision - 1)), linker(), { true }, { true })
        TrackerAutoLinker.linkSaved(request, linker(), { true }, { false })
        coVerify(exactly = 0) { tracker.search(any()) }
        var member = true
        coEvery { tracker.search("Title 1") } answers {
            member = false
            listOf(result("Title 1", 13))
        }
        TrackerAutoLinker.linkSaved(request, linker(), { true }, { member })
        coVerify(exactly = 1) { tracker.search("Title 1") }
        verifyNoWrites()
        assertNull(TrackerAutoLinker.run.value)
    }

    private inner class JoinedGroup {
        val origin = CrossSourceMangaLink(11, "/a", "group", "Original Title", 1, 1)
        val peer = CrossSourceMangaLink(22, "/b", "group", "Saved Alias", 1, 1)
        val other = CrossSourceMangaLink(33, "/c", "group", "Original Title", 1, 1)
        val request = LocalLinkRequest(1, "work", origin, mapOf(1L to revision, 2L to 20L))
        var members = listOf(origin, peer, other)
        var confirmed = true
        var chapter = 58.0
        var excluded = 0L
        var hidden = 0L
        var enabled = true
        val saved = Track(9, 2, 1, 17, 31, "Saved Alias", 6.0, 10, 1, 0.0, "https://example.test/17", 0, 0, false)
        val rows = mutableListOf<Track>()
        val links = mockk<GetCrossSourceMangaLinks>()
        val identities = mockk<CrossSourceIdentityAuthorizationResolver>()
        val local = mockk<LocalTrackerRepository>()
        val groups = AutomaticGroupTrackerLinks(links, identities, titles, local, tracks) { it != hidden }
        val worker = object : TrackerAutoLinker.Linker(
            tracks = lazyOf(this@BatchTrackerLinkModelTest.tracks),
            getManga = lazyOf(titles),
            groupLink = lazyOf(reuse),
            addTracks = lazyOf(add),
            journal = lazyOf(newJournal()),
        ) {
            override fun trackers() = services
            override fun automaticGroups() = groups
        }

        init {
            every { tracker.refreshConfirmsLibraryId } returns true
            coEvery { links.awaitByGroupId("group") } answers { members }
            coEvery { identities.confirmedGroupMembers(11, "/a", any()) } answers {
                if (confirmed) members else listOf(origin)
            }
            coEvery { local.isLocalTrackingExcluded(any(), any()) } answers { firstArg<Long>() == excluded }
            coEvery { local.getWorkIdBySourceUrl(any(), any()) } returns "work"
            val work = mockk<LocalTrackedWork>()
            every { work.lastChapterNumber } answers { chapter }
            every { work.status } returns LocalTrackedWorkStatus.READING
            every { work.lastChapterSource } returns peer.source
            coEvery { local.getWork("work") } returns work
            val sourceRow = mockk<LocalTrackedWorkSource>()
            every { sourceRow.source } returns peer.source
            every { sourceRow.url } returns peer.url
            every { sourceRow.inheritanceOptedOut } returns false
            coEvery { local.getSources("work") } returns listOf(sourceRow)
            members.forEachIndexed { index, link ->
                coEvery { titles.await(link.url, link.source) } returns Manga.create().copy(
                    id = index + 1L,
                    source = link.source,
                    url = link.url,
                    ogTitle = if (link == peer) "Current Alias" else link.title,
                )
            }
            coEvery { tracks.getTracksByMangaIds(any()) } answers { rows.filter { it.mangaId in firstArg<List<Long>>() } }
            coEvery { tracks.insertGroupBindingsIfUnchanged(any(), any()) } answers {
                val additions = secondArg<List<Track>>()
                val ids = additions.map { it.mangaId } + firstArg<List<Track>>().map { it.mangaId }
                val current = rows.filter { it.trackerId == additions.first().trackerId && it.mangaId in ids }
                if (current != firstArg<List<Track>>()) {
                    false
                } else {
                    rows += additions
                    true
                }
            }
            coEvery { tracker.refreshExisting(any()) } answers {
                firstArg<eu.kanade.tachiyomi.data.database.models.Track>().apply { library_id = 31L }
            }
            coEvery { tracker.search(any()) } returns emptyList()
        }

        suspend fun run() = TrackerAutoLinker.linkSaved(request, worker, { enabled }, { true })
    }

    @Test
    fun twoEditionNamesCanConfirmOneDifferentCanonicalTitleOnEverySearchableTracker() = runBlocking {
        val group = JoinedGroup()
        val ids = listOf(1L, 2L, 3L, 4L, 5L, 7L, 11L)
        services = ids.map { service ->
            mockk<Tracker> {
                every { id } returns service
                every { signInRevision } returns revision
                every { isLoggedIn } returns true
                coEvery { search(any()) } answers {
                    listOf(result("Canonical title", 100 + service).apply { tracker_id = service })
                }
            }
        }
        coEvery { add.bind(any(), any(), 1L, recipientIds = setOf(1L, 2L, 3L), expectedRevision = revision) } coAnswers {
            val service = firstArg<Tracker>().id
            val hit = secondArg<TrackSearch>()
            require(hit.tracker_id == service && hit.remote_id == 100 + service)
            val progress = checkNotNull(currentCoroutineContext()[BatchProgressScope])
            check(progress.persistGroup(group.saved.copy(mangaId = 1L, trackerId = service, remoteId = hit.remote_id)))
            TrackerRegistrationResult.Linked
        }
        val request = group.request.copy(revisions = ids.associateWith { revision })
        repeat(2) { TrackerAutoLinker.linkSaved(request, group.worker, { true }, { true }) }
        for (service in services) {
            val rows = group.rows.filter { it.trackerId == service.id }
            assertEquals(setOf(1L, 2L, 3L), rows.map { it.mangaId }.toSet())
            assertTrue(rows.all { it.remoteId == 100 + service.id })
            coVerify(exactly = 1) { service.search("Original Title") }
            coVerify(exactly = 1) { service.search("Current Alias") }
            coVerify(exactly = 1) { add.bind(service, any(), any(), recipientIds = any(), expectedRevision = any()) }
        }
    }

    @Test
    fun storedAndCurrentTitleFromOneEditionCannotAloneAuthorizeAnUnrelatedName() = runBlocking {
        val group = JoinedGroup()
        val hits = listOf(result("Tracker title", 76))
        coEvery { tracker.search("Saved Alias") } returns hits
        coEvery { tracker.search("Current Alias") } returns hits
        group.run()
        verifyNoWrites()
    }

    @Test
    fun conflictingOrUnverifiedSiblingCannotFallThroughToAFreshBind() = runBlocking {
        coEvery { reuse.tryReuse(1L, tracker, any()) } returns ReuseConfirmedGroupTrackerLink.Decision.BLOCKED
        coEvery { tracker.search(any()) } returns listOf(result("Title 1", 7))
        TrackerAutoLinker.linkAll(listOf(1L), linker())
        coVerify(exactly = 0) { tracker.search(any()) }
        verifyNoWrites()
    }

    @Test
    fun aSiblingLinkCreatedDuringSearchStopsDispatch() = runBlocking {
        coEvery { tracker.search(any()) } answers {
            coEvery { reuse.canDispatch(1, tracker, null, any()) } returns false
            listOf(result("Title 1", 7))
        }
        TrackerAutoLinker.linkAll(listOf(1L), linker())
        assertEquals(1, latest.failed)
        verifyNoWrites()
        assertTrue(newJournal().pending(setOf(TrackerAutoLinker.Key(1, 1))).isEmpty())
    }

    @Test
    fun trackerCancellationIsContainedAndAnUncertainWriteIsNotRetried() = runBlocking {
        services = listOf(tracker, second)
        coEvery { tracker.search(any()) } returns listOf(result("Title 1", 7))
        coEvery { second.search(any()) } throws kotlinx.coroutines.CancellationException("service search")
        coEvery { add.bind(tracker, any(), any(), recipientIds = any(), expectedRevision = any()) } throws
            kotlinx.coroutines.CancellationException("service write")
        TrackerAutoLinker.linkAll(listOf(1L), linker())
        assertEquals(2, latest.done)
        assertEquals(1, latest.needsReview)
        assertEquals(setOf(TrackerAutoLinker.Key(1, 2)), latest.failures)
        assertEquals(setOf(TrackerAutoLinker.Key(1, 1)), latest.reviewKeys)
    }

    @Test
    fun shortTitleNeedsSeparateEditionsAndCannotVetoTwoLongEditionNames() {
        val short = result("Again", 7)
        val names = listOf("Again", "First translation", "Second translation")
        val responses = listOf(listOf(short), listOf(short))
        assertNull(TrackerMatchPolicy.confidentMatch(names.take(2), responses, editionTitles = listOf("Again")))
        val hit = result("Canonical Name", 7)
        val votes = listOf(emptyList(), listOf(hit), listOf(hit))
        assertEquals(hit, TrackerMatchPolicy.confidentMatch(names, votes))
        assertEquals(hit, TrackerMatchPolicy.confidentMatch(names.reversed(), votes.reversed()))
    }

    @Test
    fun differentCanonicalTitleRequiresIndependentCompleteUnambiguousEvidence() {
        val names = listOf("First edition", "Other translation")
        val hit = result("Official name", 99)
        val other = result("Different title", 88)
        val responses = listOf(listOf(hit), listOf(hit))
        assertEquals(hit, TrackerMatchPolicy.confidentMatch(names, responses))
        // The full title's only result settles it unless another name's search misses it
        assertEquals(hit, TrackerMatchPolicy.confidentMatch(names, listOf(listOf(hit), emptyList())))
        assertEquals(hit, TrackerMatchPolicy.confidentMatch(names, listOf(listOf(hit), listOf(hit, other))))
        assertNull(TrackerMatchPolicy.confidentMatch(names, listOf(listOf(hit), listOf(other))))
        assertNull(TrackerMatchPolicy.confidentMatch(names, listOf(emptyList(), listOf(hit))))
        assertNull(TrackerMatchPolicy.confidentMatch(names, listOf(listOf(hit, other), emptyList())))
        // The complete search for the manga's own title found it: another name's lone, unnamed result can't veto it
        assertEquals(99L, TrackerMatchPolicy.confidentMatch(names, listOf(listOf(result(names.first(), 99)), listOf(other)))?.remote_id)
        // Without the manga's own title, two spellings of one query are one vote
        fun byOtherNames(names: List<String>, submitted: List<String> = names) =
            TrackerMatchPolicy.decide(names, responses, submitted, ownTitle = "!!!")
        assertEquals(TrackerMatchPolicy.Verdict.Match(hit), byOtherNames(names))
        assertEquals(TrackerMatchPolicy.Verdict.NoMatch, byOtherNames(names, listOf("First edition", "FIRST EDITION")))
        assertNull(TrackerMatchPolicy.confidentMatch(listOf("Short", "Other translation"), responses))
        assertEquals(TrackerMatchPolicy.Verdict.NoMatch, byOtherNames(listOf("First edition", "First edition!")))
        hit.remote_id = 0
        assertNull(TrackerMatchPolicy.confidentMatch(names, responses))
    }

    @Test
    fun savedGroupLinkWinsEvenAfterAMissAndFillsBothGaps() = runBlocking {
        val group = JoinedGroup()
        group.run()
        group.rows += group.saved
        group.run()
        coVerify(exactly = 3) { tracker.search(any()) }
        coVerify(exactly = 1) { tracker.refreshExisting(any()) }
        verifyNoWrites()
        assertEquals(setOf(1L, 2L, 3L), group.rows.map { it.mangaId }.toSet())
        assertTrue(group.rows.all { it.remoteId == 17L && it.lastChapterRead == 6.0 })
        assertEquals(group.saved, group.rows.first())
    }

    @Test
    fun sharedPositionRequiresAnEligibleSourceAndAStableReadingChapter() = runBlocking {
        val group = JoinedGroup()
        group.excluded = group.peer.source
        assertNull(checkNotNull(group.groups.resolve(group.request)).readingChapter)
        group.excluded = 0L
        val original = group.members
        coEvery { group.local.isLocalTrackingExcluded(group.peer.source, "/another-edition") } returns true
        group.members = original + group.peer.copy(url = "/another-edition")
        assertNull(checkNotNull(group.groups.resolve(group.request)).readingChapter)
        group.members = original
        group.chapter = Double.NaN
        assertNull(checkNotNull(group.groups.resolve(group.request)).readingChapter)
        group.chapter = 58.0
        coEvery { tracker.search("Saved Alias") } coAnswers {
            group.chapter = 59.0
            listOf(result("Saved Alias", 17))
        }
        group.run()
        verifyNoWrites()
    }

    @Test
    fun aliasOnlyMatchBindsOnceThenCopiesLocally() = runBlocking {
        val group = JoinedGroup()
        coEvery { tracker.search("Saved Alias") } returns listOf(result("Saved Alias", 17))
        coEvery { add.bind(tracker, any(), 1L, recipientIds = setOf(1L, 2L, 3L), expectedRevision = revision) } coAnswers {
            val progress = checkNotNull(currentCoroutineContext()[BatchProgressScope])
            assertEquals(58, progress.initialGroupChapter(0))
            assertEquals(58, progress.initialGroupChapter(60))
            assertEquals(58, progress.initialGroupChapter(58))
            assertNull(progress.initialGroupChapter(40))
            assertTrue(progress.persistGroup(group.saved.copy(mangaId = 1L)))
            TrackerRegistrationResult.Linked
        }
        group.run()
        group.run()
        coVerify(exactly = 1) { tracker.search("Current Alias") }
        coVerify(exactly = 1) { tracker.search("Saved Alias") }
        coVerify(exactly = 1) { add.bind(any(), any(), any(), recipientIds = any(), expectedRevision = any()) }
        assertEquals(listOf(1L, 2L, 3L), group.rows.map { it.mangaId })
    }

    @Test
    fun failedVerificationDoesNotPreventAnotherServiceFromSharingItsOwnLink() = runBlocking {
        val group = JoinedGroup()
        services = listOf(tracker, second)
        group.rows += group.saved
        group.rows += group.saved.copy(id = 10, trackerId = 2, remoteId = 81, libraryId = null)
        coEvery { tracker.refreshExisting(any()) } throws java.io.IOException("offline")
        every { second.refreshConfirmsLibraryId } returns false
        coEvery { second.refreshExisting(any()) } answers { firstArg() }
        group.run()
        assertEquals(listOf(group.saved), group.rows.filter { it.trackerId == 1L })
        assertEquals(setOf(1L, 2L, 3L), group.rows.filter { it.trackerId == 2L && it.remoteId == 81L }.map { it.mangaId }.toSet())
        coVerify(exactly = 0) { second.search(any()) }
        verifyNoWrites()
    }

    @Test
    fun changedLibraryEntryBlocksFurtherProgressWrites() = runBlocking {
        val group = JoinedGroup()
        coEvery { tracker.search("Original Title") } returns listOf(result("Original Title", 17))
        coEvery { tracks.getTracksByMangaId(1) } answers { group.rows.filter { it.mangaId == 1L } }
        var rejected = false
        coEvery { add.bind(tracker, any(), 1L, recipientIds = any(), expectedRevision = revision) } coAnswers {
            val scope = checkNotNull(currentCoroutineContext()[BatchProgressScope])
            val bound = group.saved.copy(mangaId = 1L)
            assertTrue(scope.persistGroup(bound))
            scope.capture(bound)
            group.rows[1] = group.rows[1].copy(libraryId = 999L)
            rejected = runCatching { scope.checkFollowUp() }.exceptionOrNull() is IllegalStateException
            TrackerRegistrationResult.Linked
        }
        group.run()
        assertTrue(rejected)
    }

    @Test
    fun undoAfterRemoteAcceptanceLeavesReviewMarkerAndNoLocalCopies() = runBlocking {
        val group = JoinedGroup()
        coEvery { tracker.search("Original Title") } returns listOf(result("Original Title", 17))
        coEvery { add.bind(tracker, any(), 1L, recipientIds = any(), expectedRevision = revision) } coAnswers {
            group.confirmed = false
            checkNotNull(currentCoroutineContext()[BatchProgressScope]).persistGroup(group.saved.copy(mangaId = 1L))
            TrackerRegistrationResult.Linked
        }
        group.run()
        assertTrue(group.rows.isEmpty())
        val keys = setOf(TrackerAutoLinker.Key(1L, 1L))
        assertEquals(keys, newJournal().pending(keys))
        group.confirmed = true
        group.run()
        coVerify(exactly = 1) { add.bind(any(), any(), any(), recipientIds = any(), expectedRevision = any()) }
    }

    @Test
    fun competingOrUnverifiableGroupEntriesNeverFallBackToSearch() = runBlocking {
        val group = JoinedGroup()
        group.rows += group.saved
        for (conflict in listOf(group.saved.copy(remoteId = 18), group.saved.copy(libraryId = 32))) {
            group.rows += conflict.copy(mangaId = 3)
            group.run()
            group.rows.removeAt(1)
        }
        coVerify(exactly = 0) { tracker.refreshExisting(any()) }
        coEvery { tracker.refreshExisting(any()) } returns null
        group.run()
        coVerify(exactly = 1) { tracker.refreshExisting(any()) }
        coVerify(exactly = 0) { tracker.search(any()) }
        coVerify(exactly = 0) { tracks.insertGroupBindingsIfUnchanged(any(), any()) }
        verifyNoWrites()
    }

    @Test
    fun changedMembershipPendingWritesAndDisabledSettingStopAutomaticSharing() = runBlocking {
        val group = JoinedGroup()
        group.rows += group.saved
        group.enabled = false
        group.run()
        group.enabled = true
        group.members = listOf(group.origin.copy(createdAt = 5), group.peer, group.other)
        group.run()
        group.members = listOf(group.origin, group.peer, group.other)
        val key = TrackerAutoLinker.Key(3, 1)
        assertTrue(newJournal().pending(setOf(key)).isEmpty())
        assertTrue(newJournal().reserve(key, 22))
        group.run()
        assertTrue(newJournal().clear(key))
        coVerify(exactly = 0) { tracker.refreshExisting(any()) }
        coEvery { tracker.refreshExisting(any()) } answers {
            group.confirmed = false
            firstArg<eu.kanade.tachiyomi.data.database.models.Track>().apply { library_id = 31L }
        }
        group.run()
        coVerify(exactly = 1) { tracker.refreshExisting(any()) }
        assertEquals(listOf(group.saved), group.rows)
        verifyNoWrites()
    }

    @Test
    fun excludedOrPrivateMembersCannotSupplyNamesOrReceiveLinks() = runBlocking {
        val group = JoinedGroup()
        group.hidden = 22
        group.run()
        group.excluded = 22
        group.hidden = 0
        group.rows += group.saved.copy(mangaId = 3)
        group.run()
        coVerify(exactly = 1) { tracker.search("Original Title") }
        coVerify(exactly = 0) { tracker.search("Saved Alias") }
        coVerify(exactly = 0) { tracker.search("Current Alias") }
        assertEquals(listOf(3L, 1L), group.rows.map { it.mangaId })
    }

    @Test
    fun differentMatchesAcrossGroupNamesOrUndoDuringSearchPreventBinding() = runBlocking {
        val group = JoinedGroup()
        coEvery { tracker.search("Original Title") } returns listOf(result("Original Title", 17))
        coEvery { tracker.search("Current Alias") } returns listOf(result("Current Alias", 18))
        group.run()
        coVerify(exactly = 1) { tracker.search("Saved Alias") }
        TrackerAutoLinker.resetForTest()
        coEvery { tracker.search("Original Title") } answers {
            group.members = listOf(group.peer, group.other)
            listOf(result("Original Title", 17))
        }
        group.run()
        coVerify(exactly = 2) { tracker.search("Original Title") }
        coVerify(exactly = 1) { tracker.search("Current Alias") }
        verifyNoWrites()
    }

    @Test
    fun onlyOneResultNamedLikeTheTitleOrAGroupVersionCounts() {
        val names = TrackerMatchPolicy.searchNames("Solo Farming in the Tower", listOf("Solo Farming In The Tower", "Tower Farming"))
        assertEquals(listOf("Solo Farming in the Tower", "Tower Farming"), names)
        val exact = result("Solo Farming in the Tower!", 10)
        fun match(vararg results: TrackSearch) = TrackerMatchPolicy.confidentMatch(names, listOf(results.toList(), emptyList()))
        assertEquals(exact, match(exact, result("Other", 11)))
        assertEquals(12L, match(result("Tower Farming", 12))?.remote_id)
        assertNull(match(result("Solo Farming in the Tower", 1), result("Tower Farming", 2)))
        assertNull(match(result("Tower Farming Returns", 12), result("Other", 11)))
        assertNull(match())
    }

    @Test
    fun onlyResultForTheFullTitleLinksUnderAnotherNameUnlessItMayBeAnotherEdition() {
        val title = "Solo Farming in the Tower"
        fun decide(
            entry: TrackSearch,
            own: String = title,
            creators: List<String> = emptyList(),
            submitted: String = own,
            complete: Boolean = true,
        ) = TrackerMatchPolicy.decide(listOf(own), listOf(listOf(entry)), listOf(submitted), complete = listOf(complete), creators = creators)
        fun entry(name: String = "Tap-eseo Hollo Nongsa", edit: TrackSearch.() -> Unit = {}) = result(name, 7).apply(edit)

        val match = entry()
        assertEquals(TrackerMatchPolicy.Verdict.Match(match), decide(match))
        // Creators agree on one part, whatever the order, the accents or the script
        val signed = entry { authors = listOf("ŌDA Eiichirō") }
        assertEquals(TrackerMatchPolicy.Verdict.Match(signed), decide(signed, creators = listOf("Eiichiro Oda, Someone Else")))
        val hangul = entry { authors = listOf("한글") }
        assertEquals(TrackerMatchPolicy.Verdict.Match(hangul), decide(hangul, creators = listOf("Eiichiro Oda")))
        val numbered = entry("Zweite Staffel") { alternativeTitles = listOf("Second Series 2") }
        assertEquals(TrackerMatchPolicy.Verdict.Match(numbered), decide(numbered, own = "Some Series 02"))

        // Signs of a remake, sequel, novel or another creator leave the pick to the reader
        val choice = TrackerMatchPolicy.Verdict.NeedsChoice
        assertEquals(choice, decide(signed, creators = listOf("Naoki Urasawa")))
        assertEquals(choice, decide(entry("Tower Farming (Remake)")))
        assertEquals(choice, decide(match, own = "$title Remake"))
        assertEquals(choice, decide(entry("Tower Farming 2")))
        val sequel = entry("Moon Garden 2") { alternativeTitles = listOf("Flower Moon", "Garden 3") }
        assertEquals(choice, decide(sequel, own = "Moon Garden"))
        val alias = entry("Moon Garden 2") { alternativeTitles = listOf("Moon Garden") }
        assertEquals(choice, decide(alias, own = "Moon Garden"))
        val names = listOf("Moon Garden", "Garden of the Moon")
        assertEquals(choice, TrackerMatchPolicy.decide(names, listOf(emptyList(), listOf(alias))))
        assertEquals(choice, TrackerMatchPolicy.decide(names, listOf(listOf(sequel), listOf(sequel))))
        assertEquals(choice, decide(sequel, own = "Moon Garden 3"))
        assertEquals(TrackerMatchPolicy.Verdict.Match(sequel), decide(sequel, own = "Garden of the Moon 02"))
        assertEquals(choice, decide(match, own = "$title 2"))
        assertEquals(choice, decide(entry { publishing_type = "light novel" }))

        // A partial or shortened search and short titles prove nothing by themselves
        assertEquals(choice, decide(match, complete = false))
        assertEquals(TrackerMatchPolicy.Verdict.NoMatch, decide(match, submitted = "Solo Farming"))
        assertEquals(TrackerMatchPolicy.Verdict.NoMatch, decide(match, own = "Kiss"))
        assertEquals(TrackerMatchPolicy.Verdict.NoMatch, decide(entry("Kiss")))
    }

    @Test
    fun soleSequelWithUnnumberedAliasRequiresChoiceWithoutBinding() = runBlocking {
        verifySequelNeedsChoice("2")
    }

    @Test
    fun fullWidthSequelNumberRequiresChoiceWithoutBinding() = runBlocking {
        verifySequelNeedsChoice("\uFF12")
    }

    @Test
    fun arabicIndicSequelNumberRequiresChoiceWithoutBinding() = runBlocking {
        verifySequelNeedsChoice("\u0662")
    }

    private suspend fun verifySequelNeedsChoice(number: String) {
        val sequel = result("Moon Garden $number", 7).apply { alternativeTitles = listOf("Flower Moon") }
        coEvery { tracker.search("Moon Garden") } returns listOf(sequel)
        coEvery { titles.await(1L) } returns Manga.create().copy(id = 1L, ogTitle = "Moon Garden")
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(setOf(TrackerAutoLinker.Key(1, 1)), latest.choiceKeys)
        verifyNoWrites()
    }

    @Test
    fun onlyResultUnderAnotherNameIsLinkedByTheBatchAndChecksTheCreator() = runBlocking {
        val entry = result("Localized Name", 7).apply { authors = listOf("Naoki Urasawa") }
        coEvery { tracker.search("Solo Farming") } returns listOf(entry)
        coEvery { titles.await(1L) } returns Manga.create().copy(id = 1L, ogTitle = "Solo Farming", ogAuthor = "Urasawa Naoki")
        coEvery { titles.await(2L) } returns Manga.create().copy(id = 2L, ogTitle = "Solo Farming", ogAuthor = "Eiichiro Oda")
        TrackerAutoLinker.linkAll(listOf(1, 2), linker())
        assertEquals(1, latest.linked)
        assertEquals(setOf(TrackerAutoLinker.Key(2, 1)), latest.choiceKeys)
        coVerify(exactly = 1) { add.bind(tracker, any(), any(), recipientIds = any(), expectedRevision = any()) }
    }

    @Test
    fun remoteAliasesKeepTheCanonicalEntryAndCannotOverrideAConflict() {
        val names = listOf("Another Name", "Saved Title")
        val hit = result("Service Title", 7).apply { alternativeTitles = listOf("Saved Title!", "Another Name") }
        val other = result("Different", 8).apply { alternativeTitles = listOf("Saved Title") }
        fun match(vararg hits: TrackSearch) = TrackerMatchPolicy.confidentMatch(names, listOf(listOf(hit), hits.toList()))
        assertTrue(match(hit) === hit)
        assertEquals("Service Title", match()?.title)
        assertNull(match(other))
        assertNull(match(result("Another Name", 8)))
        assertNull(match(result("Other", 0).apply { alternativeTitles = listOf("Another Name") }))
        assertNull(TrackerMatchPolicy.confidentMatch(listOf("Another Name Returns"), listOf(listOf(hit, other))))
    }

    @Test
    fun shortRemoteAliasNeedsTwoDifferentSubmittedQueries() {
        val names = listOf("A longer name", "Kiss")
        val hit = result("Unrelated display name", 7).apply { alternativeTitles = listOf("Kiss", "Kiss!") }
        val responses = listOf(listOf(hit), listOf(hit))
        assertNull(TrackerMatchPolicy.confidentMatch(names, listOf(listOf(hit, hit), emptyList())))
        assertNull(TrackerMatchPolicy.confidentMatch(names, responses, listOf("x".repeat(64), "X".repeat(64))))
        assertEquals(7L, TrackerMatchPolicy.confidentMatch(names, responses)?.remote_id)
    }

    @Test
    fun truncatedResultsNeverAuthorizeAGroupWriteOrCacheAMiss() = runBlocking {
        val group = JoinedGroup()
        coEvery { tracker.search("Saved Alias") } coAnswers {
            checkNotNull(currentCoroutineContext()[AutomaticTrackerSearch]).hasMoreResults = true
            listOf(result("Other", 17).apply { alternativeTitles = listOf("Saved Alias") })
        }
        group.run()
        group.run()
        coVerify(exactly = 2) { tracker.search("Saved Alias") }
        verifyNoWrites()
        assertTrue(group.rows.isEmpty())
    }

    @Test
    fun shortTitleNeedsTheSameExactIdFromDistinctQueries() {
        val hit = result("Again!", 7)
        val alias = result("Another Name", 7)
        val names = listOf("Again", "Another Name")
        fun match(first: List<TrackSearch>, second: List<TrackSearch>) =
            TrackerMatchPolicy.confidentMatch(names, listOf(first, second))

        assertNull(match(listOf(hit, hit), emptyList()))
        assertNull(match(emptyList(), listOf(alias)))
        assertNull(match(listOf(hit), listOf(result("Again Later", 7))))
        assertNull(match(listOf(hit), listOf(result("Another Name", 8))))
        assertNull(TrackerMatchPolicy.confidentMatch(listOf("Again", "AGAIN!"), listOf(listOf(hit), listOf(hit))))
        assertNull(TrackerMatchPolicy.confidentMatch(listOf("Longer Title", "Kiss"), listOf(emptyList(), listOf(result("Kiss", 9)))))
        assertEquals(7L, match(listOf(hit), listOf(alias))?.remote_id)
        assertEquals(7L, match(listOf(hit), listOf(hit))?.remote_id)
    }

    @Test
    fun changedGroupNameReopensMissAndCorroboratesShortTitle() = runBlocking {
        coEvery { titles.await(1L) } returns Manga.create().copy(id = 1L, ogTitle = "Kiss")
        aliases = listOf("KISS!")
        coEvery { tracker.search("Kiss") } returns listOf(result("Kiss", 17))
        coEvery { tracker.search("Second Name") } returns listOf(result("Second Name", 17))
        TrackerAutoLinker.linkAll(listOf(1), linker())
        // An uncorroborated short title is a possible match for the reader to confirm, not a miss
        assertEquals(1, latest.needsChoice)
        verifyNoWrites()
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(1, latest.needsChoice)
        coVerify(exactly = 1) { tracker.search("Kiss") }

        aliases = listOf("Second Name")
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(1, latest.linked)
        assertTrue(TrackerAutoLinker.tried.value.isEmpty())
        coVerify(exactly = 2) { tracker.search("Kiss") }
        coVerify(exactly = 1) { tracker.search("Second Name") }
        coVerify(exactly = 1) { add.bind(tracker, any(), 1L, recipientIds = setOf(1L), expectedRevision = 10L) }
    }

    @Test
    fun verifiedGroupLinkStillWinsForCompactTitle() = runBlocking {
        coEvery { titles.await(1L) } returns Manga.create().copy(id = 1L, ogTitle = "Kiss")
        coEvery { reuse.tryReuse(1L, tracker, any()) } returns ReuseConfirmedGroupTrackerLink.Decision.LINKED
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(1, latest.linked)
        coVerify(exactly = 0) { tracker.search(any()) }
        verifyNoWrites()
    }

    @Test
    fun rejectionDuringFirstQueryStopsBeforeSendingAlias() = runBlocking {
        val origin = CrossSourceMangaLink(11, "/a", "group", "Original Title", 1, 1)
        val sibling = CrossSourceMangaLink(22, "/b", "group", "Rejected Alias", 1, 1)
        coEvery { titles.await(1L) } returns Manga.create().copy(id = 1L, source = 11L, url = "/a", ogTitle = origin.title)
        val links = mockk<GetCrossSourceMangaLinks>()
        coEvery { links.awaitBySourceUrl(11L, "/a") } returns origin
        coEvery { links.awaitByGroupId("group") } returns listOf(origin, sibling)
        val pair = CrossSourceIdentityDecisionPolicy.canonicalPair(CrossSourceRecordKey(11, "/a"), CrossSourceRecordKey(22, "/b"))
        var decision = CrossSourceIdentityDecisionPolicy.userDecision(pair, CrossSourceIdentityDecisionValue.USER_CONFIRMED, null, 2)
        val decisions = mockk<GetCrossSourceIdentityDecisions>()
        coEvery { decisions.await(pair) } answers { decision }
        val realLookup = object : TrackerAutoLinker.Linker(
            tracks = lazyOf(this@BatchTrackerLinkModelTest.tracks),
            getManga = lazyOf(titles),
            groupLinks = lazyOf(links),
            identities = lazyOf(CrossSourceIdentityAuthorizationResolver(decisions)),
            groupLink = lazyOf(reuse),
            addTracks = lazyOf(add),
            journal = lazyOf(newJournal()),
        ) {
            override fun trackers() = services
        }
        coEvery { tracker.search(origin.title) } answers {
            decision = CrossSourceIdentityDecisionPolicy.userDecision(pair, CrossSourceIdentityDecisionValue.USER_REJECTED, decision, 3)
            listOf(result(origin.title, 17))
        }
        TrackerAutoLinker.linkAll(listOf(1), realLookup)
        assertEquals(1, latest.failed)
        assertTrue(TrackerAutoLinker.tried.value.isEmpty())
        coVerify(exactly = 1) { tracker.search(origin.title) }
        coVerify(exactly = 0) { tracker.search(sibling.title) }
        verifyNoWrites()
    }

    @Test
    fun missCacheEvictsOldestAndExpiresWithoutExtendingOnRead() {
        var time = 0L
        val cache = TrackerAutoLinker.MissCache(capacity = 2, lifetimeMs = 10L) { time }
        val first = TrackerAutoLinker.Key(1, 1)
        val second = TrackerAutoLinker.Key(2, 1)
        val third = TrackerAutoLinker.Key(3, 1)
        val names = listOf("Original")
        cache.remember(first, 10, names)
        time = 1L
        cache.remember(second, 10, names)
        time = 2L
        cache.remember(third, 10, names)
        assertEquals(setOf(second, third), cache.keys(mapOf(1L to 10L)))
        assertFalse(cache.matches(second, 11, names))
        assertFalse(cache.matches(second, 10, names + "Added"))
        time = 10L
        assertTrue(cache.matches(second, 10, names))
        time = 11L
        assertEquals(1L, cache.expire())
        assertEquals(setOf(third), cache.keys(mapOf(1L to 10L)))
        time = 12L
        assertNull(cache.expire())
        assertTrue(cache.keys(mapOf(1L to 10L)).isEmpty())
    }

    @Test
    fun competingAliasesCannotBindEvenIfTheFirstResponseWasUnique() = runBlocking {
        aliases = listOf("Alias", "Alias!")
        coEvery { tracker.search("Title 1") } returns listOf(result("Title 1", 1))
        coEvery { tracker.search("Alias") } returns listOf(result("Alias", 2))
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(0, latest.notFound)
        assertEquals(1, latest.needsChoice)
        assertEquals(setOf(TrackerAutoLinker.Key(1, 1)), latest.choiceKeys)
        TrackerAutoLinker.linkAll(listOf(1), linker())
        // Reported again without searching again
        assertEquals(1, latest.needsChoice)
        coVerify(exactly = 1) { tracker.search("Alias") }
        verifyNoWrites()
    }

    @Test
    fun repeatedRemoteIdAcrossNamesBindsOnceAndExcludesAlreadyLinkedRecipients() = runBlocking {
        aliases = listOf("Alias")
        val saved = mockk<Track> {
            every { mangaId } returns 2L
            every { trackerId } returns 1L
        }
        coEvery { tracks.getTracksByMangaIds(listOf(1L, 2L)) } returns listOf(saved)
        coEvery { tracker.search("Title 1") } returns listOf(result("Title 1", 7))
        coEvery { tracker.search("Alias") } returns listOf(result("Alias", 7))
        TrackerAutoLinker.linkAll(listOf(1, 2), linker())
        assertEquals(1, latest.total)
        assertEquals(1, latest.linked)
        coVerify(exactly = 1) { add.bind(tracker, any(), 1L, recipientIds = setOf(1L), expectedRevision = any()) }
    }

    @Test
    fun aliasRemovedAfterLookupCannotAuthorizeMutation() = runBlocking {
        aliases = listOf("Long Alias")
        coEvery { tracker.search("Title 1") } returns emptyList()
        coEvery { tracker.search("Long Alias") } returns listOf(result("Long Alias", 7))
        var reached = false
        coEvery { add.bind(tracker, any(), 1L, recipientIds = any(), expectedRevision = any()) } coAnswers {
            aliases = emptyList()
            reached = true
            requireNotNull(currentCoroutineContext()[BatchProgressScope]).validateDispatch()
            error("A revoked alias authorized a write")
        }
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertTrue(reached)
        assertEquals(1, latest.failed)
    }

    @Test
    fun changedGroupNamesInvalidateTheMatchBeforeBinding() = runBlocking {
        aliases = listOf("Alias")
        coEvery { tracker.search("Title 1") } returns emptyList()
        coEvery { tracker.search("Alias") } answers {
            aliases = emptyList()
            listOf(result("Alias", 7))
        }
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(1, latest.failed)
        verifyNoWrites()
    }

    @Test
    fun incompleteAliasSearchNeverBindsOrSuppresses() = runBlocking {
        aliases = listOf("Alias")
        coEvery { tracker.search("Title 1") } returns listOf(result("Title 1", 1))
        coEvery { tracker.search("Title 2") } returns emptyList()
        coEvery { tracker.search("Alias") } coAnswers { awaitCancellation() }
        TrackerAutoLinker.linkAll(listOf(1, 2), linker(timeout = 50))
        assertEquals(2, latest.failed)
        assertTrue(TrackerAutoLinker.tried.value.isEmpty())
        verifyNoWrites()
    }

    @Test
    fun retryRequiresExactIdsAndAccountsAndOnlyPropagatesToFailedPairs() = runBlocking {
        services = listOf(tracker, second)
        coEvery { tracker.search("Title 1") } returns listOf(result("Title 1", 1))
        coEvery { tracker.search("Title 2") } throws IllegalStateException()
        coEvery { second.search(any()) } returns emptyList()
        val ids = listOf(1L, 2L, 2L) // Skipped sibling 3 is absent.
        TrackerAutoLinker.linkAll(ids, linker())
        val first = latest
        assertEquals(4, first.total)
        assertEquals(1, first.failed)
        assertEquals(1, first.linked)
        assertTrue(first.matches(listOf(2, 1), services.reversed()))
        assertFalse(first.matches(listOf(1, 2, 3), services))
        assertFalse(first.matches(ids, listOf(tracker)))
        TrackerAutoLinker.linkAll(listOf(1, 3), linker(), retry = true)
        assertEquals(first, latest)
        coEvery { tracker.search("Title 2") } returns listOf(result("Title 2", 2))
        TrackerAutoLinker.linkAll(listOf(2, 1), linker(), retry = true)
        assertEquals(1, latest.total)
        assertEquals(1, latest.linked)
        coVerify(exactly = 1) { add.bind(tracker, any(), 1L, recipientIds = setOf(1L, 2L), expectedRevision = any()) }
        coVerify(exactly = 1) { add.bind(tracker, any(), 2L, recipientIds = setOf(2L), expectedRevision = any()) }
        coVerify(exactly = 2) { second.search(any()) }
    }

    @Test
    fun changedAccountBlocksAliasSearchBindingAndStaleRetry() = runBlocking {
        aliases = listOf("Alias")
        coEvery { tracker.search("Title 1") } answers {
            revision++
            listOf(result("Title 1", 1))
        }
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertFalse(latest.matches(listOf(1), services))
        TrackerAutoLinker.linkAll(listOf(1), linker(), retry = true)
        coVerify(exactly = 1) { tracker.search(any()) }
        verifyNoWrites()
    }

    @Test
    fun failedLinkReadStopsBeforeReuseOrSearch() = runBlocking {
        coEvery { tracks.getTracksByMangaIds(any()) } throws IllegalStateException()
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertTrue(latest.finished)
        assertEquals(1, latest.failed)
        coVerify(exactly = 0) { reuse.tryReuse(any(), any(), any()) }
        coVerify(exactly = 0) { tracker.search(any()) }
        verifyNoWrites()
    }

    @Test
    fun siblingLinkArrivingDuringSearchWinsOverBinding() = runBlocking {
        val saved = mockk<Track> {
            every { mangaId } returns 1L
            every { trackerId } returns 1L
        }
        coEvery { tracker.search(any()) } answers {
            coEvery { tracks.getTracksByMangaIds(any()) } returns listOf(saved)
            listOf(result("Title 1", 1))
        }
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(1, latest.linked)
        verifyNoWrites()
    }

    @Test
    fun remoteAcceptanceSurvivesRetryAndFreshBatchWithoutAnotherWrite() = runBlocking {
        coEvery { tracker.search("Title 1") } returns listOf(result("Title 1", 1))
        coEvery { tracker.search("Title 2") } throws IllegalStateException()
        coEvery { add.bind(any(), any(), any(), recipientIds = any(), expectedRevision = any()) } returns
            TrackerRegistrationResult.RemoteAcceptedLocalSaveFailed
        TrackerAutoLinker.linkAll(listOf(1, 2), linker())
        assertEquals(1, latest.needsReview)
        assertEquals(1, latest.failed)
        TrackerAutoLinker.linkAll(listOf(1, 2), linker(), retry = true)
        assertEquals(1, latest.needsReview)
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(1, latest.needsReview)
        assertEquals(0, latest.failed)
        coVerify(exactly = 1) { add.bind(any(), any(), any(), recipientIds = any(), expectedRevision = any()) }
        revision++
        assertTrue(TrackerAutoLinker.triedFor(services).isEmpty())
    }

    @Test
    fun freshProcessBlocksOnlyTheUnresolvedPairUntilTheSameRemoteLinkIsSaved() = runBlocking {
        val key = TrackerAutoLinker.Key(1, 1)
        coEvery { tracker.search("Title 1") } returns listOf(result("Title 1", 17))
        coEvery { add.bind(tracker, any(), 1L, recipientIds = any(), expectedRevision = any()) } returns
            TrackerRegistrationResult.RemoteAcceptedLocalSaveFailed
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(setOf(key), latest.reviewKeys)

        // Recreate every in-memory owner against the same files. The revision counter is process-local.
        TrackerAutoLinker.resetForTest()
        revision = 0L
        services = listOf(tracker, second)
        coEvery { second.search("Title 1") } returns listOf(result("Title 1", 27).apply { tracker_id = 2L })
        coEvery { second.search("Title 2") } returns emptyList()
        coEvery { tracker.search("Title 2") } returns listOf(result("Title 2", 37))
        TrackerAutoLinker.linkAll(listOf(1, 2), linker())
        assertEquals(setOf(key), latest.reviewKeys)
        assertEquals(1, latest.needsReview)
        assertEquals(2, latest.linked)
        coVerify(exactly = 1) { add.bind(tracker, any(), 2L, recipientIds = setOf(2L), expectedRevision = any()) }
        coVerify(exactly = 1) { add.bind(second, any(), 1L, recipientIds = setOf(1L, 2L), expectedRevision = 20L) }

        services = listOf(tracker)
        val local = mockk<Track> {
            every { mangaId } returns 1L
            every { trackerId } returns 1L
            every { remoteId } returns 99L
        }
        coEvery { tracks.getTracksByMangaIds(any()) } returns listOf(local)
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(setOf(key), latest.reviewKeys)
        TrackerAutoLinker.reconcileSaved(latest, listOf(local), linker())
        assertEquals(setOf(key), latest.reviewKeys)
        every { local.remoteId } returns 17L
        TrackerAutoLinker.reconcileSaved(latest, listOf(local), linker())
        assertTrue(latest.reviewKeys.isEmpty())
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertTrue(latest.reviewKeys.isEmpty())
        assertEquals(0, latest.needsReview)
        assertTrue(newJournal().pending(setOf(key)).isEmpty())
        coVerify(exactly = 1) { tracker.search("Title 1") }
        coVerify(exactly = 1) { add.bind(tracker, any(), 1L, recipientIds = any(), expectedRevision = any()) }
    }

    @Test
    fun laterSiblingCannotPropagateIntoAnUnresolvedPairInTheSameRun() = runBlocking {
        coEvery { tracker.search("Title 1") } returns listOf(result("Title 1", 17))
        coEvery { tracker.search("Title 2") } returns listOf(result("Title 2", 37))
        coEvery { add.bind(tracker, any(), any(), recipientIds = any(), expectedRevision = any()) } returns
            TrackerRegistrationResult.RemoteAcceptedLocalSaveFailed
        TrackerAutoLinker.linkAll(listOf(1, 2), linker())
        assertEquals(setOf(TrackerAutoLinker.Key(1, 1), TrackerAutoLinker.Key(2, 1)), latest.reviewKeys)
        coVerify(exactly = 1) { add.bind(tracker, any(), any(), recipientIds = setOf(1L, 2L), expectedRevision = any()) }
        coVerify(exactly = 1) {
            add.bind(tracker, any(), any(), recipientIds = match { it.size == 1 }, expectedRevision = any())
        }
    }

    @Test
    fun chapterReadFailureBeforeDispatchClearsMarkerAndAllowsRetry() = runBlocking {
        val key = TrackerAutoLinker.Key(1, 1)
        coEvery { tracker.search(any()) } returns listOf(result("Title 1", 17))
        coEvery { add.bind(tracker, any(), 1L, recipientIds = setOf(1L), expectedRevision = 10L) } throws
            java.io.IOException(java.io.IOException(TrackerBindNotStartedException(IllegalStateException("chapter read failed"))))
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(setOf(key), latest.failures)
        assertEquals(0, latest.needsReview)
        assertTrue(newJournal().pending(setOf(key)).isEmpty())

        coEvery { add.bind(tracker, any(), 1L, recipientIds = setOf(1L), expectedRevision = 10L) } returns
            TrackerRegistrationResult.Linked
        TrackerAutoLinker.linkAll(listOf(1), linker(), retry = true)
        assertEquals(1, latest.linked)
        assertEquals(0, latest.failed)
        coVerify(exactly = 2) { add.bind(tracker, any(), 1L, recipientIds = setOf(1L), expectedRevision = 10L) }
    }

    @Test
    fun accountSwitchInsideWriterClearsMarkerButRejectsRetryOnNewRevision() = runBlocking {
        val key = TrackerAutoLinker.Key(1, 1)
        revision = 73L
        coEvery { tracker.search(any()) } returns listOf(result("Title 1", 17))
        coEvery { add.bind(tracker, any(), 1L, recipientIds = any(), expectedRevision = 73L) } answers {
            revision++
            throw TrackerBindNotStartedException(IllegalStateException("account changed"))
        }
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(setOf(key), latest.failures)
        assertTrue(latest.reviewKeys.isEmpty())
        assertTrue(newJournal().pending(setOf(key)).isEmpty())
        assertFalse(latest.matches(listOf(1), services))
        TrackerAutoLinker.linkAll(listOf(1), linker(), retry = true)
        coVerify(exactly = 1) { add.bind(any(), any(), any(), recipientIds = any(), expectedRevision = any()) }
        coVerify(exactly = 1) { tracker.search(any()) }
    }

    @Test
    fun interruptionInsideBindLeavesDurableProtectionEvenWhenTheNextLinkReadFails() = runBlocking {
        val key = TrackerAutoLinker.Key(1, 1)
        coEvery { tracker.search(any()) } returns listOf(result("Title 1", 17))
        coEvery { add.bind(any(), any(), any(), recipientIds = any(), expectedRevision = any()) } answers {
            assertEquals(setOf(key), newJournal().pending(setOf(key)))
            throw java.io.IOException("response lost")
        }
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(setOf(key), latest.reviewKeys)
        TrackerAutoLinker.resetForTest()
        coEvery { tracks.getTracksByMangaIds(any()) } throws IllegalStateException()
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(setOf(key), latest.reviewKeys)
        assertEquals(0, latest.failed)
        coEvery { tracks.getTracksByMangaIds(any()) } returns emptyList()
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(setOf(key), latest.reviewKeys)
        coVerify(exactly = 1) { add.bind(any(), any(), any(), recipientIds = any(), expectedRevision = any()) }
    }

    @Test
    fun unavailableJournalPreventsDispatchAndSuccessfulRetryClearsReservation() = runBlocking {
        val path = File(device, "tracker-auto-link")
        assertTrue(path.createNewFile())
        coEvery { tracker.search(any()) } returns listOf(result("Title 1", 17))
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(1, latest.failed)
        verifyNoWrites()
        assertTrue(path.delete())
        TrackerAutoLinker.linkAll(listOf(1), linker(), retry = true)
        assertEquals(1, latest.linked)
        assertTrue(newJournal().pending(setOf(TrackerAutoLinker.Key(1, 1))).isEmpty())
    }

    @Test
    fun concurrentStartsAreIgnoredAndOnlyTwoSearchesRunPerService() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var active = 0
        var peak = 0
        coEvery { tracker.search(any()) } coAnswers {
            active++
            peak = maxOf(peak, active)
            if (active == 2) entered.complete(Unit)
            release.await()
            active--
            emptyList()
        }
        val job = launch { TrackerAutoLinker.linkAll(listOf(1, 2, 3), linker()) }
        try {
            withTimeout(2_000) { entered.await() }
            TrackerAutoLinker.start(listOf(4), linker())
            assertTrue(latest.matches(listOf(1, 2, 3), services))
        } finally {
            release.complete(Unit)
        }
        job.join()
        assertEquals(2, peak)
        assertEquals(3, latest.done)
        coVerify(exactly = 3) { tracker.search(any()) }
    }

    private fun paged(vararg results: TrackSearch): suspend () -> List<TrackSearch> = {
        checkNotNull(currentCoroutineContext()[AutomaticTrackerSearch]).hasMoreResults = true
        results.toList()
    }

    @Test
    fun oneExactTitleMatchAmongUnrelatedResultsLinks() = runBlocking {
        val exact = result("Title 1", 7)
        coEvery { tracker.search("Title 1") } returns listOf(result("Title 10", 5), exact, result("Unrelated", 8))
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(1, latest.linked)
        assertEquals(0, latest.notFound + latest.needsChoice)
        coVerify(exactly = 1) { add.bind(tracker, exact, 1L, recipientIds = setOf(1L), expectedRevision = revision) }
        val names = listOf("Solo Farming in the Tower")
        val responses = listOf(listOf(result("Solo Farming", 1), result("Solo Farming in the Tower", 2), result("Tower", 3)))
        assertEquals(TrackerMatchPolicy.Verdict.Match(responses[0][1]), TrackerMatchPolicy.decide(names, responses))
    }

    @Test
    fun pagedAliasSearchCannotVetoAVerifiedTitleMatch() = runBlocking {
        aliases = listOf("Group Alias")
        val exact = result("Title 1", 7)
        coEvery { tracker.search("Title 1") } returns listOf(exact, result("Another manga", 8))
        val broader = paged(result("Something else", 9), result("Different", 10))
        coEvery { tracker.search("Group Alias") } coAnswers { broader() }
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(1, latest.linked)
        coVerify(exactly = 1) { add.bind(tracker, exact, 1L, recipientIds = setOf(1L), expectedRevision = revision) }

        // A lone unrelated result from a complete alias search can't veto it either
        val names = listOf("Title 1", "Group Alias")
        val complete = listOf(listOf(exact), listOf(result("Something else", 9)))
        assertEquals(7L, TrackerMatchPolicy.confidentMatch(names, complete)?.remote_id)
        // Concrete evidence still wins: a result named like the manga's group, even on a later page, points elsewhere
        val conflict = listOf(listOf(exact), listOf(result("Group Alias", 9)))
        assertEquals(TrackerMatchPolicy.Verdict.NeedsChoice, TrackerMatchPolicy.decide(names, conflict, complete = listOf(true, false)))
        val renamed = listOf(listOf(exact), listOf(result("Other", 9).apply { alternativeTitles = listOf("Title 1") }))
        assertEquals(TrackerMatchPolicy.Verdict.NeedsChoice, TrackerMatchPolicy.decide(names, renamed, complete = listOf(true, false)))
    }

    @Test
    fun pagedAliasSearchInAnAutomaticGroupKeepsTheVerifiedTitleMatch() = runBlocking {
        val group = JoinedGroup()
        coEvery { tracker.search("Original Title") } returns listOf(result("Original Title", 17), result("Original Title Returns", 40))
        val broader = paged(result("Unrelated", 41))
        coEvery { tracker.search("Current Alias") } coAnswers { broader() }
        coEvery { add.bind(tracker, any(), 1L, recipientIds = setOf(1L, 2L, 3L), expectedRevision = revision) } coAnswers {
            val hit = secondArg<TrackSearch>()
            val progress = checkNotNull(currentCoroutineContext()[BatchProgressScope])
            check(progress.persistGroup(group.saved.copy(mangaId = 1L, remoteId = hit.remote_id)))
            TrackerRegistrationResult.Linked
        }
        group.run()
        assertEquals(setOf(1L, 2L, 3L), group.rows.map { it.mangaId }.toSet())
        assertTrue(group.rows.all { it.remoteId == 17L })
        coVerify(exactly = 1) { add.bind(tracker, any(), any(), recipientIds = any(), expectedRevision = any()) }
    }

    @Test
    fun duplicateExactMatchesLeaveTheChoiceToTheReader() = runBlocking {
        coEvery { tracker.search("Title 1") } returns listOf(result("Title 1", 7), result("Unrelated", 8), result("TITLE 1!", 9))
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(1, latest.needsChoice)
        assertEquals(setOf(TrackerAutoLinker.Key(1, 1)), latest.choiceKeys)
        assertEquals(0, latest.notFound + latest.failed + latest.linked)
        verifyNoWrites()
        // A remembered choice is reported as a choice again, not as a search that found nothing
        TrackerAutoLinker.linkSaved(LocalLinkRequest(1, "work", null, mapOf(1L to revision)), linker(), { true }, { true })
        coVerify(exactly = 1) { tracker.search("Title 1") }
        val alias = listOf(listOf(result("Long Title", 7)), listOf(result("Long Title", 9)))
        assertEquals(
            TrackerMatchPolicy.Verdict.NeedsChoice,
            TrackerMatchPolicy.decide(listOf("Long Title", "Group Alias"), alias),
        )
        verifyNoWrites()
    }

    @Test
    fun incompleteTitleSearchAsksTheReaderAndStaysDistinctFromMissesAndErrors() = runBlocking {
        aliases = listOf("Group Alias")
        val truncated = paged(result("Title 1", 7))
        coEvery { tracker.search("Title 1") } coAnswers { truncated() }
        coEvery { tracker.search("Title 2") } returns listOf(result("Unrelated", 20), result("Different", 21))
        coEvery { tracker.search("Title 3") } throws java.io.IOException("offline")
        coEvery { tracker.search("Group Alias") } returns emptyList()
        TrackerAutoLinker.linkAll(listOf(1, 2, 3), linker())
        assertEquals(1, latest.needsChoice)
        assertEquals(setOf(TrackerAutoLinker.Key(1, 1)), latest.choiceKeys)
        assertEquals(1, latest.notFound)
        assertEquals(1, latest.failed)
        assertEquals(setOf(TrackerAutoLinker.Key(3, 1)), latest.failures)
        // The other names can't prove the title search had no second entry, and nothing is cached
        assertEquals(setOf(TrackerAutoLinker.Key(2, 1)), TrackerAutoLinker.tried.value)
        TrackerAutoLinker.linkSaved(LocalLinkRequest(1, "work", null, mapOf(1L to revision)), linker(), { true }, { true })
        coVerify(exactly = 2) { tracker.search("Title 1") }
        // Only Title 2's complete search went on to the other name
        coVerify(exactly = 1) { tracker.search("Group Alias") }
        verifyNoWrites()
        assertEquals(
            TrackerMatchPolicy.Verdict.NeedsChoice,
            TrackerMatchPolicy.decide(listOf("Title 1"), listOf(listOf(result("Title 1", 7))), complete = listOf(false)),
        )
        val unrelated = listOf(result("Other", 7), result("Different", 8))
        assertEquals(TrackerMatchPolicy.Verdict.NoMatch, TrackerMatchPolicy.decide(listOf("Title 1"), listOf(unrelated)))
    }

    @Test
    fun confirmedGroupLinkIsReusedBeforeAnySearch() = runBlocking {
        coEvery { reuse.tryReuse(1L, tracker, any()) } returns ReuseConfirmedGroupTrackerLink.Decision.LINKED
        coEvery { tracker.search(any()) } returns listOf(result("Title 1", 7), result("Title 1", 8))
        TrackerAutoLinker.linkAll(listOf(1), linker())
        assertEquals(1, latest.linked)
        assertEquals(0, latest.needsChoice)
        coVerify(exactly = 0) { tracker.search(any()) }
        verifyNoWrites()

        val group = JoinedGroup()
        group.rows += group.saved
        coEvery { tracker.search("Original Title") } returns listOf(result("Original Title", 99))
        group.run()
        coVerify(exactly = 0) { tracker.search("Original Title") }
        verifyNoWrites()
        assertTrue(group.rows.all { it.remoteId == 17L })
        assertEquals(setOf(1L, 2L, 3L), group.rows.map { it.mangaId }.toSet())
    }

    @Test
    fun onlyTheWholeOwnTitleWithCompleteCorroborationIsVerified() {
        val unrelated = listOf(result("Unrelated", 8))
        val names = listOf("Group Alias", "Second Name")
        val responses = listOf(listOf(result("Group Alias", 7)), unrelated)
        // An alias promoted because the own title had no letters or digits can't verify itself
        assertEquals(TrackerMatchPolicy.Verdict.NeedsChoice, TrackerMatchPolicy.decide(names, responses, ownTitle = "!!!"))
        assertEquals(7L, TrackerMatchPolicy.confidentMatch(listOf("Group Alias"), listOf(responses[0])).let { it?.remote_id })
        // A shortened query never searched for the whole title
        val long = "A Very Long Title ".repeat(4).trim()
        val shortened = listOf(long.take(64), "Second Name")
        assertEquals(
            TrackerMatchPolicy.Verdict.NeedsChoice,
            TrackerMatchPolicy.decide(listOf(long, "Second Name"), listOf(listOf(result(long, 7)), unrelated), shortened),
        )
        // A partial page can't supply a short title's second vote
        val short = listOf("Again", "Second Edition")
        val votes = listOf(listOf(result("Again", 7)), listOf(result("Again", 7)))
        assertEquals(TrackerMatchPolicy.Verdict.NeedsChoice, TrackerMatchPolicy.decide(short, votes, complete = listOf(true, false)))
        assertEquals(TrackerMatchPolicy.Verdict.Match(votes[0][0]), TrackerMatchPolicy.decide(short, votes))
    }

    @Test
    fun choicesSurviveRetryAreReportedAgainAndClearWhenTheReaderPicks() = runBlocking {
        coEvery { tracker.search("Title 1") } returns listOf(result("Title 1", 7), result("Title 1", 8))
        coEvery { tracker.search("Title 2") } throws java.io.IOException("offline")
        val linker = linker()
        TrackerAutoLinker.linkAll(listOf(1, 2), linker)
        assertEquals(1, latest.needsChoice)
        assertEquals(1, latest.failed)

        coEvery { tracker.search("Title 2") } returns listOf(result("Title 2", 20))
        TrackerAutoLinker.linkAll(listOf(1, 2), linker, retry = true)
        assertEquals(1, latest.linked)
        assertEquals(setOf(TrackerAutoLinker.Key(1, 1)), latest.choiceKeys)
        assertEquals(1, latest.needsChoice)
        assertEquals(2, latest.total)
        assertEquals(2, latest.done)

        TrackerAutoLinker.linkAll(listOf(1), linker)
        assertEquals(setOf(TrackerAutoLinker.Key(1, 1)), latest.choiceKeys)
        assertEquals(1, latest.total)
        coVerify(exactly = 1) { tracker.search("Title 1") }

        val picked = Track(9, 1, 1, 8, 31, "Title 1", 0.0, 10, 1, 0.0, "https://example.test/8", 0, 0, false)
        TrackerAutoLinker.reconcileSaved(latest, listOf(picked), linker)
        assertEquals(0, latest.needsChoice)
        assertTrue(latest.choiceKeys.isEmpty())
        assertEquals(1, latest.linked)
    }
}
