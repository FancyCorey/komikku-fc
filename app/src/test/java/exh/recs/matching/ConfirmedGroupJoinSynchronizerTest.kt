package exh.recs.matching

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.ShareTrackerBindingWithLinkedVersions
import eu.kanade.domain.track.interactor.SyncLocalTrackingFromExternal
import eu.kanade.tachiyomi.ui.manga.track.StartLocalTracking
import exh.util.CrossSourceIdentityUndoJournal
import exh.util.CrossSourceIdentityUndoService
import exh.util.FakePreferenceStore
import exh.util.FakeTasteRepository
import exh.util.GroupUndoResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.ReplaceCrossSourceIdentityDecisions
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import java.io.File

/**
 * v0.8.25: adding titles to a link group from the group manager or the rated list used to save the link and stop, so the new
 * titles never got the group's confirmation, tracking, rating or tracker entry.
 */
class ConfirmedGroupJoinSynchronizerTest {

    private val existing = manga(1, "/existing")
    private val added = manga(2, "/added")
    private val addedToo = manga(3, "/added-too")
    private val rows = listOf(link(existing), link(added), link(addedToo))

    private val links = mockk<GetCrossSourceMangaLinks>()
    private val getManga = mockk<GetManga>()
    private val getTracks = mockk<GetTracks>()
    private val identity = mockk<CrossSourceIdentityDecisionController>()
    private val tracking = mockk<ConfirmedGroupLocalTrackingPropagator>()
    private val rating = mockk<ConfirmedGroupTasteRatingActions>(relaxed = true)
    private val share = mockk<ShareTrackerBindingWithLinkedVersions>(relaxed = true)
    private val expected = rows.map { it.recordKey() }.toSet()
    private var replays = 0
    private val trackedReplays = mutableListOf<List<Manga>>()
    private val order = mutableListOf<String>()

    private fun synchronizer(identityController: CrossSourceIdentityDecisionController = identity) = ConfirmedGroupJoinSynchronizer(
        links,
        getManga,
        getTracks,
        identityController,
        tracking,
        rating,
        share,
        SourcePreferences(FakePreferenceStore()),
        progressReplay = {
            order += "replay"
            replays++
        },
        chapterCount = { if (it.id == added.id) 0 else 5 },
        fetchChapters = { order += "fetch ${it.id}" },
        backgroundScope = CoroutineScope(Dispatchers.Unconfined),
        matcherProgressReplay = { _, current -> current() },
        trackedProgressReplay = { manga, current ->
            current().also { valid -> if (valid) trackedReplays.add(manga) }
        },
        guardedProgressReplay = { _, current ->
            if (current()) {
                order += "replay"
                replays++
                true
            } else {
                false
            }
        },
    )

    @Test
    fun retrySkipsCompletedConfirmationRatingAndReplay() = runTest {
        stub()
        coEvery { tracking.propagateIfAnyTracked(any(), any(), any(), any()) } throws IllegalStateException("storage")
        val model = synchronizer()
        val progress = ConfirmedGroupJoinSynchronizer.JoinProgress()
        val receiver = added.source to added.url
        assertFalse(model.resumeJoin("g", receiver, "entry", progress) { true }.sharingComplete)

        coEvery { tracking.propagateIfAnyTracked(any(), any(), any(), any()) } returns true
        assertTrue(model.resumeJoin("g", receiver, "entry", progress) { true }.sharingComplete)

        coVerify(exactly = 1) { identity.confirmUnlessRejected(any()) }
        coVerify(exactly = 1) { rating.applyGroupRatingToJoinedMember(rows, added) }
        assertEquals(2, replays)
    }

    @Test
    fun `confirmed local join shares without creating identity decisions or fetching chapters`() = runTest {
        stub()
        coEvery { identity.hasRejectedPair(any()) } returns false
        coEvery { identity.selectionCovers(rows, listOf(added.recordKey())) } returns true
        coEvery { tracking.propagateIfAnyTracked(any(), any(), any(), any()) } returns true

        val outcome = synchronizer().resumeConfirmedLocalJoin(
            "g",
            added.source to added.url,
            ConfirmedGroupJoinSynchronizer.JoinProgress(),
        ) { true }

        assertTrue(outcome.sharingComplete)
        coVerify(exactly = 0) { identity.confirmUnlessRejected(any()) }
        coVerify(exactly = 1) { rating.applyGroupRatingToJoinedMember(rows, added) }
        assertEquals(listOf("replay"), order)
    }

    @Test
    fun retryOfTrackedVersionsRequiresTrackingAndSkipsAlreadyCompletedSharingSteps() = runTest {
        stub()
        val model = synchronizer()
        val members = rows.map { it.source to it.url }
        val progress = ConfirmedGroupJoinSynchronizer.JoinProgress()
        coEvery { identity.hasRejectedPair(any()) } returns false
        coEvery { tracking.propagateIfAnyTracked(any(), any(), any(), any()) } returnsMany listOf(false, true)
        assertFalse(model.resumeTrackedVersions("g", members, progress) { true }.sharingComplete)
        assertTrue(model.resumeTrackedVersions("g", members, progress) { true }.sharingComplete)
        coVerify(exactly = 2) { tracking.propagateIfAnyTracked(any(), any(), any(), any()) }
        coVerify(exactly = 0) { identity.confirmUnlessRejected(any()) }
        coVerify(exactly = 1) { rating.applyGroupRatingToJoinedMember(rows, added) }
    }

    @Test
    fun savedTrackingRetrySharesOnlyConfirmedEditionsInAMixedLegacyGroup() = runTest {
        stub()
        val a = existing
        val b = added
        val c = addedToo
        val captured = listOf(a, b)
        val capturedLinks = captured.map(::link)
        // C first would be the donor if sharing considered the whole stored group.
        coEvery { links.awaitByGroupId("g") } returns listOf(link(c)) + capturedLinks
        coEvery { links.awaitBySourceUrl(a.source, a.url) } returns link(a)
        val decisions = FakeTasteRepository()
        val ab = CrossSourceIdentityDecisionPolicy.userDecision(
            CrossSourceIdentityDecisionPolicy.canonicalPair(link(a).recordKey(), link(b).recordKey()),
            CrossSourceIdentityDecisionValue.USER_CONFIRMED,
            null,
            1L,
        )
        decisions.upsertCrossSourceIdentityDecisions(listOf(ab))
        val reader = GetCrossSourceIdentityDecisions(decisions)
        val controller = CrossSourceIdentityDecisionController(reader, ReplaceCrossSourceIdentityDecisions(decisions))
        val targets = ConfirmedMangaGroupTargets(links, getManga, CrossSourceIdentityAuthorizationResolver(reader))
        val sharing = synchronizer(controller)
        val repo = mockk<LocalTrackerRepository> {
            coEvery { isLocalTrackingExcluded(any(), any()) } returns false
        }
        val track = mockk<Track>()
        coEvery { getTracks.await(a.id) } returns listOf(track)
        val sync = mockk<SyncLocalTrackingFromExternal>()
        coEvery { sync.synchronizeForCapturedVersions(captured, any()) } coAnswers { arg<suspend () -> Boolean>(1)() }
        val start = StartLocalTracking(
            localTrackerRepository = repo,
            sourcePreferences = SourcePreferences(FakePreferenceStore()).apply {
                confirmedTrackedVersionLocalTrackingPropagationEnabled().set(true)
            },
            confirmedMangaGroupTargets = targets,
            confirmedGroupLocalTrackingPropagator = tracking,
            getHistory = mockk(),
            getChaptersByMangaId = mockk(),
            getTracks = getTracks,
            trackerManager = mockk(),
            sourceManager = mockk(),
            syncLocalTrackingFromExternal = sync,
            links = lazy { links },
            groupSync = lazy { sharing },
            autoLinkExternalEnabled = { false },
        )
        val pending = StartLocalTracking.PendingStart(LocalTrackedWorkStatus.READING)
        pending.targets = captured.map { it.source to it.url }.toSet()
        pending.importsComplete = true
        for (edition in captured) {
            pending.savedSources[edition.source to edition.url] = "work"
            coEvery { repo.getWorkIdBySourceUrl(edition.source, edition.url) } returns "work"
        }
        coEvery { tracking.propagateIfAnyTracked(captured, any(), false, any()) } returnsMany listOf(false, true)

        val incomplete = runCatching { start.resumeStart(a, pending) }.exceptionOrNull()
        assertEquals("Tracked versions sharing is incomplete", incomplete?.message)
        assertEquals(listOf(ab), decisions.getAllCrossSourceIdentityDecisions())
        assertTrue(start.resumeStart(a, pending))
        assertEquals(listOf(ab), decisions.getAllCrossSourceIdentityDecisions())
        assertEquals(captured.toSet(), targets.await(a).toSet())
        coVerify(exactly = 2) { tracking.propagateIfAnyTracked(captured, any(), false, any()) }
        coVerify(exactly = 0) { share.shareForGroupSetup(track, any()) }
        coVerify(exactly = 1) { rating.applyGroupRatingToJoinedMember(capturedLinks, a) }
        coVerify(exactly = 1) { rating.applyGroupRatingToJoinedMember(capturedLinks, b) }
        coVerify(exactly = 0) { rating.applyGroupRatingToJoinedMember(any(), c) }
        coVerify(exactly = 0) { getManga.await(c.url, c.source) }
        coVerify(exactly = 0) { getTracks.await(c.id) }
        assertTrue(trackedReplays.isNotEmpty() && trackedReplays.all { it == captured })
        assertFalse("fetch ${c.id}" in order)

        // A genuine change to the same live identity store still invalidates the saved selection.
        assertTrue(decisions.replaceCrossSourceIdentityDecision(ab, null))
        assertFalse(start.resumeStart(a, pending))
        coVerify(exactly = 2) { tracking.propagateIfAnyTracked(any(), any(), any(), any()) }
    }

    @Test
    fun retryStopsWhenMembershipChangesDuringSharing() = runTest {
        stub()
        var current = true
        coEvery { tracking.propagateIfAnyTracked(any(), any(), any(), any()) } answers {
            current = false
            true
        }
        val outcome = synchronizer().resumeJoin(
            "g",
            added.source to added.url,
            "entry",
            ConfirmedGroupJoinSynchronizer.JoinProgress(),
        ) { current }
        assertTrue(outcome.membershipChanged)
        coVerify(exactly = 0) { rating.applyGroupRatingToJoinedMember(any(), any()) }
        assertEquals(0, replays)
    }

    @Test
    fun `undo sharing retries the unfinished step without confirming identities or fetching chapters`() = runTest {
        stub()
        coEvery { identity.hasRejectedPair(any()) } returns false
        coEvery { identity.selectionCovers(rows, any()) } returns true
        coEvery { tracking.propagateIfAnyTracked(any(), any(), any(), any()) } throws IllegalStateException("storage")
        val model = synchronizer()
        val progress = ConfirmedGroupJoinSynchronizer.JoinProgress()
        val members = rows.map { it.source to it.url }

        assertFalse(model.resumeUndo("g", members, progress) { true }.sharingComplete)
        coEvery { tracking.propagateIfAnyTracked(any(), any(), any(), any()) } returns true
        assertTrue(model.resumeUndo("g", members, progress) { true }.sharingComplete)

        coVerify(exactly = 2) { tracking.propagateIfAnyTracked(any(), any(), any(), any()) }
        coVerify(exactly = 1) { rating.applyGroupRatingToJoinedMember(rows, added) }
        coVerify(exactly = 0) { identity.confirmUnlessRejected(any()) }
        assertEquals(listOf("replay"), order)
    }

    @Test
    fun `undo sharing retry stops if a user has since rejected an identity`() = runTest {
        stub()
        coEvery { identity.hasRejectedPair(any()) } returns false
        coEvery { identity.selectionCovers(rows, any()) } returns true
        coEvery { tracking.propagateIfAnyTracked(any(), any(), any(), any()) } throws IllegalStateException("storage")
        val model = synchronizer()
        val progress = ConfirmedGroupJoinSynchronizer.JoinProgress()
        val members = rows.map { it.source to it.url }

        assertFalse(model.resumeUndo("g", members, progress) { true }.sharingComplete)
        coEvery { identity.hasRejectedPair(any()) } returns true
        assertTrue(model.resumeUndo("g", members, progress) { true }.membershipChanged)

        coVerify(exactly = 1) { tracking.propagateIfAnyTracked(any(), any(), any(), any()) }
        coVerify(exactly = 1) { rating.applyGroupRatingToJoinedMember(rows, added) }
        coVerify(exactly = 0) { identity.confirmUnlessRejected(any()) }
    }

    @Test
    fun `direct rejection and identity history Undo wait for a checked rating write`() = runTest {
        stub()
        val keys = rows.map { CrossSourceRecordKey(it.source, it.url) }
        val pair = CrossSourceIdentityDecisionPolicy.canonicalPair(keys[0], keys[1])
        val connections = keys.drop(1).map { CrossSourceIdentityDecisionPolicy.canonicalPair(keys.first(), it) }
        try {
            for (restoreRejectionFromHistory in listOf(false, true)) {
                val repository = FakeTasteRepository()
                val replacement = ReplaceCrossSourceIdentityDecisions(repository)
                var now = 100L
                val controller = CrossSourceIdentityDecisionController(GetCrossSourceIdentityDecisions(repository), replacement) { now++ }
                val clearId = if (restoreRejectionFromHistory) {
                    controller.mutate(pair, CrossSourceIdentityMutation.REJECT)
                    controller.mutate(pair, CrossSourceIdentityMutation.CLEAR)
                    CrossSourceIdentityUndoJournal.snapshot().first().id
                } else {
                    null
                }
                val authorized = if (clearId == null) {
                    connections
                } else {
                    connections.drop(1) +
                        CrossSourceIdentityDecisionPolicy.canonicalPair(keys[1], keys[2])
                }
                controller.mutateAll(authorized, CrossSourceIdentityMutation.CONFIRM)
                assertTrue(controller.selectionCovers(rows, keys.take(1)))

                val atRatingWrite = CompletableDeferred<Unit>()
                val resumeRating = CompletableDeferred<Unit>()
                coEvery { rating.applyGroupRatingToJoinedMember(rows, existing) } coAnswers {
                    atRatingWrite.complete(Unit)
                    resumeRating.await()
                    assertFalse(controller.hasRejectedPair(keys))
                }
                val sharing = async {
                    synchronizer(controller).resumeUndo(
                        "g",
                        rows.map { it.source to it.url },
                        ConfirmedGroupJoinSynchronizer.JoinProgress(),
                    ) { true }
                }
                atRatingWrite.await()
                val rejection = async(start = CoroutineStart.UNDISPATCHED) {
                    if (clearId == null) {
                        controller.mutate(pair, CrossSourceIdentityMutation.REJECT) == CrossSourceIdentityMutationResult.APPLIED
                    } else {
                        CrossSourceIdentityUndoService(replacement).undo(clearId) == GroupUndoResult.RESTORED
                    }
                }
                try {
                    assertFalse(rejection.isCompleted)
                    assertFalse(controller.hasRejectedPair(keys))
                } finally {
                    resumeRating.complete(Unit)
                }
                assertTrue(rejection.await())
                assertTrue(sharing.await().membershipChanged)
                assertTrue(controller.hasRejectedPair(keys))
            }
        } finally {
            CrossSourceIdentityUndoJournal.clear()
        }
        coVerify(exactly = 0) { getTracks.await(any<Long>()) }
        assertEquals(0, replays)
    }

    @Test
    fun `undo does not require sharing for a restored legacy group without confirmation`() = runTest {
        stub()
        coEvery { identity.hasRejectedPair(any()) } returns false
        coEvery { identity.selectionCovers(rows, any()) } returns false

        val result = synchronizer().resumeUndo(
            "g",
            rows.map { it.source to it.url },
            ConfirmedGroupJoinSynchronizer.JoinProgress(),
        ) { true }

        assertTrue(result.sharingComplete)
        coVerify(exactly = 0) { tracking.propagateIfAnyTracked(any(), any(), any(), any()) }
        coVerify(exactly = 0) { identity.confirmUnlessRejected(any()) }
    }

    private fun stub() {
        coEvery { links.awaitByGroupId("g") } returns rows
        listOf(existing, added, addedToo).forEach { coEvery { getManga.await(it.url, it.source) } returns it }
        coEvery { identity.confirmUnlessRejected(any()) } returns CrossSourceIdentityConfirmOutcome(CrossSourceIdentityMutationResult.APPLIED)
        coEvery { tracking.propagateIfAnyTracked(any(), any(), any()) } returns true
        coEvery { getTracks.await(existing.id) } returns emptyList()
    }

    @Test
    fun `matcher sharing refuses a newly visible disconnected member without creating any confirmations`() = runTest {
        stub()
        coEvery { identity.hasRejectedPair(any()) } returns false
        coEvery { identity.selectionCovers(rows, listOf(added.recordKey())) } returns false

        val result = synchronizer().shareConfirmedSelection("g", listOf(added.source to added.url), expected)
        assertFalse(result.sharingComplete)
        coVerify(exactly = 0) { identity.confirmUnlessRejected(any()) }
        coVerify(exactly = 0) { tracking.propagateIfAnyTracked(any(), any(), any(), any()) }
        assertEquals(0, replays)
    }

    @Test
    fun `matcher shares already confirmed versions without writing all pair decisions`() = runTest {
        stub()
        coEvery { identity.hasRejectedPair(any()) } returns false
        coEvery { identity.selectionCovers(rows, listOf(added.recordKey())) } returns true
        coEvery { tracking.propagateIfAnyTracked(any(), any(), false, any()) } returns true
        assertTrue(synchronizer().shareConfirmedSelection("g", listOf(added.source to added.url), expected).sharingComplete)
        coVerify(exactly = 0) { identity.confirmUnlessRejected(any()) }
        coVerifyOrder {
            tracking.propagateIfAnyTracked(listOf(existing, added, addedToo), true, false, any())
            rating.applyGroupRatingToJoinedMember(rows, added)
        }
        coVerify(exactly = 1) { tracking.propagateIfAnyTracked(any(), any(), any(), any()) }
    }

    // KMK v0.9.0: tablet report "Sharing did not finish" when the unselected member was only a saved link
    @Test
    fun `matcher sharing finishes when an unselected member has no manga on this device`() = runTest {
        stub()
        coEvery { getManga.await(existing.url, existing.source) } returns null
        coEvery { getTracks.await(addedToo.id) } returns emptyList()
        coEvery { identity.hasRejectedPair(any()) } returns false
        coEvery { identity.selectionCovers(rows, listOf(added.recordKey())) } returns true
        coEvery { tracking.propagateIfAnyTracked(any(), any(), false, any()) } returns true

        val result = synchronizer().shareConfirmedSelection("g", listOf(added.source to added.url), expected)

        assertTrue(result.sharingComplete)
        assertFalse(result.membershipChanged)
        coVerify { getTracks.await(addedToo.id) }
        coVerify(exactly = 0) { getTracks.await(existing.id) }
    }

    // KMK v0.9.0
    @Test
    fun `matcher sharing skips saved versions the reader left unconfirmed`() = runTest {
        stub()
        val shared = rows.filterNot { it.recordKey() == addedToo.recordKey() }
        val propagated = mutableListOf<List<Manga>>()
        coEvery { identity.hasRejectedPair(shared.map { it.recordKey() }) } returns false
        coEvery { identity.selectionCovers(shared, listOf(added.recordKey())) } returns true
        coEvery { tracking.propagateIfAnyTracked(capture(propagated), any(), false, any()) } returns true

        val result = synchronizer().shareConfirmedSelection(
            "g",
            listOf(added.source to added.url),
            expected,
            leftOut = setOf(addedToo.recordKey()),
        )

        assertTrue(result.sharingComplete)
        assertEquals(listOf(existing, added), propagated.single())
        coVerify { rating.applyGroupRatingToJoinedMember(shared, added) }
        coVerify(exactly = 0) { identity.selectionCovers(rows, any()) }
        coVerify(exactly = 0) { identity.confirmUnlessRejected(any()) }
    }

    @Test
    fun `matcher reports a binding failure and retry refuses later membership changes`() = runTest {
        stub()
        coEvery { identity.hasRejectedPair(any()) } returns false
        coEvery { identity.selectionCovers(rows, listOf(added.recordKey())) } returns true
        coEvery { tracking.propagateIfAnyTracked(any(), any(), false, any()) } returns true
        val track = mockk<Track>()
        coEvery { getTracks.await(existing.id) } returns listOf(track)
        coEvery { share.shareForGroupSetup(track) } throws IllegalStateException("binding storage")
        val model = synchronizer()
        val receivers = listOf(added.source to added.url)

        val partial = model.shareConfirmedSelection("g", receivers, expected)
        assertFalse(partial.sharingComplete)
        assertFalse(partial.membershipChanged)

        // The user moved the receiving version away before pressing Retry.
        coEvery { links.awaitByGroupId("g") } returns rows.filterNot { it.recordKey() == added.recordKey() }
        val stale = model.shareConfirmedSelection("g", receivers, expected)
        assertTrue(stale.membershipChanged)
        assertFalse(stale.sharingComplete)
        coVerify(exactly = 1) { share.shareForGroupSetup(track) }

        // The same binding failure is recoverable when the approved membership is still current.
        coEvery { links.awaitByGroupId("g") } returns rows
        coEvery { share.shareForGroupSetup(track) } returns Unit
        assertTrue(model.shareConfirmedSelection("g", receivers, expected).sharingComplete)
        coVerify(exactly = 2) { share.shareForGroupSetup(track) }
        coVerify(exactly = 0) { share.await(any()) }
        coVerify(exactly = 2) { rating.applyGroupRatingToJoinedMember(rows, added) }
        coVerify(exactly = 0) { identity.confirmUnlessRejected(any()) }
    }

    @Test
    fun `new members are confirmed against an existing member, then tracked, then rated`() = runTest {
        stub()
        val ok = synchronizer().onMembersJoined("g", listOf(added.source to added.url, addedToo.source to addedToo.url))
        assertTrue(ok)
        val confirmedPairs = listOf(
            CrossSourceIdentityDecisionPolicy.canonicalPair(existing.recordKey(), added.recordKey()),
            CrossSourceIdentityDecisionPolicy.canonicalPair(existing.recordKey(), addedToo.recordKey()),
            CrossSourceIdentityDecisionPolicy.canonicalPair(added.recordKey(), addedToo.recordKey()),
        )
        coVerifyOrder {
            identity.confirmUnlessRejected(confirmedPairs)
            tracking.propagateIfAnyTracked(listOf(existing, added, addedToo), true, consolidateExistingWorks = true)
            rating.applyGroupRatingToJoinedMember(rows, added)
            rating.applyGroupRatingToJoinedMember(rows, addedToo)
        }
        coVerify(exactly = 1) { tracking.propagateIfAnyTracked(any(), any(), any()) }
        coVerify(exactly = 0) { rating.applyGroupRatingToJoinedMember(any(), existing) }
        assertEquals(2, replays, "progress is replayed at once, and again after a version's chapters have loaded")
        assertEquals(listOf("replay", "fetch ${added.id}", "replay"), order, "the quick replay comes first; the slow chapter load comes after")
    }

    // KMK v0.8.25 -->
    @Test
    fun `a version the user marked Not the same manga is reported and gets nothing from the group`() = runTest {
        stub()
        val rejectedPair = tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy.canonicalPair(
            tachiyomi.domain.taste.model.CrossSourceRecordKey(existing.source, existing.url),
            tachiyomi.domain.taste.model.CrossSourceRecordKey(added.source, added.url),
        )
        coEvery { identity.confirmUnlessRejected(any()) } returns
            CrossSourceIdentityConfirmOutcome(CrossSourceIdentityMutationResult.APPLIED, rejected = listOf(rejectedPair))

        val outcome = synchronizer().join("g", listOf(added.source to added.url, addedToo.source to addedToo.url))

        assertEquals(listOf(rejectedPair), outcome.rejected)
        coVerify(exactly = 0) { rating.applyGroupRatingToJoinedMember(any(), added) }
        assertFalse(outcome.sharingComplete)
        coVerify(exactly = 0) { rating.applyGroupRatingToJoinedMember(any(), any()) }
        coVerify(exactly = 0) { tracking.propagateIfAnyTracked(any(), any(), any()) }
        assertEquals(0, replays)
    }
    // KMK <--

    @Test
    fun `the title the user is on receives the group rating when it is among the receivers`() = runTest {
        stub()
        synchronizer().onMembersJoined("g", listOf(existing.source to existing.url, added.source to added.url))
        coVerify { rating.applyGroupRatingToJoinedMember(rows, existing) }
        coVerify { rating.applyGroupRatingToJoinedMember(rows, added) }
    }

    @Test
    fun `the rating is applied before any chapter list is loaded`() = runTest {
        stub()
        val seen = mutableListOf<String>()
        io.mockk.coEvery { rating.applyGroupRatingToJoinedMember(any(), any()) } answers { seen += "rating" }
        ConfirmedGroupJoinSynchronizer(
            links, getManga, getTracks, identity, tracking, rating, share, SourcePreferences(FakePreferenceStore()),
            progressReplay = { seen += "replay" },
            chapterCount = { 0 },
            fetchChapters = { seen += "fetch" },
            backgroundScope = CoroutineScope(Dispatchers.Unconfined),
        ).onMembersJoined("g", listOf(added.source to added.url))
        assertEquals("rating", seen.first(), "the rating never waits for a network call")
        assertTrue(seen.indexOf("rating") < seen.indexOf("fetch"))
    }

    @Test
    fun `a failing step does not stop the later steps`() = runTest {
        stub()
        val members = listOf(existing, added, addedToo)
        coEvery { tracking.propagateIfAnyTracked(members, true, consolidateExistingWorks = true) } throws IllegalStateException("boom")
        val ok = synchronizer().onMembersJoined("g", listOf(added.source to added.url))
        assertFalse(ok)
        coVerifyOrder {
            tracking.propagateIfAnyTracked(members, true, consolidateExistingWorks = true)
            rating.applyGroupRatingToJoinedMember(rows, added)
        }
    }

    @Test
    fun `both screens that only write link rows call the synchronizer`() {
        val manager = File("src/main/java/exh/recs/links/LinkGroupManagementScreenModel.kt").readText()
        val rated = File("src/main/java/exh/recs/loved/LovedMangaScreenModel.kt").readText()
        // v0.8.25: the group manager uses join(), which also reports "Not the same manga" pairs and ties confirmations to the action
        assertTrue(manager.contains("joinSynchronizer.value.join(groupId, joined, actionId, preserveLocalTracking = preserveLocalTracking)"))
        listOf("ADD_MEMBER", "MOVE_MEMBER", "MERGE").forEach { assertTrue(manager.contains("actionType = GroupJournalActionType.$it")) }
        assertTrue(Regex("\\.joined\\(").findAll(manager).count() >= 4, "add, create, move and merge each sync")
        assertTrue(rated.contains("joinSynchronizer.value.shareRatedMerge("))
    }

    @Test
    fun `tracking other versions from the manga screen finishes with the same sync`() {
        val match = File("src/main/java/exh/recs/matching/CrossExtensionMatchScreenModel.kt").readText()
        // KMK v0.9.0: finishing a start of local tracking moved into StartLocalTracking
        val dialog = File("src/main/java/eu/kanade/tachiyomi/ui/manga/track/StartLocalTracking.kt").readText()
        assertTrue(match.contains("savedSharing?.let { if (!finishSharing(it)) return@launch }"))
        assertTrue(dialog.contains("if (targets.size > 1) syncTrackedVersions(manga, targets)"))
        assertTrue(dialog.contains("ConfirmedGroupJoinSynchronizer()"))
    }

    @Test
    fun `non-anchor rejection stops all sharing and includes the rejected pair in confirmation input`() = runTest {
        stub()
        val pair = tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy.canonicalPair(
            tachiyomi.domain.taste.model.CrossSourceRecordKey(added.source, added.url),
            tachiyomi.domain.taste.model.CrossSourceRecordKey(addedToo.source, addedToo.url),
        )
        coEvery { identity.confirmUnlessRejected(match { pair in it }) } returns
            CrossSourceIdentityConfirmOutcome(CrossSourceIdentityMutationResult.UNCHANGED, rejected = listOf(pair))
        val outcome = synchronizer().join("g", listOf(added.source to added.url))
        assertFalse(outcome.sharingComplete)
        assertEquals(listOf(pair), outcome.rejected)
        coVerify(exactly = 0) { tracking.propagateIfAnyTracked(any(), any(), any()) }
        coVerify(exactly = 0) { rating.applyGroupRatingToJoinedMember(any(), any()) }
        coVerify(exactly = 0) { getTracks.await(any<Long>()) }
        assertEquals(0, replays)
        assertTrue(order.isEmpty())
    }

    @Test
    fun `failed or conflicting confirmation never reaches sharing or chapter loading`() = runTest {
        stub()
        for (result in listOf(CrossSourceIdentityMutationResult.FAILED, CrossSourceIdentityMutationResult.CONFLICT)) {
            coEvery { identity.confirmUnlessRejected(any()) } returns CrossSourceIdentityConfirmOutcome(result)
            assertFalse(synchronizer().join("g", listOf(added.source to added.url)).sharingComplete)
        }
        coVerify(exactly = 0) { tracking.propagateIfAnyTracked(any(), any(), any()) }
        coVerify(exactly = 0) { rating.applyGroupRatingToJoinedMember(any(), any()) }
        coVerify(exactly = 0) { getTracks.await(any<Long>()) }
        assertEquals(0, replays)
        assertTrue(order.isEmpty())
    }

    private fun manga(source: Long, url: String) = Manga.create().copy(id = source, source = source, url = url, ogTitle = url)

    private fun link(manga: Manga) = CrossSourceMangaLink(manga.source, manga.url, "g", manga.url, 1L, 1L)
}
