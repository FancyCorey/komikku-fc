package exh.recs.links

import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.model.ScreenModelStore
import eu.kanade.domain.source.service.SourcePreferences
import exh.util.GroupUndoJournal
import exh.util.GroupUndoResult
import exh.util.GroupUndoService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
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

    private fun mangaRepository() = mockk<MangaRepository>(relaxed = true) {
        coEvery { getMangaByUrlAndSourceId(any(), any()) } returns null
        coEvery { getFavorites() } returns emptyList()
    }

    private fun model(
        initialLinks: List<CrossSourceMangaLink>,
        restore: RestoreCrossSourceGroupState,
        initialPrimaries: List<tachiyomi.domain.taste.model.CrossSourceGroupPrimary> = emptyList(),
        preferences: SourcePreferences = SourcePreferences(exh.util.FakePreferenceStore()),
        runner: SameNameMergeRunner = SameNameMergeRunner(CoroutineScope(Dispatchers.Main.immediate)),
        manga: MangaRepository = mangaRepository(),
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
            sourcePreferences = lazy { preferences },
            sameNameMergeRunner = runner,
            newGroupTrackingRepository = lazy { tracker },
        )
        return Fixture(screen, links, primaries, confirmations, setPrimary, tracker, synchronizer)
    }

    @Test
    fun `sources with many linked manga are read in one go`() = runTest {
        val many = (1..40).map { link("many-$it", 1L, "/$it") }
        val unreadable = (1..40).map { link("unreadable-$it", 2L, "/$it") }
        val few = link("few", 3L, "/1")
        val repository = mangaRepository()
        // One linked manga is no longer in the database, and the source has others that aren't linked
        coEvery { repository.getMangaBySourceId(1L) } returns (2..60).map { manga(1L, "/$it") }
        coEvery { repository.getMangaBySourceId(2L) } throws IllegalStateException("unreadable")
        coEvery { repository.getMangaByUrlAndSourceId(any(), 2L) } answers { manga(2L, firstArg()) }
        coEvery { repository.getMangaByUrlAndSourceId("/1", 3L) } returns manga(3L, "/1")

        val fixture = model(many + unreadable + few, mockk(relaxed = true), manga = repository)
        advanceUntilIdle()

        val groups = (fixture.model.state.value as LinkGroupManagementScreenModel.State.Success).allGroups
        val members = groups.flatMap { it.members }.associateBy { it.link.source to it.link.url }
        assertEquals(81, members.size)
        assertEquals(listOf(1L to "/1"), members.filterValues { it.manga == null }.keys.toList())
        assertTrue(members.all { (key, member) -> member.manga == null || member.manga.let { it?.source to it?.url } == key })
        coVerify(exactly = 0) { repository.getMangaByUrlAndSourceId(any(), 1L) }
        coVerify(exactly = 0) { repository.getMangaBySourceId(3L) }
    }

    @Test
    fun `many edits read the groups again once and keep their own checks`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val repository = mangaRepository()
        val fixture = model(listOf(link("group", 1L, "anchor")), restore, manga = repository)
        persistGroupChanges(restore, fixture)
        advanceUntilIdle()
        coVerify(exactly = 1) { repository.getFavorites() }

        val results = mutableListOf<LinkGroupMutationResult>()
        fixture.model.saveMany {
            (2L..5L).forEach { source -> fixture.model.addMangaToGroup("group", manga(source, "joiner")) { results += it } }
            fixture.model.addMangaToGroup("gone", manga(9L, "joiner")) { results += it }
            advanceUntilIdle()
        }
        advanceUntilIdle()

        assertEquals(listOf(true, true, true, true, false), results.map { it.succeeded })
        coVerify(exactly = 2) { repository.getFavorites() }
        assertEquals(5, (fixture.model.state.value as LinkGroupManagementScreenModel.State.Success).allGroups.single().links.size)

        // an edit on its own still shows right away
        fixture.model.addMangaToGroup("group", manga(6L, "joiner"))
        advanceUntilIdle()
        coVerify(exactly = 3) { repository.getFavorites() }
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
    fun `a stale reader choice cannot change the main source or record an undo`() = runTest {
        val links = mockk<GetCrossSourceMangaLinks>()
        val primaries = mockk<GetCrossSourceGroupPrimary>()
        val setter = mockk<tachiyomi.domain.taste.interactor.SetCrossSourceGroupPrimary>(relaxed = true)
        val preferences = SourcePreferences(exh.util.FakePreferenceStore())
        coEvery { links.awaitBySourceUrl(2L, "b") } returns link("g", 2L, "b")
        coEvery { primaries.awaitByGroupId("g") } returns null
        val stale = saveGroupMainSource("g", 2L, "b", links, primaries, setter, preferences) { false }
        assertFalse(stale.succeeded)
        coEvery { links.awaitBySourceUrl(2L, "b") } returns link("other", 2L, "b")
        val moved = saveGroupMainSource("g", 2L, "b", links, primaries, setter, preferences) { true }
        assertFalse(moved.succeeded)
        coVerify(exactly = 0) { setter.await(any(), any(), any()) }
        assertTrue(GroupUndoJournal.snapshot().isEmpty())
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
    fun `reviewed creation identifies every edition that joined an existing group without writing`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(emptyList(), restore)
        val editions = listOf(manga(1L, "a"), manga(2L, "b"), manga(3L, "c"))
        val reviewed = fixture.model.newGroupTrackingPlan(editions)
        fixture.links += link("first", 1L, "a")
        fixture.links += link("second", 3L, "c")
        var result: LinkGroupMutationResult? = null

        fixture.model.createReviewedGroup(editions, reviewed, null) { result = it }
        advanceUntilIdle()

        assertEquals(mapOf(editions[0].newGroupKey() to "first", editions[2].newGroupKey() to "second"), result?.changedGroups)
        assertFalse(result?.succeeded ?: true)
        coVerify(exactly = 0) { restore.await(any(), any(), any(), any()) }
    }

    @Test
    fun `reviewed creation asks for a fresh review when an edition starts tracking`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(emptyList(), restore)
        val editions = listOf(manga(1L, "a"), manga(2L, "b"))
        coEvery { fixture.tracker.getWorkIdBySourceUrl(any(), any()) } returns null
        val reviewed = fixture.model.newGroupTrackingPlan(editions)
        coEvery { fixture.tracker.getWorkIdBySourceUrl(2L, "b") } returns "a-new-work"
        var result: LinkGroupMutationResult? = null

        fixture.model.createReviewedGroup(editions, reviewed, null) { result = it }
        advanceUntilIdle()

        assertTrue(result?.stale == true)
        assertTrue(result?.changedGroups.orEmpty().isEmpty())
        coVerify(exactly = 0) { restore.await(any(), any(), any(), any()) }
    }

    @Test
    fun `reviewed creation uses non-consolidating sync and returns a saved group without an undo prompt`() = runTest {
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(emptyList(), restore)
        persistGroupChanges(restore, fixture)
        val editions = listOf(manga(1L, "a"), manga(2L, "b"))
        coEvery { fixture.tracker.getWorkIdBySourceUrl(1L, "a") } returns "existing-first"
        coEvery { fixture.tracker.getWorkIdBySourceUrl(2L, "b") } returns "existing-second"
        coEvery { fixture.tracker.getWork("existing-first") } returns mockk {
            every { status } returns tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.READING
        }
        coEvery { fixture.tracker.getWork("existing-second") } returns mockk {
            every { status } returns tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.COMPLETED
        }
        coEvery { fixture.synchronizer.join(any(), any(), any(), true, false, any()) } returns
            exh.recs.matching.ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
        val reviewed = fixture.model.newGroupTrackingPlan(editions)
        var result: LinkGroupMutationResult? = null

        fixture.model.createReviewedGroup(editions, reviewed, null) { result = it }
        advanceUntilIdle()

        assertTrue(result?.succeeded == true, "Expected saved membership, got $result")
        assertEquals(LinkGroupSharing.COMPLETE, result?.sharing)
        assertEquals(null, result?.undoEntryId)
        assertEquals(setOf(result?.groupId), fixture.links.map { it.groupId }.toSet())
        coVerify { fixture.synchronizer.join(requireNotNull(result?.groupId), any(), any(), true, false, any()) }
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

    private fun Fixture.sameNameSets(): List<SameNameGroupPlanner.SameNameSet> {
        val state = model.state.value as LinkGroupManagementScreenModel.State.Success
        return SameNameGroupPlanner.plan(SameNameGroupFactsLoader.basicFacts(state.allGroups), emptySet()).sets
    }

    @Test
    fun `shared name merge requires explicit review and rechecks matching evidence and vetoes`() = runTest {
        val first = link("a", 1L, "first").copy(title = "Shared")
        val second = link("b", 2L, "second").copy(title = "Different display title")
        val alias = link("b", 3L, "alias").copy(title = "Shared")
        val unrelated = link("c", 4L, "unrelated")
        val restore = mockk<RestoreCrossSourceGroupState>()
        val preferences = SourcePreferences(exh.util.FakePreferenceStore())
        val fixture = model(listOf(first, second, alias, unrelated), restore, preferences = preferences)
        persistGroupChanges(restore, fixture)
        val set = fixture.sameNameSets().single()
        assertFalse(set.sameDisplayTitle)
        assertEquals(setOf("a"), set.ticked)

        assertTrue(fixture.model.startSameNameMerge(listOf(set)))
        advanceUntilIdle()
        assertTrue(fixture.model.mergeRun.value!!.results.single().stale)

        assertTrue(fixture.model.startSameNameMerge(listOf(set.copy(name = second.title)), allowNameVariants = true))
        advanceUntilIdle()
        assertTrue(fixture.model.mergeRun.value!!.results.single().stale)

        exh.recs.matching.GroupTrackingMembershipCoordinator.withMembershipLock {
            assertTrue(fixture.model.startSameNameMerge(listOf(set), allowNameVariants = true))
            preferences.sameNameGroupsKeptApart().set(setOf("a,b,outside"))
        }
        advanceUntilIdle()
        assertTrue(fixture.model.mergeRun.value!!.results.single().keptApart)
        preferences.sameNameGroupsKeptApart().set(emptySet())

        val rejected = tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy.canonicalPair(
            set.kept.members.first(),
            set.others.single().members.single(),
        )
        coEvery { fixture.confirmations.rejectedAmong(any(), any()) } returns listOf(rejected)
        assertTrue(fixture.model.startSameNameMerge(listOf(set), allowNameVariants = true))
        advanceUntilIdle()
        assertEquals(rejected, fixture.model.mergeRun.value!!.results.single().conflicts.single().pair)
        coVerify(exactly = 0) { restore.await(any(), any(), any(), any()) }

        coEvery { fixture.confirmations.rejectedAmong(any(), any()) } returns emptyList()
        assertTrue(fixture.model.startSameNameMerge(listOf(set), allowNameVariants = true))
        advanceUntilIdle()
        assertTrue(fixture.model.mergeRun.value!!.results.single().succeeded)
        assertEquals(mapOf("first" to "b", "second" to "b", "alias" to "b", "unrelated" to "c"), fixture.links.associate { it.url to it.groupId })
    }

    @Test
    fun `bulk saves only reviewed members and reports sharing and undo per destination`() = runTest {
        val original = listOf("a", "b", "c", "d", "e").mapIndexed { index, id ->
            link(id, index.toLong(), id).copy(title = if (index < 3) "First" else "Second")
        }
        val restore = mockk<RestoreCrossSourceGroupState>()
        val fixture = model(original, restore)
        persistGroupChanges(restore, fixture)
        coEvery { fixture.synchronizer.join("d", any(), any()) } throws IllegalStateException("offline")
        val (first, second) = fixture.sameNameSets()

        assertTrue(fixture.model.startSameNameMerge(listOf(first.copy(ticked = setOf("b")), second)))
        advanceUntilIdle()
        val results = requireNotNull(fixture.model.mergeRun.value).results
        assertEquals(listOf("a", "d"), results.map { it.groupId })
        assertEquals(listOf(true, true), results.map { it.succeeded })
        assertEquals(listOf(LinkGroupSharing.COMPLETE, LinkGroupSharing.INCOMPLETE), results.map { it.sharing })
        assertEquals(mapOf("a" to "a", "b" to "a", "c" to "c", "d" to "d", "e" to "d"), fixture.links.associate { it.url to it.groupId })
        assertEquals(2, results.mapNotNull { it.undoEntryId }.distinct().size)
        fixture.model.undo(results.first().undoEntryId!!) { assertEquals(GroupUndoResult.RESTORED, it.result) }
        advanceUntilIdle()
        assertEquals("b", fixture.links.single { it.url == "b" }.groupId)
        assertEquals("d", fixture.links.single { it.url == "e" }.groupId)
    }

    @Test
    fun `unchecked partner still protects source ID at card and batch commit`() = runTest {
        val links = listOf("a", "b", "c").mapIndexed { index, id -> link(id, index.toLong(), id).copy(title = "Shared") }
        val prefs = SourcePreferences(exh.util.FakePreferenceStore())
        val restore = mockk<RestoreCrossSourceGroupState>()
        val fixture = model(links, restore, preferences = prefs)
        persistGroupChanges(restore, fixture)
        val groups = (fixture.model.state.value as LinkGroupManagementScreenModel.State.Success).allGroups
        fun plan(destination: String, source: String) = SameNameGroupPlanner.plan(
            SameNameGroupFactsLoader.basicFacts(groups),
            emptySet(),
            keepOverride = mapOf("a,b,c" to destination),
            selectedBySet = mapOf("a,b,c" to setOf(source)),
        )

        val apart = setOf("a,b")
        val retireA = plan("c", "a")
        val request = retireA.sets.single()
        assertEquals(setOf("a", "c"), request.mergeIds)
        assertTrue(request.isKeptApart(apart))
        assertTrue(retireA.reviewableSets(apart).isEmpty())
        assertTrue(retireA.directBatch(apart).matches.isEmpty())
        exh.recs.matching.GroupTrackingMembershipCoordinator.withMembershipLock {
            assertTrue(fixture.model.startSameNameMerge(listOf(request)))
            prefs.sameNameGroupsKeptApart().set(apart)
        }
        advanceUntilIdle()
        assertTrue(fixture.model.mergeRun.value!!.results.single().keptApart)

        var cardResult: LinkGroupMutationResult? = null
        fixture.model.mergeReviewedSameNameSet(request) { cardResult = it }
        advanceUntilIdle()
        assertTrue(cardResult?.keptApart == true)
        coVerify(exactly = 0) { restore.await(any(), any(), any(), any()) }
        assertEquals(links, fixture.links)

        val keepA = plan("a", "c").directBatch(apart).matches.single()
        fixture.model.mergeReviewedSameNameSet(keepA) { cardResult = it }
        advanceUntilIdle()
        assertTrue(cardResult?.succeeded == true)
        assertEquals(mapOf("a" to "a", "b" to "b", "c" to "a"), fixture.links.associate { it.url to it.groupId })
        assertEquals(apart, prefs.sameNameGroupsKeptApart().get())
    }

    @Test
    fun `bulk rechecks keep apart inside the membership lock and rejects a changed source snapshot`() = runTest {
        val original = listOf("a", "b", "c", "d", "e").mapIndexed { index, id ->
            link(id, index.toLong(), id).copy(title = if (index < 3) "First" else "Second")
        }
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val prefs = SourcePreferences(exh.util.FakePreferenceStore())
        val fixture = model(original, restore, preferences = prefs)
        val sets = fixture.sameNameSets()
        exh.recs.matching.GroupTrackingMembershipCoordinator.withMembershipLock {
            assertTrue(fixture.model.startSameNameMerge(sets))
            prefs.sameNameGroupsKeptApart().set(setOf("b,c,outside"))
            fixture.links += link("e", 55, "new edition")
        }
        advanceUntilIdle()
        val results = requireNotNull(fixture.model.mergeRun.value).results
        assertTrue(results[0].keptApart)
        assertFalse(results[0].stale)
        assertTrue(results[1].stale)
        assertFalse(results[1].keptApart)
        assertTrue(results.none { it.succeeded || it.undoEntryId != null })
        coVerify(exactly = 0) { restore.await(any(), any(), any(), any()) }
        assertTrue(GroupUndoJournal.isEmpty())
    }

    @Test
    fun `primary replaced with a same titled edition after review skips only that set`() = runTest {
        val original = listOf("a", "a", "b", "d", "e").mapIndexed { index, id ->
            link(id, index.toLong(), "/$index").copy(title = if (index < 3) "First" else "Second")
        }
        val firstPrimary = tachiyomi.domain.taste.model.CrossSourceGroupPrimary("a", 0, "/0", 1L)
        val restore = mockk<RestoreCrossSourceGroupState>()
        val fixture = model(original, restore, listOf(firstPrimary))
        persistGroupChanges(restore, fixture)
        val reviewed = fixture.sameNameSets()
        fixture.primaries[0] = firstPrimary.copy(source = 1, url = "/1")

        assertTrue(fixture.model.startSameNameMerge(reviewed))
        advanceUntilIdle()
        val results = requireNotNull(fixture.model.mergeRun.value).results

        assertTrue(results[0].stale)
        assertEquals(null, results[0].undoEntryId)
        assertEquals("b", fixture.links.single { it.url == "/2" }.groupId)
        assertTrue(results[1].succeeded)
        assertEquals("d", fixture.links.single { it.url == "/4" }.groupId)
        assertEquals(results[1].undoEntryId, GroupUndoJournal.snapshot().single().id)
    }

    @Test
    fun `bulk reports only retained undo entries once the journal is full`() = runTest {
        val count = GroupUndoJournal.MAX_ENTRIES + 1
        val original = (0 until count).flatMap { index ->
            listOf("a", "b").map { suffix ->
                val id = "$index-$suffix"
                link(id, index.toLong(), id).copy(title = "Series $index")
            }
        }
        val restore = mockk<RestoreCrossSourceGroupState>()
        val fixture = model(original, restore)
        persistGroupChanges(restore, fixture)
        assertTrue(fixture.model.startSameNameMerge(fixture.sameNameSets()))
        advanceUntilIdle()
        val results = requireNotNull(fixture.model.mergeRun.value).results

        assertEquals(count, results.size)
        assertTrue(results.all { it.succeeded })
        assertEquals(null, results.first().undoEntryId)
        assertEquals(GroupUndoJournal.snapshot().map { it.id }.reversed(), results.drop(1).map { it.undoEntryId })
    }

    @Test
    fun `bulk refuses overlapping reviews and includes a fresh rejection between incoming groups`() = runTest {
        val original = listOf("a", "b", "c").mapIndexed { index, id -> link(id, index.toLong(), id).copy(title = "Same") }
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val fixture = model(original, restore)
        val set = fixture.sameNameSets().single()
        assertTrue(fixture.model.startSameNameMerge(listOf(set.copy(ticked = setOf("b")), set.copy(ticked = setOf("c")))))
        advanceUntilIdle()
        val results = requireNotNull(fixture.model.mergeRun.value).results
        assertEquals(listOf(true, true), results.map { it.stale })

        val incoming = set.others.map { it.members.single() }
        val pair = tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy.canonicalPair(incoming.first(), incoming.last())
        coEvery { fixture.confirmations.rejectedAmong(incoming, set.kept.members) } returns listOf(pair)
        assertTrue(fixture.model.startSameNameMerge(listOf(set)))
        advanceUntilIdle()
        val rejected = requireNotNull(fixture.model.mergeRun.value).results
        assertEquals(pair, rejected.single().conflicts.single().pair)
        coVerify(exactly = 0) { restore.await(any(), any(), any(), any()) }
        assertTrue(GroupUndoJournal.isEmpty())
    }

    @Test
    @OptIn(InternalVoyagerApi::class)
    fun `process batch survives caller disposal and rejects a second starter during sharing`() = runTest {
        val original = listOf("a", "b", "c", "d").mapIndexed { index, id ->
            link(id, index.toLong(), id).copy(title = if (index < 2) "First" else "Second")
        }
        val runner = SameNameMergeRunner(backgroundScope)
        val restore = mockk<RestoreCrossSourceGroupState>()
        val holder = "batch-disposal-" + java.util.UUID.randomUUID()
        lateinit var caller: Fixture
        ScreenModelStore.getOrPut(holder, null) {
            model(original, restore, runner = runner).also { caller = it }.model
        }
        persistGroupChanges(restore, caller)
        val reviewed = caller.sameNameSets().toMutableList()
        val release = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        coEvery { caller.synchronizer.join("c", any(), any()) } coAnswers {
            entered.complete(Unit)
            release.await()
            throw CancellationException("sharing timed out")
        }
        val before = caller.model.state.value
        val id = try {
            assertTrue(caller.model.startSameNameMerge(reviewed))
            reviewed.clear()
            entered.await()
            requireNotNull(caller.model.mergeRun.value).id
        } finally {
            ScreenModelStore.onDisposeNavigator(holder)
        }

        val reopened = model(original, restore, runner = runner)
        val active = requireNotNull(reopened.model.mergeRun.value)
        assertEquals(id, active.id)
        assertTrue(active.running)
        assertEquals(listOf("First", "Second"), active.sets.map { it.name })
        assertEquals("Second", active.activeName)
        assertEquals(1, active.finishedCount)
        assertTrue(active.results.single().succeeded)
        assertFalse(reopened.model.startSameNameMerge(reopened.sameNameSets()))

        release.complete(Unit)
        testScheduler.runCurrent()
        val final = requireNotNull(reopened.model.mergeRun.value)
        assertEquals(id, final.id)
        assertFalse(final.running)
        assertEquals(null, final.activeName)
        assertEquals(2, final.finishedCount)
        assertEquals(listOf(LinkGroupSharing.COMPLETE, LinkGroupSharing.INCOMPLETE), final.results.map { it.sharing })
        assertTrue(final.results.all { it.succeeded && it.undoEntryId != null })
        assertTrue(caller.model.state.value === before)
        coVerify(exactly = 2) { restore.await(any(), any(), any(), any()) }
    }

    @Test
    fun `nested sharing timeout keeps the saved membership and undo and continues the batch`() = runTest {
        val original = listOf("a", "b", "c", "d").mapIndexed { index, id ->
            link(id, index.toLong(), id).copy(title = if (index < 2) "First" else "Second")
        }
        val restore = mockk<RestoreCrossSourceGroupState>()
        val fixture = model(original, restore, runner = SameNameMergeRunner(this))
        persistGroupChanges(restore, fixture)
        coEvery { fixture.synchronizer.join("a", any(), any()) } coAnswers {
            withTimeout(50L) { awaitCancellation() }
        }

        assertTrue(fixture.model.startSameNameMerge(fixture.sameNameSets()))
        advanceUntilIdle()

        val run = requireNotNull(fixture.model.mergeRun.value)
        assertFalse(run.running)
        val (timedOut, next) = run.results
        assertTrue(timedOut.succeeded)
        assertEquals(LinkGroupSharing.INCOMPLETE, timedOut.sharing)
        assertEquals("a", fixture.links.single { it.url == "b" }.groupId)
        val journal = GroupUndoJournal.snapshot()
        assertTrue(journal.any { it.id == timedOut.undoEntryId })
        assertTrue(next.succeeded)
        assertEquals(LinkGroupSharing.COMPLETE, next.sharing)
        assertEquals("c", fixture.links.single { it.url == "d" }.groupId)
        coVerify(exactly = 2) { restore.await(any(), any(), any(), any()) }
    }

    @Test
    fun `owner cancellation during sharing publishes the committed set and stops before the next write`() = runTest {
        val owner = CoroutineScope(Job() + StandardTestDispatcher(testScheduler))
        val original = listOf("a", "b", "c", "d").mapIndexed { index, id ->
            link(id, index.toLong(), id).copy(title = if (index < 2) "First" else "Second")
        }
        val restore = mockk<RestoreCrossSourceGroupState>()
        val fixture = model(original, restore, runner = SameNameMergeRunner(owner))
        persistGroupChanges(restore, fixture)
        coEvery { fixture.synchronizer.join("a", any(), any()) } coAnswers { awaitCancellation() }

        assertTrue(fixture.model.startSameNameMerge(fixture.sameNameSets()))
        testScheduler.runCurrent()
        assertEquals("a", fixture.links.single { it.url == "b" }.groupId)
        owner.cancel()
        testScheduler.runCurrent()

        val run = requireNotNull(fixture.model.mergeRun.value)
        assertFalse(run.running)
        val saved = run.results.single()
        assertTrue(saved.succeeded)
        assertEquals(LinkGroupSharing.INCOMPLETE, saved.sharing)
        assertEquals(GroupUndoJournal.snapshot().single().id, saved.undoEntryId)
        assertEquals("d", fixture.links.single { it.url == "d" }.groupId)
        coVerify(exactly = 1) { restore.await(any(), any(), any(), any()) }
    }

    @Test
    fun `queued run owns admission before dispatch and a cancelled owner leaves no active run`() = runTest {
        val owner = CoroutineScope(Job() + StandardTestDispatcher(testScheduler))
        val runner = SameNameMergeRunner(owner)
        val original = listOf(link("a", 1, "a"), link("b", 2, "b")).map { it.copy(title = "Same") }
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        val first = model(original, restore, runner = runner)
        val second = model(original, restore, runner = runner)
        assertFalse(first.model.startSameNameMerge(emptyList()))
        assertTrue(first.model.startSameNameMerge(first.sameNameSets()))
        assertFalse(second.model.startSameNameMerge(second.sameNameSets()))
        val run = requireNotNull(second.model.mergeRun.value)
        assertTrue(run.running)
        assertEquals(0, run.finishedCount)
        owner.cancel()
        testScheduler.runCurrent()
        val stopped = requireNotNull(first.model.mergeRun.value)
        assertEquals(run.id, stopped.id)
        assertFalse(stopped.running)
        assertTrue(stopped.results.isEmpty())
        coVerify(exactly = 0) { restore.await(any(), any(), any(), any()) }
    }

    @Test
    fun `failed membership write has no undo and the next title still saves`() = runTest {
        val original = listOf("a", "b", "c", "d").mapIndexed { index, id ->
            link(id, index.toLong(), id).copy(title = if (index < 2) "First" else "Second")
        }
        val restore = mockk<RestoreCrossSourceGroupState>()
        val fixture = model(original, restore)
        persistGroupChanges(restore, fixture)
        coEvery {
            restore.await(match { rows -> rows.any { it.groupId == "a" } }, any(), any(), any())
        } throws IllegalStateException("write failed")
        assertTrue(fixture.model.startSameNameMerge(fixture.sameNameSets()))
        advanceUntilIdle()
        val run = requireNotNull(fixture.model.mergeRun.value)
        assertFalse(run.running)
        val (failed, saved) = run.results
        assertFalse(failed.succeeded || failed.stale || failed.keptApart)
        assertTrue(failed.conflicts.isEmpty())
        assertEquals(null, failed.undoEntryId)
        assertEquals("b", fixture.links.single { it.url == "b" }.groupId)
        assertTrue(saved.succeeded)
        assertEquals(GroupUndoJournal.snapshot().single().id, saved.undoEntryId)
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
