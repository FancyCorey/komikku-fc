package exh.recs.links

import exh.util.GroupUndoJournal
import exh.util.GroupUndoResult
import exh.util.GroupUndoService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.RestoreCrossSourceGroupState
import tachiyomi.domain.taste.model.CrossSourceMangaLink

class LinkGroupManagementScreenModelTest {
    @BeforeEach fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        GroupUndoJournal.clear()
    }

    @AfterEach fun tearDown() {
        Dispatchers.resetMain()
        GroupUndoJournal.clear()
    }

    private fun link(group: String, source: Long, url: String) = CrossSourceMangaLink(source, url, group, "Title $url", 1L, 1L)

    private fun manga(source: Long, url: String) = Manga.create().copy(source = source, url = url, ogTitle = "Title $url", favorite = false)

    private data class Fixture(
        val model: LinkGroupManagementScreenModel,
        val links: MutableList<CrossSourceMangaLink>,
        val primaries: MutableList<tachiyomi.domain.taste.model.CrossSourceGroupPrimary>,
        val confirmations: exh.recs.matching.GroupJoinConfirmations,
        val setPrimary: tachiyomi.domain.taste.interactor.SetCrossSourceGroupPrimary,
        val tracker: tachiyomi.domain.tracker.repository.LocalTrackerRepository,
        val synchronizer: exh.recs.matching.ConfirmedGroupJoinSynchronizer,
    )

    private fun model(
        initialLinks: List<CrossSourceMangaLink>,
        restore: RestoreCrossSourceGroupState,
        initialPrimaries: List<tachiyomi.domain.taste.model.CrossSourceGroupPrimary> = emptyList(),
    ): Fixture {
        val links = initialLinks.toMutableList()
        val primaries = initialPrimaries.toMutableList()
        val linkReader = mockk<GetCrossSourceMangaLinks>()
        val primaryReader = mockk<GetCrossSourceGroupPrimary>()
        coEvery { linkReader.awaitAll() } answers { links.toList() }
        coEvery { linkReader.awaitBySourceUrl(any(), any()) } answers { links.firstOrNull { it.source == firstArg() && it.url == secondArg() } }
        coEvery { linkReader.awaitByGroupId(any()) } answers { links.filter { it.groupId == firstArg<String>() } }
        coEvery { primaryReader.awaitAll() } answers { primaries.toList() }
        coEvery { primaryReader.awaitByGroupId(any()) } answers { primaries.singleOrNull { it.groupId == firstArg<String>() } }
        val manga = mockk<MangaRepository>(relaxed = true)
        coEvery { manga.getMangaByUrlAndSourceId(any(), any()) } returns null
        coEvery { manga.getFavorites() } returns emptyList()
        val confirmations = mockk<exh.recs.matching.GroupJoinConfirmations>(relaxed = true)
        val setPrimary = mockk<tachiyomi.domain.taste.interactor.SetCrossSourceGroupPrimary>(relaxed = true)
        coEvery { confirmations.rejectedAmong(any(), any()) } returns emptyList()
        val tracker = mockk<tachiyomi.domain.tracker.repository.LocalTrackerRepository>(relaxed = true)
        coEvery { tracker.separateSources(any(), any()) } returns Unit
        val synchronizer = mockk<exh.recs.matching.ConfirmedGroupJoinSynchronizer>()
        coEvery { synchronizer.join(any(), any(), any()) } returns exh.recs.matching.ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
        coEvery { synchronizer.resumeUndo(any(), any(), any(), any()) } returns exh.recs.matching.ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
        val lifecycle = exh.recs.matching.GroupTrackingLifecycle(linkReader, primaryReader, lazy { synchronizer }, lazy { tracker }) { 42L }
        val sourceManager = object : SourceManager by mockk<SourceManager>() {
            override fun get(sourceKey: Long): eu.kanade.tachiyomi.source.Source? = null
        }
        val screen = LinkGroupManagementScreenModel(
            getCrossSourceMangaLinks = linkReader,
            mangaRepository = manga,
            sourceManager = sourceManager,
            getCrossSourceGroupPrimary = primaryReader,
            restoreCrossSourceGroupState = restore,
            groupUndoService = GroupUndoService(linkReader, primaryReader, restore, inTransaction = { it() }),
            groupConfirmations = lazy { confirmations },
            joinSynchronizer = lazy { synchronizer },
            trackingLifecycle = lazy { lifecycle },
            setCrossSourceGroupPrimary = lazy { setPrimary },
            sourcePreferences = lazy { eu.kanade.domain.source.service.SourcePreferences(exh.util.FakePreferenceStore()) },
        )
        return Fixture(screen, links, primaries, confirmations, setPrimary, tracker, synchronizer)
    }

    @Test
    fun `manual add refuses a destination removed after the picker snapshot`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val anchor = link("group", 1L, "anchor")
        val fixture = model(listOf(anchor), restore)
        val destination = LinkGroup("group", listOf(anchor))

        fixture.links.clear()
        var result: LinkGroupMutationResult? = null
        fixture.model.placeManualMember(manga(2L, "joiner"), null, destination) { result = it }
        advanceUntilIdle()

        assertTrue(result?.stale == true)
        coVerify(exactly = 0) { restore.await(any(), any(), any(), any()) }
    }

    @Test
    fun `manual move refuses a destination removed between planning and commit`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val member = link("from", 1L, "member")
        val anchor = link("to", 2L, "anchor")
        val fixture = model(listOf(member, anchor), restore)
        coEvery { fixture.confirmations.rejectedAmong(any(), any()) } coAnswers {
            fixture.links.remove(anchor)
            emptyList()
        }

        var result: LinkGroupMutationResult? = null
        fixture.model.placeManualMember(
            manga(member.source, member.url),
            LinkGroup("from", listOf(member)),
            LinkGroup("to", listOf(anchor)),
        ) { result = it }
        advanceUntilIdle()

        assertTrue(result?.stale == true)
        assertEquals(listOf(member), fixture.links)
        assertTrue(GroupUndoJournal.snapshot().isEmpty())
        coVerify(exactly = 0) { fixture.tracker.separateSources(any(), any()) }
        coVerify(exactly = 0) { restore.await(any(), any(), any(), any()) }
    }

    @Test
    fun `manual retry reuses the exact member original action and checkpoints`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val anchor = link("group", 1L, "anchor")
        val fixture = model(listOf(anchor), restore)
        persistGroupChanges(restore, fixture)
        val joiner = 2L to "joiner"
        var initialAction: String? = null
        var initialProgress: exh.recs.matching.ConfirmedGroupJoinSynchronizer.JoinProgress? = null
        coEvery { fixture.synchronizer.resumeJoin(eq("group"), eq(joiner), any(), any(), any()) } coAnswers {
            val action = arg<String>(2)
            val progress = arg<exh.recs.matching.ConfirmedGroupJoinSynchronizer.JoinProgress>(3)
            if (initialAction == null) {
                initialAction = action
                initialProgress = progress
                exh.recs.matching.ConfirmedGroupJoinSynchronizer.JoinOutcome(false)
            } else {
                assertEquals(initialAction, action)
                assertTrue(initialProgress === progress)
                exh.recs.matching.ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
            }
        }

        var result: LinkGroupMutationResult? = null
        fixture.model.placeManualMember(manga(joiner.first, joiner.second), null, LinkGroup("group", listOf(anchor))) { result = it }
        advanceUntilIdle()
        val saved = requireNotNull(result?.memberSetup)
        assertEquals(initialAction, result?.undoEntryId)
        assertEquals(LinkGroupSharing.INCOMPLETE, result?.sharing)
        fixture.model.retryMemberSetup(saved) { result = it }
        advanceUntilIdle()
        assertEquals(LinkGroupSharing.COMPLETE, result?.sharing)
        coVerify(exactly = 0) { fixture.synchronizer.join(any(), any(), any()) }
        coVerify(exactly = 1) { restore.await(any(), any(), any(), any()) }

        fixture.links.removeAll { it.source == joiner.first && it.url == joiner.second }
        fixture.model.retryMemberSetup(saved) { result = it }
        advanceUntilIdle()
        assertTrue(result?.stale == true)
        coVerify(exactly = 2) { fixture.synchronizer.resumeJoin(any(), any(), any(), any(), any()) }
    }

    private fun persistGroupChanges(restore: RestoreCrossSourceGroupState, fixture: Fixture) {
        coEvery { restore.await(any(), any(), any(), any()) } answers {
            val linkUpserts = firstArg<List<CrossSourceMangaLink>>()
            val linkDeletes = secondArg<List<Pair<Long, String>>>()
            val primaryUpserts = thirdArg<List<tachiyomi.domain.taste.model.CrossSourceGroupPrimary>>()
            val primaryDeletes = arg<List<String>>(3)
            fixture.links.removeAll { row ->
                linkDeletes.any { it.first == row.source && it.second == row.url } ||
                    linkUpserts.any { it.source == row.source && it.url == row.url }
            }
            fixture.links += linkUpserts
            fixture.primaries.removeAll { row ->
                row.groupId in primaryDeletes || primaryUpserts.any { it.groupId == row.groupId }
            }
            fixture.primaries += primaryUpserts
        }
    }

    @Test
    fun `undo of an older move conflicts after the member moves away and back`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val moved = link("a", 1, "/member")
        val fixture = model(
            listOf(moved, link("b", 2, "/b"), link("c", 3, "/c")),
            restore,
        )
        persistGroupChanges(restore, fixture)
        advanceUntilIdle()

        var move: LinkGroupMutationResult? = null
        fixture.model.moveMember(1, "/member", "b") { move = it }
        advanceUntilIdle()
        val firstId = requireNotNull(move?.undoEntryId)
        fixture.model.moveMember(1, "/member", "c") { move = it }
        advanceUntilIdle()
        assertTrue(move?.succeeded == true)
        fixture.model.moveMember(1, "/member", "b") { move = it }
        advanceUntilIdle()
        val lastId = requireNotNull(move?.undoEntryId)
        assertEquals("b", fixture.links.single { it.source == moved.source }.groupId)

        var result: GroupUndoResult? = null
        fixture.model.undo(firstId) { result = it.result }
        advanceUntilIdle()
        assertEquals(GroupUndoResult.CONFLICT, result)
        assertEquals("b", fixture.links.single { it.source == moved.source }.groupId)
        coVerify(exactly = 3) { restore.await(any(), any(), any(), any()) }
        coVerify(exactly = 3) { fixture.tracker.separateSources(any(), any()) }

        fixture.model.undo(lastId) { result = it.result }
        advanceUntilIdle()
        assertEquals(GroupUndoResult.RESTORED, result)
        assertEquals("c", fixture.links.single { it.source == moved.source }.groupId)
    }

    // KMK v0.8.25 -->
    @Test
    fun `adding a title the user marked Not the same manga links nothing and reports the pair`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(listOf(link("existing", 1L, "kept")), restore)
        val pair = tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy.canonicalPair(
            tachiyomi.domain.taste.model.CrossSourceRecordKey(2L, "a"),
            tachiyomi.domain.taste.model.CrossSourceRecordKey(1L, "kept"),
        )
        coEvery { fixture.confirmations.rejectedAmong(any(), any()) } returns listOf(pair)
        advanceUntilIdle()
        var result: LinkGroupMutationResult? = null

        fixture.model.addMangaToGroup("existing", listOf(manga(2L, "a"))) { result = it }
        advanceUntilIdle()

        coVerify(exactly = 0) { restore.await(any(), any(), any(), any()) }
        assertFalse(result!!.succeeded)
        assertEquals(setOf("Title kept", "Title a"), result!!.conflicts.single().let { setOf(it.firstTitle, it.secondTitle) })
        assertTrue(GroupUndoJournal.snapshot().isEmpty(), "nothing to undo because nothing was saved")
    }

    @Test
    fun `confirming the pair as the same manga is the user's decision and then the add goes ahead`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(listOf(link("existing", 1L, "kept")), restore)
        val pair = tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy.canonicalPair(
            tachiyomi.domain.taste.model.CrossSourceRecordKey(2L, "a"),
            tachiyomi.domain.taste.model.CrossSourceRecordKey(1L, "kept"),
        )
        coEvery { fixture.confirmations.rejectedAmong(any(), any()) } returnsMany listOf(listOf(pair), emptyList())
        coEvery { fixture.confirmations.confirmAsUser(listOf(pair)) } returns true
        advanceUntilIdle()
        var first: LinkGroupMutationResult? = null
        var second: LinkGroupMutationResult? = null
        val add = { onResult: (LinkGroupMutationResult) -> Unit -> fixture.model.addMangaToGroup("existing", listOf(manga(2L, "a")), onResult) }

        add { first = it }
        advanceUntilIdle()
        fixture.model.confirmSameManga(first!!.conflicts) { add { second = it } }
        advanceUntilIdle()

        coVerify(exactly = 1) { fixture.confirmations.confirmAsUser(listOf(pair)) }
        coVerify(exactly = 1) { restore.await(any(), emptyList(), emptyList(), emptyList()) }
        assertTrue(second!!.succeeded)
    }

    @Test
    fun `removing a title takes back what grouping confirmed between it and its former group`() = runTest {
        val selected = link("g1", 1L, "selected")
        val peer = link("g1", 2L, "peer")
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(listOf(selected, peer), restore)
        advanceUntilIdle()
        var result: LinkGroupMutationResult? = null

        fixture.model.ungroupMember(selected.source, selected.url) { result = it }
        advanceUntilIdle()

        coVerify {
            fixture.confirmations.reverseBetween(
                tachiyomi.domain.taste.model.CrossSourceRecordKey(1L, "selected"),
                listOf(tachiyomi.domain.taste.model.CrossSourceRecordKey(2L, "peer")),
                result!!.undoEntryId,
            )
        }
    }

    @Test
    fun `undo puts identity back the way the grouping found it`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(listOf(link("existing", 1L, "kept")), restore)
        persistGroupChanges(restore, fixture)
        advanceUntilIdle()
        var result: LinkGroupMutationResult? = null
        fixture.model.addMangaToGroup("existing", listOf(manga(2L, "a"))) { result = it }
        advanceUntilIdle()
        var undone: exh.util.GroupUndoOutcome? = null

        fixture.model.undo(result!!.undoEntryId!!) { undone = it }
        advanceUntilIdle()

        assertEquals(GroupUndoResult.RESTORED, undone?.result)
        coVerify { fixture.confirmations.reverseForAction(result!!.undoEntryId!!, requireComplete = true) }
        coVerify { fixture.confirmations.restoreClearedBy(result!!.undoEntryId!!) }
    }

    @Test
    fun `confirmation failure after merge keeps retry and does not restore membership twice`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val source = link("from", 1L, "/from")
        val destination = link("into", 2L, "/into")
        val fixture = model(listOf(source, destination), restore)
        persistGroupChanges(restore, fixture)
        advanceUntilIdle()
        var mutation: LinkGroupMutationResult? = null
        fixture.model.mergeGroups("from", "into") { mutation = it }
        advanceUntilIdle()
        val id = requireNotNull(mutation?.undoEntryId)
        var attempts = 0
        coEvery { fixture.confirmations.reverseForAction(id, requireComplete = true) } coAnswers {
            if (attempts++ == 0) error("confirmation read failed")
            emptyList()
        }
        var outcome: GroupUndoResult? = null

        fixture.model.undo(id) { outcome = it.result }
        advanceUntilIdle()
        assertEquals(GroupUndoResult.MEMBERSHIP_RESTORED, outcome)
        assertEquals(setOf(source, destination), fixture.links.toSet())
        assertEquals(id, GroupUndoJournal.snapshot().single().id)
        coVerify(exactly = 0) { fixture.confirmations.restoreClearedBy(id) }

        fixture.model.undo(id) { outcome = it.result }
        advanceUntilIdle()
        assertEquals(GroupUndoResult.RESTORED, outcome)
        assertTrue(GroupUndoJournal.isEmpty())
        coVerify(exactly = 2) { restore.await(any(), any(), any(), any()) }
        coVerify(exactly = 1) { fixture.tracker.separateSources(any(), any()) }
        coVerify(exactly = 1) { fixture.confirmations.restoreClearedBy(id) }
    }

    @Test
    fun `cancellation after membership restore leaves follow-up available`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val source = link("from", 1L, "/from")
        val destination = link("into", 2L, "/into")
        val fixture = model(listOf(source, destination), restore)
        persistGroupChanges(restore, fixture)
        advanceUntilIdle()
        var mutation: LinkGroupMutationResult? = null
        fixture.model.mergeGroups("from", "into") { mutation = it }
        advanceUntilIdle()
        val id = requireNotNull(mutation?.undoEntryId)
        coEvery { fixture.confirmations.reverseForAction(id, requireComplete = true) } throws kotlinx.coroutines.CancellationException()
        var outcome: GroupUndoResult? = null

        fixture.model.undo(id) { outcome = it.result }
        advanceUntilIdle()
        assertEquals(null, outcome)
        assertEquals(setOf(source, destination), fixture.links.toSet())
        assertTrue(GroupUndoJournal.recoveryFor(id) != null)

        coEvery { fixture.confirmations.reverseForAction(id, requireComplete = true) } returns emptyList()
        fixture.model.undo(id) { outcome = it.result }
        advanceUntilIdle()
        assertEquals(GroupUndoResult.RESTORED, outcome)
        coVerify(exactly = 2) { restore.await(any(), any(), any(), any()) }
    }

    @Test
    fun `retry after a restored group gets a new peer stops without writing`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val source = link("from", 1L, "/from")
        val destination = link("into", 2L, "/into")
        val fixture = model(listOf(source, destination), restore)
        persistGroupChanges(restore, fixture)
        advanceUntilIdle()
        var mutation: LinkGroupMutationResult? = null
        fixture.model.mergeGroups("from", "into") { mutation = it }
        advanceUntilIdle()
        val id = requireNotNull(mutation?.undoEntryId)
        coEvery { fixture.confirmations.restoreClearedBy(id) } throws IllegalStateException("confirmation write failed")
        var outcome: GroupUndoResult? = null
        fixture.model.undo(id) { outcome = it.result }
        advanceUntilIdle()
        assertEquals(GroupUndoResult.MEMBERSHIP_RESTORED, outcome)
        val newPeer = link("from", 3L, "/new")
        fixture.links += newPeer

        fixture.model.undo(id) { outcome = it.result }
        advanceUntilIdle()
        assertEquals(GroupUndoResult.RECOVERY_CONFLICT, outcome)
        assertEquals(setOf(source, destination, newPeer), fixture.links.toSet())
        assertTrue(GroupUndoJournal.isEmpty())
        coVerify(exactly = 2) { restore.await(any(), any(), any(), any()) }
        coVerify(exactly = 1) { fixture.confirmations.restoreClearedBy(id) }
        coVerify(exactly = 0) { fixture.synchronizer.resumeUndo(any(), any(), any(), any()) }
    }

    @Test
    fun `the link and its sharing are reported separately`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(listOf(link("existing", 1L, "kept")), restore)
        advanceUntilIdle()
        var result: LinkGroupMutationResult? = null

        coEvery { fixture.synchronizer.join(any(), any(), any()) } throws IllegalStateException("sharing failed after saving links")
        fixture.model.addMangaToGroup("existing", listOf(manga(2L, "a"))) { result = it }
        advanceUntilIdle()

        assertTrue(result!!.succeeded, "the link is saved")
        assertEquals(LinkGroupSharing.INCOMPLETE, result!!.sharing)
        assertEquals("existing", result!!.groupId, "so the screen can offer Retry for this group")
    }

    @Test
    fun `the primary version is listed first and Set as primary saves it with an undo`() = runTest {
        val a = link("g", 1L, "a")
        val b = link("g", 2L, "b")
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(
            listOf(a, b),
            restore,
            initialPrimaries = listOf(tachiyomi.domain.taste.model.CrossSourceGroupPrimary("g", 2L, "b", 5L)),
        )
        advanceUntilIdle()
        val group = (fixture.model.state.value as LinkGroupManagementScreenModel.State.Success).groups.single()
        assertEquals("b", group.members.first().link.url, "the primary version comes first")
        var result: LinkGroupMutationResult? = null

        fixture.model.setPrimaryVersion("g", 1L, "a") { result = it }
        advanceUntilIdle()

        coVerify { fixture.setPrimary.await("g", 1L, "a") }
        assertTrue(result!!.succeeded)
        assertEquals(exh.util.GroupJournalActionType.SET_PRIMARY, GroupUndoJournal.snapshot().single().actionType)
    }
    // KMK <--

    @Test
    fun `move touches only selected member and journals undo after atomic write succeeds`() = runTest {
        val a = link("old", 1L, "a")
        val b = link("old", 2L, "b")
        val c = link("destination", 3L, "c")
        val restore = mockk<RestoreCrossSourceGroupState>()
        val fixture = model(listOf(a, b, c), restore)
        coEvery { restore.await(any(), any(), any(), any()) } answers {
            val upserts = firstArg<List<CrossSourceMangaLink>>()
            val deletes = secondArg<List<Pair<Long, String>>>()
            fixture.links.removeAll { row -> deletes.any { it.first == row.source && it.second == row.url } }
            upserts.forEach { row ->
                fixture.links.removeAll { it.source == row.source && it.url == row.url }
                fixture.links += row
            }
        }
        advanceUntilIdle()

        var result: LinkGroupMutationResult? = null
        fixture.model.moveMember(1L, "a", "destination") { result = it }
        advanceUntilIdle()

        assertTrue(result?.succeeded == true)
        assertTrue(result?.undoEntryId != null)
        val writes = io.mockk.slot<List<CrossSourceMangaLink>>()
        coVerify(exactly = 1) { restore.await(capture(writes), emptyList(), emptyList(), emptyList()) }
        assertEquals(listOf("a"), writes.captured.map { it.url })
        assertEquals("destination", writes.captured.single().groupId)
        assertEquals(1, GroupUndoJournal.snapshot().size)

        var undoResult: exh.util.GroupUndoOutcome? = null
        fixture.model.undo(result!!.undoEntryId!!) { undoResult = it }
        advanceUntilIdle()
        assertEquals(GroupUndoResult.RESTORED, undoResult?.result)
        assertEquals("old", fixture.links.single { it.source == 1L && it.url == "a" }.groupId)
        assertTrue(GroupUndoJournal.isEmpty())
    }

    @Test
    fun `partial persistence failure reports failure and does not offer undo`() = runTest {
        val a = link("old", 1L, "a")
        val b = link("destination", 2L, "b")
        val restore = mockk<RestoreCrossSourceGroupState>()
        coEvery { restore.await(any(), any(), any(), any()) } throws IllegalStateException("transaction failed")
        val fixture = model(listOf(a, b), restore)
        advanceUntilIdle()

        var result: LinkGroupMutationResult? = null
        fixture.model.moveMember(1L, "a", "destination") { result = it }
        advanceUntilIdle()

        assertFalse(result?.succeeded ?: true)
        assertEquals(null, result?.undoEntryId)
        assertTrue(GroupUndoJournal.isEmpty())
    }

    @Test
    fun `add persists every selected candidate as one reversible mutation`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(listOf(link("existing", 1L, "kept")), restore)
        advanceUntilIdle()
        var result: LinkGroupMutationResult? = null

        fixture.model.addMangaToGroup("existing", listOf(manga(2L, "a"), manga(3L, "b"))) { result = it }
        advanceUntilIdle()

        val writes = io.mockk.slot<List<CrossSourceMangaLink>>()
        coVerify { restore.await(capture(writes), emptyList(), emptyList(), emptyList()) }
        assertEquals(setOf("a", "b"), writes.captured.map { it.url }.toSet())
        assertTrue(writes.captured.all { it.groupId == "existing" })
        assertTrue(result?.succeeded == true && result?.undoEntryId != null)
        assertEquals(2, GroupUndoJournal.snapshot().single().touchedKeys.size)
    }

    @Test
    fun `create makes one group from selected members and leaves other groups intact`() = runTest {
        val existing = link("untouched", 9L, "outside")
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(listOf(existing), restore)
        advanceUntilIdle()
        var result: LinkGroupMutationResult? = null

        fixture.model.createGroup(listOf(manga(1L, "a"), manga(2L, "b"))) { result = it }
        advanceUntilIdle()

        val linkWrites = io.mockk.slot<List<CrossSourceMangaLink>>()
        val primaryWrites = io.mockk.slot<List<tachiyomi.domain.taste.model.CrossSourceGroupPrimary>>()
        coVerify { restore.await(capture(linkWrites), emptyList(), capture(primaryWrites), emptyList()) }
        assertEquals(setOf(1L to "a", 2L to "b"), linkWrites.captured.map { it.source to it.url }.toSet())
        assertEquals(1, linkWrites.captured.map { it.groupId }.distinct().size)
        assertEquals(linkWrites.captured.first().groupId, primaryWrites.captured.single().groupId)
        assertEquals("untouched", existing.groupId)
        assertTrue(result?.succeeded == true)
    }

    @Test
    fun `ungrouping one member leaves its group peers and other groups untouched`() = runTest {
        val selected = link("g1", 1L, "selected")
        val peer = link("g1", 2L, "peer")
        val unrelated = link("g2", 3L, "unrelated")
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(listOf(selected, peer, unrelated), restore)
        coEvery { restore.await(any(), any(), any(), any()) } answers {
            val deletes = secondArg<List<Pair<Long, String>>>()
            fixture.links.removeAll { row -> deletes.any { it.first == row.source && it.second == row.url } }
        }
        advanceUntilIdle()
        var result: LinkGroupMutationResult? = null

        fixture.model.ungroupMember(selected.source, selected.url) { result = it }
        advanceUntilIdle()

        val deletes = io.mockk.slot<List<Pair<Long, String>>>()
        coVerify { restore.await(emptyList(), capture(deletes), emptyList(), emptyList()) }
        assertEquals(listOf(1L to "selected"), deletes.captured)
        assertTrue(result?.succeeded == true)
        assertEquals(setOf("peer", "unrelated"), fixture.links.map { it.url }.toSet())
        assertEquals("g1", peer.groupId)
        assertEquals("g2", unrelated.groupId)
    }

    @Test
    fun `one undo restores every selected group and primary even beyond the journal capacity`() = runTest {
        val sources = (1..GroupUndoJournal.MAX_ENTRIES + 1).map { link("g$it", it.toLong(), "/$it") }
        val original = sources + link("kept", 90, "/kept") + link("unticked", 91, "/unticked")
        val primaries = original.map { tachiyomi.domain.taste.model.CrossSourceGroupPrimary(it.groupId, it.source, it.url, 1L) }
        val restore = mockk<RestoreCrossSourceGroupState>()
        val fixture = model(original, restore, primaries)
        persistGroupChanges(restore, fixture)
        coEvery { fixture.synchronizer.join(any(), any(), any()) } throws IllegalStateException("sharing unavailable")

        var mutation: LinkGroupMutationResult? = null
        fixture.model.mergeGroups(sources.map { it.groupId }, "kept") { mutation = it }
        advanceUntilIdle()
        val entry = GroupUndoJournal.snapshot().single()
        assertEquals(entry.id, mutation?.undoEntryId)
        assertEquals(LinkGroupSharing.INCOMPLETE, mutation?.sharing)
        assertEquals(sources.size + 1, fixture.links.count { it.groupId == "kept" })
        assertEquals(primaries.takeLast(2).toSet(), fixture.primaries.toSet())

        var undo: exh.util.GroupUndoOutcome? = null
        fixture.model.undo(entry.id) { undo = it }
        advanceUntilIdle()
        assertEquals(GroupUndoResult.RESTORED, undo?.result)
        assertEquals(original.toSet(), fixture.links.toSet())
        assertEquals(primaries.toSet(), fixture.primaries.toSet())
        assertTrue(GroupUndoJournal.isEmpty())
    }

    @Test
    fun `a rejection between two sources or a failed decision read prevents the entire batch`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(listOf(link("a", 1, "a"), link("b", 2, "b"), link("kept", 3, "c")), restore)
        val a = tachiyomi.domain.taste.model.CrossSourceRecordKey(1, "a")
        val b = tachiyomi.domain.taste.model.CrossSourceRecordKey(2, "b")
        val kept = tachiyomi.domain.taste.model.CrossSourceRecordKey(3, "c")
        val pair = tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy.canonicalPair(a, b)
        coEvery { fixture.confirmations.rejectedAmong(listOf(a, b), listOf(kept)) } returns listOf(pair)
        var result: LinkGroupMutationResult? = null
        fixture.model.mergeGroups(listOf("a", "b"), "kept") { result = it }
        advanceUntilIdle()
        assertEquals(pair, result!!.conflicts.single().pair)
        coEvery { fixture.confirmations.rejectedAmong(any(), any()) } throws IllegalStateException("read failed")
        fixture.model.mergeGroups(listOf("a", "b"), "kept") { result = it }
        advanceUntilIdle()
        assertFalse(result!!.succeeded)
        assertTrue(result!!.conflicts.isEmpty())
        coVerify(exactly = 0) { restore.await(any(), any(), any(), any()) }
        assertTrue(GroupUndoJournal.isEmpty())
    }

    @Test
    fun `merge moves only the chosen source group into the destination`() = runTest {
        val from = listOf(link("from", 1L, "a"), link("from", 2L, "b"))
        val into = link("into", 3L, "c")
        val unrelated = link("other", 4L, "d")
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(from + into + unrelated, restore)
        advanceUntilIdle()

        fixture.model.mergeGroups("from", "into")
        advanceUntilIdle()

        val writes = io.mockk.slot<List<CrossSourceMangaLink>>()
        coVerify { restore.await(capture(writes), emptyList(), emptyList(), emptyList()) }
        assertEquals(setOf("a", "b"), writes.captured.map { it.url }.toSet())
        assertTrue(writes.captured.all { it.groupId == "into" })
        assertEquals("other", unrelated.groupId)
    }

    @Test
    fun `ungroup removes every member only from the selected group`() = runTest {
        val selected = listOf(link("g1", 1L, "a"), link("g1", 2L, "b"))
        val unrelated = link("g2", 3L, "c")
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(selected + unrelated, restore)
        coEvery { restore.await(any(), any(), any(), any()) } answers {
            val deletes = secondArg<List<Pair<Long, String>>>()
            fixture.links.removeAll { row -> deletes.any { it.first == row.source && it.second == row.url } }
        }
        advanceUntilIdle()

        fixture.model.ungroupGroup("g1")
        advanceUntilIdle()

        val deletes = io.mockk.slot<List<Pair<Long, String>>>()
        coVerify { restore.await(emptyList(), capture(deletes), emptyList(), emptyList()) }
        assertEquals(setOf(1L to "a", 2L to "b"), deletes.captured.toSet())
        assertEquals(listOf("c"), fixture.links.map { it.url })
    }

    @Test
    fun `successful group ungroup undo restores selected members and primary only`() = runTest {
        val selected = listOf(link("g1", 1L, "a"), link("g1", 2L, "b"))
        val unrelated = listOf(link("g2", 3L, "c"), link("g2", 4L, "d"))
        val selectedPrimary = tachiyomi.domain.taste.model.CrossSourceGroupPrimary("g1", 2L, "b", 5L)
        val unrelatedPrimary = tachiyomi.domain.taste.model.CrossSourceGroupPrimary("g2", 3L, "c", 6L)
        val restore = mockk<RestoreCrossSourceGroupState>()
        val fixture = model(selected + unrelated, restore, listOf(selectedPrimary, unrelatedPrimary))
        persistGroupChanges(restore, fixture)
        advanceUntilIdle()

        var mutation: LinkGroupMutationResult? = null
        fixture.model.ungroupGroup("g1") { mutation = it }
        advanceUntilIdle()

        assertTrue(mutation?.succeeded == true)
        assertTrue(mutation?.undoEntryId != null)
        assertEquals(unrelated.toSet(), fixture.links.toSet())
        assertEquals(listOf(unrelatedPrimary), fixture.primaries)

        var undo: exh.util.GroupUndoOutcome? = null
        fixture.model.undo(mutation!!.undoEntryId!!) { undo = it }
        advanceUntilIdle()

        assertEquals(GroupUndoResult.RESTORED, undo?.result)
        assertEquals((selected + unrelated).toSet(), fixture.links.toSet())
        assertEquals(setOf(selectedPrimary, unrelatedPrimary), fixture.primaries.toSet())
        assertTrue(GroupUndoJournal.isEmpty())
    }

    @Test
    fun `cancellation during group ungroup skips failure callback and leaves state unchanged`() = runTest {
        val selected = listOf(link("g1", 1L, "a"), link("g1", 2L, "b"))
        val restore = mockk<RestoreCrossSourceGroupState>()
        coEvery { restore.await(any(), any(), any(), any()) } throws CancellationException("scope cancelled")
        val fixture = model(selected, restore)
        advanceUntilIdle()
        var callbackCalled = false

        fixture.model.ungroupGroup("g1") { callbackCalled = true }
        advanceUntilIdle()

        assertFalse(callbackCalled)
        assertEquals(selected, fixture.links)
        assertTrue(GroupUndoJournal.isEmpty())
        val state = fixture.model.state.value as LinkGroupManagementScreenModel.State.Success
        assertEquals(setOf("a", "b"), state.allGroups.single().links.map { it.url }.toSet())
    }

    @Test
    fun `confirmed member actions refuse a version that moved to another group`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(listOf(link("new", 1L, "a")), restore)
        var removed: LinkGroupMutationResult? = null
        var madePrimary: LinkGroupMutationResult? = null

        fixture.model.ungroupMember(1L, "a", expectedGroupId = "old") { removed = it }
        fixture.model.setPrimaryVersion("old", 1L, "a") { madePrimary = it }
        advanceUntilIdle()

        assertFalse(requireNotNull(removed).succeeded)
        assertFalse(requireNotNull(madePrimary).succeeded)
        assertTrue(GroupUndoJournal.snapshot().isEmpty())
        coVerify(exactly = 0) { fixture.tracker.separateSources(any(), any()) }
        coVerify(exactly = 0) { restore.await(any(), any(), any(), any()) }
        coVerify(exactly = 0) { fixture.setPrimary.await(any(), any(), any()) }
    }

    @Test
    fun `a pending removal produces an undo only after the write succeeds`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>()
        val fixture = model(listOf(link("g", 1L, "a"), link("g", 2L, "b")), restore)
        val releaseWrite = CompletableDeferred<Unit>()
        coEvery { restore.await(any(), any(), any(), any()) } coAnswers { releaseWrite.await() }
        var result: LinkGroupMutationResult? = null

        fixture.model.ungroupMember(1L, "a", expectedGroupId = "g") { result = it }

        assertEquals(1, fixture.model.pendingEdits.value)
        assertEquals(null, result)
        assertTrue(GroupUndoJournal.snapshot().isEmpty())

        releaseWrite.complete(Unit)
        advanceUntilIdle()

        assertEquals(0, fixture.model.pendingEdits.value)
        assertTrue(requireNotNull(result).succeeded)
        assertEquals(GroupUndoJournal.snapshot().single().id, result?.undoEntryId)
    }

    @Test
    fun `remove move and ungroup separate exactly their departing sources before link writes`() = runTest {
        for (action in listOf("remove", "move", "ungroup")) {
            GroupUndoJournal.clear()
            val original = listOf(link("g1", 1L, "a"), link("g1", 2L, "b"), link("g2", 3L, "c"))
            val restore = mockk<RestoreCrossSourceGroupState>()
            val fixture = model(original, restore)
            val expected = if (action == "ungroup") setOf(1L to "a", 2L to "b") else setOf(1L to "a")
            var separated = false
            coEvery { fixture.tracker.separateSources(expected, 42L) } answers {
                assertEquals(original, fixture.links)
                separated = true
            }
            coEvery { restore.await(any(), any(), any(), any()) } answers {
                assertTrue(separated, "separation must finish before the first link mutation")
            }
            var result: LinkGroupMutationResult? = null
            when (action) {
                "remove" -> fixture.model.ungroupMember(1L, "a") { result = it }
                "move" -> fixture.model.moveMember(1L, "a", "g2") { result = it }
                else -> fixture.model.ungroupGroup("g1") { result = it }
            }
            advanceUntilIdle()
            assertTrue(requireNotNull(result).succeeded)
            coVerify(exactly = 1) { fixture.tracker.separateSources(expected, 42L) }
        }
    }

    @Test
    fun `separation failure makes remove move and ungroup fail without changing links or identity`() = runTest {
        for (action in listOf("remove", "move", "ungroup")) {
            GroupUndoJournal.clear()
            val original = listOf(link("g1", 1L, "a"), link("g1", 2L, "b"), link("g2", 3L, "c"))
            val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
            val fixture = model(original, restore)
            coEvery { fixture.tracker.separateSources(any(), any()) } throws IllegalStateException("split failed")
            var result: LinkGroupMutationResult? = null
            when (action) {
                "remove" -> fixture.model.ungroupMember(1L, "a") { result = it }
                "move" -> fixture.model.moveMember(1L, "a", "g2") { result = it }
                else -> fixture.model.ungroupGroup("g1") { result = it }
            }
            advanceUntilIdle()
            assertFalse(requireNotNull(result).succeeded)
            assertEquals(0, fixture.model.pendingEdits.value)
            assertEquals(original, fixture.links)
            assertTrue(GroupUndoJournal.snapshot().isEmpty())
            coVerify(exactly = 0) { restore.await(any(), any(), any(), any()) }
            coVerify(exactly = 0) { fixture.confirmations.reverseBetween(any(), any(), any()) }
            coVerify(exactly = 0) { fixture.synchronizer.join(any(), any(), any()) }
        }
    }
}
