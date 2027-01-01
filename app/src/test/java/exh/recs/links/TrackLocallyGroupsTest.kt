package exh.recs.links

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.RefreshTracks
import eu.kanade.tachiyomi.ui.manga.track.StartLocalTracking
import eu.kanade.tachiyomi.ui.manga.track.TrackInfoDialogHomeScreen
import exh.recs.matching.ConfirmedGroupJoinSynchronizer
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import exh.recs.matching.CrossSourceIdentityDecisionController
import exh.recs.matching.CrossSourceIdentityMutation
import exh.recs.matching.GroupJoinConfirmations
import exh.recs.matching.GroupTrackingMembershipCoordinator
import exh.recs.matching.recordKey
import exh.util.FakePreferenceStore
import exh.util.FakeTasteRepository
import exh.util.GroupUndoJournal
import exh.util.GroupUndoResult
import exh.util.GroupUndoService
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.ReplaceCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.RestoreCrossSourceGroupState
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

class TrackLocallyGroupsTest {
    @BeforeEach fun setUp() = GroupUndoJournal.clear()

    @AfterEach fun tearDown() = GroupUndoJournal.clear()

    private fun link(group: String, source: Long, url: String, title: String) = CrossSourceMangaLink(source, url, group, title, 1L, 1L)

    private fun manga(source: Long, url: String, title: String) = Manga.create().copy(source = source, url = url, ogTitle = title)

    private fun finder(
        links: List<CrossSourceMangaLink>,
        members: Map<Pair<Long, String>, Manga> = emptyMap(),
        rejected: List<CrossSourceIdentityPair> = emptyList(),
        works: Map<Pair<Long, String>, LocalTrackedWork> = emptyMap(),
        rated: List<Pair<Long, String>> = emptyList(),
        decisions: GetCrossSourceIdentityDecisions = mockk(relaxed = true),
        keptApart: Set<String> = emptySet(),
        readLinks: suspend () -> List<CrossSourceMangaLink> = { links },
    ): GroupMatchFinder {
        val reader = mockk<GetCrossSourceMangaLinks>()
        coEvery { reader.awaitAll() } coAnswers { readLinks() }
        val primaries = mockk<GetCrossSourceGroupPrimary>()
        coEvery { primaries.awaitAll() } returns emptyList()
        val repo = mockk<MangaRepository>()
        coEvery { repo.getMangaBySourceId(any()) } answers { members.values.filter { it.source == firstArg<Long>() } }
        val tracker = mockk<LocalTrackerRepository>()
        coEvery { tracker.getWorkIdBySourceUrl(any(), any()) } answers { works[firstArg<Long>() to secondArg<String>()]?.id }
        coEvery { tracker.getWork(any()) } answers { works.values.firstOrNull { it.id == firstArg<String>() } }
        val confirmations = mockk<GroupJoinConfirmations>()
        coEvery { confirmations.rejectedAmong(any(), any()) } returns rejected
        val tastes = mockk<tachiyomi.domain.taste.interactor.GetMangaTaste>()
        coEvery { tastes.awaitAll() } returns rated.map { (source, url) ->
            tachiyomi.domain.taste.model.MangaTaste(0L, source, url, "t", 1, 0L, 0L)
        }
        return GroupMatchFinder(reader, primaries, repo, tracker, lazy { confirmations }, lazy { tastes }, lazy { decisions }) { keptApart }
    }

    private fun work(id: String) = LocalTrackedWork(
        id = id, title = "t", normalizedTitle = "t", status = LocalTrackedWorkStatus.READING, lastChapterSource = null,
        lastChapterNumber = 12.0, lastChapterUrl = null, lastChapterLabel = null, lastProgressAt = null, score = 8.0,
        createdAt = 0L, updatedAt = 0L,
    )

    @Test
    fun `one group with the same name is chosen and carries its tracking`() = runTest {
        val matches = finder(
            links = listOf(link("g1", 1L, "/a", "Solo Leveling"), link("g1", 2L, "/b", "Na Honjaman Level Up"), link("g2", 3L, "/c", "Other")),
            works = mapOf((2L to "/b") to work("w1")),
        ).find(manga(9L, "/x", "Solo Leveling"))!!

        assertEquals(listOf("g1"), matches.exact.map { it.groupId })
        assertEquals("g1", matches.preselected)
        assertEquals("w1", matches.exact.single().tracking?.id)
        assertEquals("Na Honjaman Level Up", matches.exact.single().otherName)
        assertEquals(2, matches.exact.single().versionCount)
    }

    @Test
    fun `several groups with the name are listed without a choice made`() = runTest {
        val matches = finder(listOf(link("g1", 1L, "/a", "Hero"), link("g2", 2L, "/b", "Hero")))
            .find(manga(9L, "/x", "Hero"))!!

        assertEquals(setOf("g1", "g2"), matches.exact.map { it.groupId }.toSet())
        assertNull(matches.preselected)
    }

    @Test
    fun `of several groups with the name, the one on the rated lists comes first and says so`() = runTest {
        val matches = finder(
            links = listOf(link("big", 1L, "/a", "Hero"), link("big", 2L, "/b", "Hero"), link("rated", 3L, "/c", "Hero")),
            rated = listOf(3L to "/c"),
        ).find(manga(9L, "/x", "Hero"))!!

        assertEquals(listOf("rated", "big"), matches.exact.map { it.groupId })
        assertEquals(listOf(1, 0), matches.exact.map { it.ratedVersions })
    }

    @Test
    fun `close names are listed after and never chosen`() = runTest {
        val matches = finder(listOf(link("g1", 1L, "/a", "The Beginning After the End Remake")))
            .find(manga(9L, "/x", "Beginning After the End"))!!

        assertTrue(matches.exact.isEmpty())
        assertEquals(listOf("g1"), matches.close.map { it.groupId })
        assertNull(matches.preselected)
    }

    @Test
    fun `a group holding a title marked not the same manga cannot be chosen`() = runTest {
        val origin = CrossSourceRecordKey(9L, "/x")
        val matches = finder(
            links = listOf(link("g1", 1L, "/a", "Hero")),
            rejected = listOf(CrossSourceIdentityPair(CrossSourceRecordKey(1L, "/a"), origin)),
        ).find(manga(9L, "/x", "Hero"))!!

        assertTrue(matches.exact.single().rejected)
        assertNull(matches.preselected)
    }

    @Test
    fun `a manga already in a group, or with no groups at all, keeps Track locally as it was`() = runTest {
        assertNull(finder(listOf(link("g1", 9L, "/x", "Hero"))).find(manga(9L, "/x", "Hero")))
        assertNull(finder(emptyList()).find(manga(9L, "/x", "Hero")))
    }

    @Test
    fun `the picker is offered only when a group with the name or a close one can be chosen`() = runTest {
        val origin = CrossSourceRecordKey(9L, "/x")
        val unrelated = finder(listOf(link("g1", 1L, "/a", "Villain"))).find(manga(9L, "/x", "Hero"))!!
        assertFalse(unrelated.hasSuggestions)
        val onlyRefused = finder(
            links = listOf(link("g1", 1L, "/a", "Hero")),
            rejected = listOf(CrossSourceIdentityPair(CrossSourceRecordKey(1L, "/a"), origin)),
        ).find(manga(9L, "/x", "Hero"))!!
        assertFalse(onlyRefused.hasSuggestions)
        assertTrue(finder(listOf(link("g1", 1L, "/a", "Hero"))).find(manga(9L, "/x", "Hero"))!!.hasSuggestions)
        assertTrue(
            finder(listOf(link("g1", 1L, "/a", "The Beginning After the End Remake")))
                .find(manga(9L, "/x", "Beginning After the End"))!!.hasSuggestions,
        )
    }

    @Test
    fun `a member's other names match too`() = runTest {
        val matches = finder(
            links = listOf(link("g1", 1L, "/a", "Ore dake Level Up na Ken")),
            members = mapOf((1L to "/a") to manga(1L, "/a", "Solo Leveling")),
        ).find(manga(9L, "/x", "Solo Leveling"))!!

        assertEquals("g1", matches.preselected)
    }

    @Test
    fun `one session matches several manga and knows each manga's own group`() = runTest {
        val session = finder(listOf(link("g1", 1L, "/a", "Hero"), link("g2", 2L, "/b", "Villain"))).session()!!

        assertEquals("g1", session.find(manga(9L, "/x", "Hero"))!!.preselected)
        assertEquals("g2", session.find(manga(9L, "/y", "Villain"))!!.preselected)
        assertEquals("g1", session.groupOf(manga(1L, "/a", "Hero"))?.groupId)
        assertNull(session.groupOf(manga(9L, "/x", "Hero")))
    }

    // KMK v0.9.0: a manga in the wrong group is offered the other groups, never its own, and Not the same manga still applies
    @Test
    fun `a manga already in a group is offered the other groups to move to`() = runTest {
        val links = listOf(
            link("wrong", 1L, "/a", "Hero"),
            link("wrong", 3L, "/c", "Other Hero"),
            link("right", 2L, "/b", "Hero"),
            link("refused", 4L, "/d", "Hero"),
        )
        val session = finder(
            links = links,
            rejected = listOf(CrossSourceIdentityPair(CrossSourceRecordKey(4L, "/d"), CrossSourceRecordKey(1L, "/a"))),
        ).session()!!
        val moving = manga(1L, "/a", "Hero")

        assertNull(session.find(moving))
        val matches = session.findForMove(moving)!!
        assertEquals(setOf("right", "refused"), matches.all.map { it.groupId }.toSet())
        assertTrue(matches.exact.single { it.groupId == "refused" }.rejected)
        assertFalse(matches.exact.single { it.groupId == "right" }.rejected)
        assertNull(session.findForMove(manga(9L, "/x", "Hero")))
    }

    @Test
    fun `a local file in a group can move too`() = runTest {
        val session = finder(listOf(link("wrong", 0L, "/local", "Hero"), link("right", 2L, "/b", "Hero"))).session()!!
        assertEquals(listOf("right"), session.findForMove(manga(0L, "/local", "Hero"))!!.all.map { it.groupId })
    }

    @Test
    fun `a refused group is shown as not the same manga and is no longer chosen`() {
        val one = GroupChoice("g1", "Hero", listOf("Hero"), 2, null, null, false)
        val marked = GroupMatches.markRejected(GroupMatches(listOf(one), emptyList(), listOf(one), "g1"), "g1")
        assertTrue(marked.exact.single().rejected)
        assertTrue(marked.all.single().rejected)
        assertNull(marked.preselected)
    }

    @Test
    fun `search finds a group by any of its names ignoring case and accents`() {
        val choice = GroupChoice("g1", "Pokémon", listOf("Pokémon", "Pocket Monsters"), 2, null, null, false)
        assertTrue(GroupMatchFinder.matchesQuery(choice, "pokemon"))
        assertTrue(GroupMatchFinder.matchesQuery(choice, "pocket"))
        assertFalse(GroupMatchFinder.matchesQuery(choice, "digimon"))
    }

    @Test
    fun `finder projects one covered choice per confirmed component and preserves other saved groups`() = runTest {
        val a = link("a", 1, "/a", "Main Title")
        val b = link("b", 2, "/b", "Alternate Title")
        val peer = link("b", 3, "/peer", "Other Alias")
        val unrelated = link("c", 4, "/unrelated", "Main Title")
        val rows = listOf(a, b, peer, unrelated)
        val bridge = confirmed(a, b)
        val internal = confirmed(b, peer)
        val incoming = manga(5, "/new", "Main Title")
        val reader = mockk<GetCrossSourceIdentityDecisions>()
        coEvery { reader.awaitAll() } returns listOf(bridge, internal)
        val session = checkNotNull(finder(rows, decisions = reader).session())
        val matches = checkNotNull(session.find(incoming))
        assertEquals(listOf("a", "c"), matches.exact.map { it.groupId })
        assertNull(matches.preselected)
        val folded = matches.exact.first()
        assertEquals(3, folded.versionCount)
        assertEquals(setOf("Main Title", "Alternate Title", "Other Alias"), folded.names.toSet())
        assertEquals(mapOf("a" to setOf(a.recordKey()), "b" to setOf(b.recordKey(), peer.recordKey())), folded.overlapMembers)
        assertEquals("b", session.groupOf(manga(2, "/b", "Alternate Title"))?.groupId)
        assertEquals("a", session.find(manga(6, "/other", "Other Alias"))?.preselected)
        coVerify(exactly = 1) { reader.awaitAll() }

        coEvery { reader.awaitAll() } returns listOf(bridge.copy(deletedAt = bridge.updatedAt), internal)
        assertEquals(3, finder(rows, decisions = reader).find(incoming)?.all?.size)
        coEvery { reader.awaitAll() } returns listOf(bridge)
        assertEquals(3, finder(rows, decisions = reader).find(incoming)?.all?.size)
        coEvery { reader.awaitAll() } returns listOf(bridge, internal)
        assertEquals(3, finder(rows, decisions = reader, keptApart = setOf("a,b")).find(incoming)?.all?.size)

        val preserving = finder(rows, decisions = reader, keptApart = setOf("b,c")).find(incoming)
        assertEquals("b", preserving?.all?.single { it.overlapMembers.isNotEmpty() }?.groupId)
        assertEquals(3, finder(rows, decisions = reader, keptApart = setOf("a,c", "b,c")).find(incoming)?.all?.size)

        val negative = CrossSourceIdentityDecisionPolicy.userDecision(
            CrossSourceIdentityDecisionPolicy.canonicalPair(incoming.recordKey(), peer.recordKey()),
            CrossSourceIdentityDecisionValue.USER_REJECTED,
            null,
            2,
        )
        coEvery { reader.awaitAll() } returns listOf(bridge, internal, negative)
        assertEquals(3, finder(rows, decisions = reader).find(incoming)?.all?.size)
    }

    @Test
    fun `accepting a proven choice folds actual rows once and retry stops when its bridge is withdrawn`() = runTest {
        val repo = FakeTasteRepository()
        val a = link("a", 1, "/a", "Main Title")
        val b = link("b", 2, "/b", "Alternate Title")
        val peer = link("b", 3, "/peer", "Other Alias")
        val unrelated = link("c", 4, "/unrelated", "Main Title")
        val incoming = manga(5, "/new", "Main Title")
        val rows = listOf(a, b, peer, unrelated)
        repo.upsertCrossSourceMangaLinks(rows)
        val donorPrimary = CrossSourceGroupPrimary("b", peer.source, peer.url, 1)
        repo.upsertCrossSourceGroupPrimary(donorPrimary)
        val decisions = GetCrossSourceIdentityDecisions(repo)
        val identity = CrossSourceIdentityDecisionController(decisions, ReplaceCrossSourceIdentityDecisions(repo))
        fun pair(left: CrossSourceMangaLink, right: CrossSourceMangaLink) =
            CrossSourceIdentityDecisionPolicy.canonicalPair(left.recordKey(), right.recordKey())
        identity.mutate(pair(a, b), CrossSourceIdentityMutation.CONFIRM)
        identity.mutate(pair(b, peer), CrossSourceIdentityMutation.CONFIRM)
        val prefs = SourcePreferences(FakePreferenceStore())
        val confirmations = mockk<GroupJoinConfirmations>(relaxed = true)
        coEvery { confirmations.rejectedAmong(any(), any()) } returns emptyList()
        val sync = mockk<ConfirmedGroupJoinSynchronizer>()
        val tracker = mockk<LocalTrackerRepository>()
        coEvery { tracker.getWorkIdBySourceUrl(any(), any()) } returns null
        val action = GroupJoinAction(
            getCrossSourceMangaLinks = GetCrossSourceMangaLinks(repo),
            restoreCrossSourceGroupState = RestoreCrossSourceGroupState(repo),
            localTrackerRepository = tracker,
            synchronizer = lazy { sync },
            confirmations = lazy { confirmations },
            now = { 42L },
            overlapIdentity = lazy { identity },
            overlapResolver = lazy { CrossSourceIdentityAuthorizationResolver(decisions) },
            overlapPrimaries = lazy { GetCrossSourceGroupPrimary(repo) },
            overlapPreferences = lazy { prefs },
            overlapTransaction = { it() },
        )
        val choice = checkNotNull(finder(rows, decisions = decisions).find(incoming))
            .all.single { it.groupId == "a" }

        prefs.sameNameGroupsKeptApart().set(setOf("a,b"))
        assertEquals(GroupJoinResult.Unavailable, action.saveChoice(incoming, choice))
        prefs.sameNameGroupsKeptApart().set(emptySet())
        val rejected = CrossSourceIdentityDecisionPolicy.canonicalPair(incoming.recordKey(), peer.recordKey())
        identity.mutate(rejected, CrossSourceIdentityMutation.REJECT)
        assertEquals(GroupJoinResult.Rejected, action.saveChoice(incoming, choice))
        identity.mutate(rejected, CrossSourceIdentityMutation.CLEAR)
        val extra = link("b", 7, "/later", "Same title")
        repo.upsertCrossSourceMangaLinks(listOf(extra))
        assertEquals(GroupJoinResult.Unavailable, action.saveChoice(incoming, choice))
        repo.deleteCrossSourceMangaLink(extra.source, extra.url)
        assertEquals(rows.toSet(), repo.getAllCrossSourceMangaLinks().toSet())
        assertTrue(GroupUndoJournal.snapshot().isEmpty())

        val saved = action.saveChoice(incoming, choice) as GroupJoinResult.Saved
        assertEquals(setOf(a.recordKey(), b.recordKey(), peer.recordKey(), incoming.recordKey()), saved.members.map { it.recordKey() }.toSet())
        assertEquals(saved.members, repo.getCrossSourceMangaLinksByGroupId("a").toSet())
        assertEquals(listOf(unrelated), repo.getCrossSourceMangaLinksByGroupId("c"))
        assertTrue(repo.getCrossSourceMangaLinksByGroupId("b").isEmpty())
        assertEquals(donorPrimary.copy(groupId = "a", updatedAt = 42), repo.getCrossSourceGroupPrimary("a"))
        assertNull(repo.getCrossSourceGroupPrimary("b"))
        val entry = GroupUndoJournal.snapshot().single()
        assertEquals(saved.entryId, entry.id)
        assertEquals("b", entry.previousLinks.values.filterNotNull().map { it.groupId }.distinct().single())
        assertEquals(donorPrimary.url, entry.previousPrimaries.getValue("b")?.url)
        coEvery { sync.resumeProvenFold("a", 5L to "/new", saved.entryId, saved.sharing, any()) } returnsMany listOf(
            ConfirmedGroupJoinSynchronizer.JoinOutcome(false),
            ConfirmedGroupJoinSynchronizer.JoinOutcome(true),
        )
        assertEquals(GroupJoinResult.Added(saved.entryId, false), action.resume(saved))
        assertEquals(GroupJoinResult.Added(saved.entryId, true), action.resume(saved))
        identity.mutate(pair(a, b), CrossSourceIdentityMutation.CLEAR)
        assertEquals(GroupJoinResult.Unavailable, action.resume(saved))
        coVerify(exactly = 2) { sync.resumeProvenFold("a", 5L to "/new", saved.entryId, saved.sharing, any()) }
        assertEquals(saved.members, repo.getCrossSourceMangaLinksByGroupId("a").toSet())
        assertEquals(saved.entryId, GroupUndoJournal.snapshot().single().id)
    }

    @Test
    fun `fold Undo keeps the donors shared and refuses tracker or destination primary rewires`() = runTest {
        verifyFoldUndo(listOf("none", "tracker", "primary", "pretracked"))
    }

    @Test
    fun `fold Undo reverses its confirmation after the same destination primary is refreshed`() = runTest {
        verifyFoldUndo(listOf("primary timestamp"))
    }

    private suspend fun verifyFoldUndo(laterEdits: List<String>) {
        val origin = manga(5, "/incoming", "Hero")
        val keep = link("a", 1, "/keep", "Hero")
        val moved = link("b", 2, "/moved", "Hero")
        val peer = link("b", 3, "/peer", "Alias")
        val outsider = link("outside", 4, "/outside", "Other")
        val original = listOf(keep, moved, peer, outsider)
        val beforeKeys = original.map { it.recordKey() }.toSet()
        val originKey = origin.recordKey()
        val keptPrimary = CrossSourceGroupPrimary("a", keep.source, keep.url, 1)
        val donorPrimary = CrossSourceGroupPrimary("b", peer.source, peer.url, 1)

        for (laterEdit in laterEdits) {
            GroupUndoJournal.clear()
            val repo = FakeTasteRepository()
            repo.upsertCrossSourceMangaLinks(original)
            repo.upsertCrossSourceGroupPrimary(keptPrimary)
            repo.upsertCrossSourceGroupPrimary(donorPrimary)
            val read = GetCrossSourceMangaLinks(repo)
            val primaries = GetCrossSourceGroupPrimary(repo)
            val restore = RestoreCrossSourceGroupState(repo)
            val decisions = GetCrossSourceIdentityDecisions(repo)
            val identity = CrossSourceIdentityDecisionController(decisions, ReplaceCrossSourceIdentityDecisions(repo))
            val bridge = confirmed(keep, moved)
            val priorPair = confirmed(moved, peer)
            repo.upsertCrossSourceIdentityDecisions(listOf(bridge, priorPair))
            val prefs = SourcePreferences(FakePreferenceStore())
            val confirmationOwner = GroupJoinConfirmations(FakePreferenceStore(), decisions, identity)
            val tracker = mockk<LocalTrackerRepository>()
            val workBySource = beforeKeys.associateWith { "shared" }.toMutableMap()
            if (laterEdit == "pretracked") workBySource[originKey] = "shared"
            coEvery { tracker.getWorkIdBySourceUrl(any(), any()) } answers {
                workBySource[CrossSourceRecordKey(firstArg(), secondArg())]
            }
            coEvery { tracker.getSources(any()) } answers {
                val workId = firstArg<String>()
                workBySource.filterValues { it == workId }.keys.map { key ->
                    LocalTrackedWorkSource(
                        workId = workId,
                        source = key.source,
                        url = key.url,
                        title = "Hero",
                        confidence = 100,
                        confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
                        createdAt = 1,
                        updatedAt = 1,
                    )
                }
            }
            val splits = mutableListOf<Set<Pair<Long, String>>>()
            coEvery { tracker.separateSources(any(), any()) } answers {
                val scope = firstArg<Set<Pair<Long, String>>>()
                splits += scope
                scope.forEach { (source, url) -> workBySource[CrossSourceRecordKey(source, url)] = "detached" }
                Unit
            }
            val sync = mockk<ConfirmedGroupJoinSynchronizer>()
            val lifecycle = exh.recs.matching.GroupTrackingLifecycle(read, primaries, lazy { sync }, lazy { tracker })
            val service = GroupUndoService(read, primaries, restore, inTransaction = { it() })
            val action = GroupJoinAction(
                read, restore, tracker, lazy { sync }, lazy { service }, lazy { confirmationOwner },
                now = { 42L },
                undoLifecycle = lazy { lifecycle },
                overlapIdentity = lazy { identity },
                overlapResolver = lazy { CrossSourceIdentityAuthorizationResolver(decisions) },
                overlapPrimaries = lazy { primaries },
                overlapPreferences = lazy { prefs },
                overlapTransaction = { it() },
            )
            val candidate = checkNotNull(finder(original, decisions = decisions).find(origin))
                .all.single { it.groupId == "a" }
            val saved = action.saveChoice(origin, candidate) as GroupJoinResult.Saved
            val setup = PendingGroupTracking(saved, null).localSetup
            assertTrue(setup.originOnly)
            assertEquals(saved.entryId, setup.workId)
            assertEquals(if (laterEdit == "pretracked") null else "shared", setup.existingWorkId)

            // The normal setup adds only the incoming source. Simulate its source write.
            workBySource[originKey] = "shared"
            if (laterEdit == "tracker") workBySource[peer.recordKey()] = "other-work"
            val elected = CrossSourceGroupPrimary("a", moved.source, moved.url, 43)
            if (laterEdit == "primary") repo.upsertCrossSourceGroupPrimary(elected)
            val currentPrimary = if (laterEdit == "primary timestamp") keptPrimary.copy(updatedAt = 43) else keptPrimary
            if (laterEdit == "primary timestamp") repo.upsertCrossSourceGroupPrimary(currentPrimary)
            val incomingDecision = CrossSourceIdentityDecisionPolicy.canonicalPair(originKey, keep.recordKey())
            assertTrue(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(decisions.await(incomingDecision)))

            val outcome = action.undo(saved.entryId)
            if (laterEdit in setOf("none", "pretracked", "primary timestamp")) {
                assertEquals(GroupUndoResult.RESTORED, outcome.result)
                assertEquals(original.toSet(), read.awaitAll().toSet())
                assertEquals(currentPrimary, primaries.awaitByGroupId("a"))
                assertEquals(donorPrimary, primaries.awaitByGroupId("b"))
                assertEquals(bridge, decisions.await(bridge.pair))
                assertEquals(priorPair, decisions.await(priorPair.pair))
                assertFalse(CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(decisions.await(incomingDecision)))
                assertEquals(beforeKeys, workBySource.filterKeys { it in beforeKeys }.filterValues { it == "shared" }.keys)
                assertEquals(
                    if (laterEdit == "pretracked") emptyList() else listOf(setOf(origin.source to origin.url)),
                    splits,
                )
            } else {
                assertEquals(GroupUndoResult.CONFLICT, outcome.result, laterEdit)
                assertEquals(saved.members, read.awaitByGroupId("a").toSet())
                assertTrue(splits.isEmpty())
                if (laterEdit == "primary") assertEquals(elected, primaries.awaitByGroupId("a"))
            }
            verify { sync wasNot Called }
        }
    }

    private fun confirmed(a: CrossSourceMangaLink, b: CrossSourceMangaLink): CrossSourceIdentityDecision =
        CrossSourceIdentityDecisionPolicy.userDecision(
            CrossSourceIdentityDecisionPolicy.canonicalPair(a.recordKey(), b.recordKey()),
            CrossSourceIdentityDecisionValue.USER_CONFIRMED,
            null,
            1,
        )

    private class JoinFixture(
        val action: GroupJoinAction,
        val links: GetCrossSourceMangaLinks,
        val restore: RestoreCrossSourceGroupState,
        val synchronizer: ConfirmedGroupJoinSynchronizer,
        val confirmations: GroupJoinConfirmations,
        val tracker: LocalTrackerRepository,
        val replaceMembers: (List<CrossSourceMangaLink>) -> Unit,
    )

    private fun join(links: List<CrossSourceMangaLink>): JoinFixture {
        var current = links
        val reader = mockk<GetCrossSourceMangaLinks>()
        coEvery { reader.awaitAll() } answers { current }
        coEvery { reader.awaitBySourceUrl(any(), any()) } answers { current.singleOrNull { it.source == firstArg() && it.url == secondArg() } }
        coEvery { reader.awaitByGroupId(any()) } answers { current.filter { it.groupId == firstArg<String>() } }
        val restore = mockk<RestoreCrossSourceGroupState>(relaxed = true)
        coEvery { restore.await(any(), any(), any(), any()) } answers {
            val deletes = secondArg<List<Pair<Long, String>>>()
            current = current.filterNot { (it.source to it.url) in deletes } + firstArg<List<CrossSourceMangaLink>>()
        }
        val tracker = mockk<LocalTrackerRepository>(relaxed = true)
        val synchronizer = mockk<ConfirmedGroupJoinSynchronizer>()
        coEvery { synchronizer.join(any(), any(), any()) } returns ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
        val primaries = mockk<GetCrossSourceGroupPrimary>()
        coEvery { primaries.awaitByGroupId(any()) } returns null
        val undo = GroupUndoService(reader, primaries, restore, inTransaction = { it() })
        val lifecycle = exh.recs.matching.GroupTrackingLifecycle(reader, primaries, lazy { synchronizer }, lazy { tracker }) { 42L }
        val confirmations = mockk<GroupJoinConfirmations>(relaxed = true)
        coEvery { confirmations.rejectedAmong(any(), any()) } returns emptyList()
        val action = GroupJoinAction(
            reader,
            restore,
            tracker,
            lazy { synchronizer },
            lazy { undo },
            lazy { confirmations },
            now = { 42L },
            undoLifecycle = lazy { lifecycle },
        )
        return JoinFixture(action, reader, restore, synchronizer, confirmations, tracker) { current = it }
    }

    @Test
    fun `automatic exact name preserves punctuation accents and ambiguity`() {
        val primary = "g1" to "  The Café: Story "
        assertEquals(primary, uniqueExactGroup("the\tcafé:   STORY", listOf(primary)))
        assertNull(uniqueExactGroup("the cafe: story", listOf(primary)))
        assertNull(uniqueExactGroup("the café story", listOf(primary)))
        assertNull(uniqueExactGroup("the café: stor", listOf(primary)))
        assertNull(uniqueExactGroup("the\u00a0café: story", listOf(primary)))
        assertEquals(primary, uniqueExactGroup("the café: story", listOf(primary, "g1" to "THE CAFÉ: STORY")))
        assertNull(uniqueExactGroup("the café: story", listOf(primary, "g1" to "THE CAFÉ: STORY", "g2" to "the café: story")))
    }

    private fun confirmation(first: CrossSourceRecordKey, second: CrossSourceRecordKey) =
        CrossSourceIdentityDecisionPolicy.userDecision(
            CrossSourceIdentityDecisionPolicy.canonicalPair(first, second),
            CrossSourceIdentityDecisionValue.USER_CONFIRMED,
            previous = null,
            timestamp = 1L,
        )

    // KMK v0.9.0 (maintainer decision 2026-12-01): an exact title in exactly one group joins it again, confirming the group
    // under the join's own undo entry. A saved Not the same manga decision still stops it.
    @Test
    fun `title-only match joins and confirms under the join while Not the same manga stops it`() = runTest {
        val peers = listOf(link("g1", 1L, "/a", "Hero"), link("g1", 2L, "/b", "Alias"))
        val f = join(peers)
        val candidate = manga(9L, "/candidate", "Hero").copy(id = 42L, initialized = true)
        val getManga = mockk<GetManga>()
        coEvery { getManga.await(candidate.id) } returns candidate
        coEvery { getManga.await(any<Collection<Long>>()) } returns listOf(candidate)
        coEvery { f.tracker.getWorkIdBySourceUrl(any(), any()) } returns null
        coEvery { f.synchronizer.resumeTitleMatchedLocalJoin(any(), any(), any(), any(), any()) } returns
            ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
        val decisions = FakeTasteRepository()
        val identity = lazy { CrossSourceIdentityAuthorizationResolver(GetCrossSourceIdentityDecisions(decisions)) }
        val auto = AutomaticExactNameGroupJoin(SourcePreferences(FakePreferenceStore()), getManga, f.links, f.tracker, f.action, identity) {
            listOf("g1" to "Hero")
        }

        val notSame = CrossSourceIdentityDecisionPolicy.canonicalPair(candidate.recordKey(), peers[1].recordKey())
        coEvery { f.confirmations.rejectedAmong(any(), any()) } returns listOf(notSame)
        assertTrue(auto.onCandidatesFound(listOf(candidate)).isEmpty())
        assertNull(auto.onMangaOpened(candidate.id))
        assertNull(f.links.awaitBySourceUrl(candidate.source, candidate.url))
        coVerify(exactly = 0) { f.synchronizer.resumeTitleMatchedLocalJoin(any(), any(), any(), any(), any()) }

        coEvery { f.confirmations.rejectedAmong(any(), any()) } returns emptyList()
        val joined = auto.onCandidatesFound(listOf(candidate)).single()
        assertEquals("g1", joined.groupId)
        assertEquals("g1", f.links.awaitBySourceUrl(candidate.source, candidate.url)?.groupId)
        coVerify(exactly = 1) {
            f.synchronizer.resumeTitleMatchedLocalJoin(eq("g1"), eq(candidate.source to candidate.url), eq(joined.entryId), any(), any())
        }
        coVerify(exactly = 0) { f.synchronizer.resumeConfirmedLocalJoin(any(), any(), any(), any()) }
    }

    @Test
    fun `automatic join writes once and real Undo prevents a reopen from joining again`() = runTest {
        val peers = listOf(link("g1", 1L, "/a", "Hero!"), link("g1", 2L, "/b", "Alias"))
        val f = join(peers)
        val candidate = manga(9L, "/candidate", "hero!").copy(id = 42L, initialized = true)
        val getManga = mockk<GetManga>()
        var stored = candidate.copy(initialized = false)
        coEvery { getManga.await(candidate.id) } answers { stored }
        coEvery { f.tracker.getWorkIdBySourceUrl(any(), any()) } returns null
        coEvery { f.synchronizer.resumeConfirmedLocalJoin(any(), any(), any(), any()) } returns
            ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
        val decisions = FakeTasteRepository()
        val first = confirmation(candidate.recordKey(), peers[0].recordKey())
        val bridge = confirmation(peers[0].recordKey(), peers[1].recordKey())
        decisions.upsertCrossSourceIdentityDecisions(listOf(first, bridge))
        val identity = lazy { CrossSourceIdentityAuthorizationResolver(GetCrossSourceIdentityDecisions(decisions)) }
        val preferences = SourcePreferences(FakePreferenceStore())
        var lookups = 0
        val auto = AutomaticExactNameGroupJoin(preferences, getManga, f.links, f.tracker, f.action, identity) {
            lookups++
            listOf("g1" to "Hero!")
        }

        assertNull(auto.onMangaOpened(candidate.id))
        assertEquals(0, lookups)
        stored = candidate
        val joined = auto.onMangaOpened(candidate.id) as AutomaticExactNameGroupJoin.Joined
        assertEquals("Hero!", joined.title)
        assertEquals("g1", f.links.awaitBySourceUrl(candidate.source, candidate.url)?.groupId)
        assertNull(auto.onMangaOpened(candidate.id))
        var reversals = 0
        coEvery { f.confirmations.reverseForAction(joined.entryId, requireComplete = true) } answers {
            if (++reversals == 1) error("Interrupted follow-up")
            emptyList()
        }
        assertEquals(GroupUndoResult.MEMBERSHIP_RESTORED, auto.undo(joined.entryId).result)
        assertNull(f.links.awaitBySourceUrl(candidate.source, candidate.url))
        assertNull(auto.onMangaOpened(candidate.id))
        assertEquals(GroupUndoResult.RESTORED, auto.undo(joined.entryId).result)
        assertEquals(setOf(first, bridge), decisions.getAllCrossSourceIdentityDecisions().toSet())
        assertEquals(1, lookups)
        coVerify(exactly = 1) { f.synchronizer.resumeConfirmedLocalJoin(any(), any(), any(), any()) }
        coVerify(exactly = 0) { f.links.awaitAll() }

        // A picker can still be visible when the same automatic write wins the lock first.
        val standalonePreferences = SourcePreferences(FakePreferenceStore())
        val secondOpen = AutomaticExactNameGroupJoin(standalonePreferences, getManga, f.links, f.tracker, f.action, identity) {
            listOf("g1" to "Hero!")
        }
        assertTrue(secondOpen.onMangaOpened(candidate.id) != null)
        assertTrue(f.action.keepOnItsOwn(candidate, standalonePreferences))
        assertNull(f.links.awaitBySourceUrl(candidate.source, candidate.url))
        assertNull(secondOpen.onMangaOpened(candidate.id))
    }

    @Test
    fun `automatic join honors opt out rejection kept apart and independent tracking before writing`() = runTest {
        val peers = listOf(link("g1", 1L, "/a", "Hero"), link("g1", 2L, "/b", "Alias"))
        val f = join(peers)
        val candidate = manga(9L, "/candidate", "Hero").copy(id = 42L, initialized = true)
        val getManga = mockk<GetManga>()
        coEvery { getManga.await(candidate.id) } returns candidate
        coEvery { getManga.await(any<Collection<Long>>()) } returns listOf(candidate)
        coEvery { f.tracker.getWorkIdBySourceUrl(any(), any()) } returns null
        val preferences = SourcePreferences(FakePreferenceStore())
        val decisions = FakeTasteRepository()
        val origin = candidate.recordKey()
        val peer = peers[0].recordKey()
        decisions.upsertCrossSourceIdentityDecisions(listOf(confirmation(origin, peer), confirmation(peer, peers[1].recordKey())))
        val identity = lazy { CrossSourceIdentityAuthorizationResolver(GetCrossSourceIdentityDecisions(decisions)) }
        val auto = AutomaticExactNameGroupJoin(preferences, getManga, f.links, f.tracker, f.action, identity) { listOf("g1" to "Hero") }

        preferences.automaticExactNameGroupJoinEnabled().set(false)
        assertNull(auto.onMangaOpened(candidate.id))
        coVerify(exactly = 0) { getManga.await(any<Long>()) }

        preferences.automaticExactNameGroupJoinEnabled().set(true)
        val rejection = CrossSourceIdentityPair(peer, origin)
        coEvery { f.confirmations.rejectedAmong(any(), any()) } returns listOf(rejection)
        assertNull(auto.onMangaOpened(candidate.id))

        coEvery { f.confirmations.rejectedAmong(any(), any()) } returns emptyList()
        preferences.sameNameGroupsKeptApart().set(setOf("g1,former-peer"))
        assertNull(auto.onMangaOpened(candidate.id))
        assertTrue(auto.onCandidatesFound(listOf(candidate)).isEmpty())
        preferences.sameNameGroupsKeptApart().set(emptySet())

        coEvery { getManga.await(candidate.id) } returns candidate.copy(source = peers.first().source)
        assertNull(auto.onMangaOpened(candidate.id))
        coEvery { getManga.await(candidate.id) } returns candidate

        coEvery { f.tracker.getWorkIdBySourceUrl(1L, "/a") } returns "known-work"
        coEvery { f.tracker.getWorkIdBySourceUrl(candidate.source, candidate.url) } returns "independent-work"
        assertNull(auto.onMangaOpened(candidate.id))
        coVerify(exactly = 0) { f.restore.await(any(), any(), any(), any()) }
    }

    @Test
    fun `settled feed uses persisted titles and limits the work and undo entries in a flood`() = runTest {
        val names = (1..20).map { "g$it" to "Title $it" }
        val ambiguous = listOf("ambiguous-a" to "Ambiguous", "ambiguous-b" to "Ambiguous")
        val peers = (names + ambiguous).flatMapIndexed { index, (group, title) ->
            listOf(link(group, 1L, "/peer$index", title), link(group, 2L, "/peer$index", title))
        }
        val stored = (listOf("Ambiguous") + names.map { it.second }).mapIndexed { index, title ->
            manga(9L, "/candidate$index", title).copy(id = 100L + index)
        }
        val f = join(peers)
        val getManga = mockk<GetManga>()
        coEvery { getManga.await(any<Collection<Long>>()) } returns stored
        coEvery { f.tracker.getWorkIdBySourceUrl(any(), any()) } returns null
        coEvery { f.synchronizer.resumeTitleMatchedLocalJoin(any(), any(), any(), any(), any()) } returns
            ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
        val identity = lazy { CrossSourceIdentityAuthorizationResolver(GetCrossSourceIdentityDecisions(FakeTasteRepository())) }
        val preferences = SourcePreferences(FakePreferenceStore())
        var snapshots = 0
        val auto = AutomaticExactNameGroupJoin(preferences, getManga, f.links, f.tracker, f.action, identity) {
            snapshots++
            names + ambiguous
        }
        val displayed = stored.map { it.copy(ogTitle = "Outdated cached title") }

        preferences.automaticExactNameGroupJoinEnabled().set(false)
        assertTrue(auto.onCandidatesFound(displayed).isEmpty())
        assertEquals(0, snapshots)
        preferences.automaticExactNameGroupJoinEnabled().set(true)
        assertTrue(auto.onCandidatesFound(displayed, isCurrent = { false }).isEmpty())
        assertEquals(0, snapshots)

        val joined = auto.onCandidatesFound(displayed + displayed)
        assertEquals(names.take(FOR_YOU_AUTO_GROUP_LIMIT).map { it.first }, joined.map { it.groupId })
        assertEquals(1, snapshots)
        coVerify(exactly = 1) { getManga.await(stored.map { it.id }) }
        coVerify(exactly = 0) { f.links.awaitAll() }
        assertNull(f.links.awaitBySourceUrl(stored.first().source, stored.first().url))
        assertNull(f.links.awaitBySourceUrl(stored.last().source, stored.last().url))

        val original = stored[1]
        assertEquals(GroupUndoResult.RESTORED, auto.undo(joined.first().entryId).result)
        assertTrue(auto.onCandidatesFound(listOf(original)).isEmpty())
        assertNull(f.links.awaitBySourceUrl(original.source, original.url))
    }

    @Test
    fun onlyCompletedTrackedAutomaticJoinsNotifyOnceWithBothGuards() = runTest {
        for (mode in listOf("feed", "open", "partial", "untracked", "excluded", "evaluation", "unconfirmed", "stale", "separate")) {
            val peers = listOf(link("g1", 1L, "/a", "Hero"), link("g1", 2L, "/b", "Alias"))
            val f = join(peers)
            val candidate = manga(9L, "/candidate", "Hero").copy(id = 42L, initialized = true)
            val get = mockk<GetManga>()
            coEvery { get.await(candidate.id) } returns candidate
            coEvery { get.await(any<Collection<Long>>()) } returns listOf(candidate)
            val resolver = mockk<CrossSourceIdentityAuthorizationResolver>()
            var shared = false
            coEvery { resolver.confirmedGroupMembers(any(), any(), any()) } answers {
                if (shared && mode != "unconfirmed") thirdArg<List<CrossSourceMangaLink>>() else emptyList()
            }
            coEvery { f.tracker.getWorkIdBySourceUrl(any(), any()) } answers {
                if (shared && mode != "untracked") "shared" else null
            }
            coEvery { f.tracker.isLocalTrackingExcluded(any(), any()) } returns (mode == "excluded")
            coEvery { f.synchronizer.resumeTitleMatchedLocalJoin(any(), any(), any(), any(), any()) } coAnswers {
                shared = true
                ConfirmedGroupJoinSynchronizer.JoinOutcome(mode != "partial")
            }
            val queued = mutableListOf<Triple<Long, String, String>>()
            val preferences = SourcePreferences(FakePreferenceStore())
            preferences.automaticExactNameGroupJoinEnabled().set(true)
            preferences.evaluationMode().set(mode == "evaluation")
            preferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().set(mode != "separate")
            val auto = AutomaticExactNameGroupJoin(
                preferences,
                get,
                f.links,
                f.tracker,
                f.action,
                lazy { resolver },
                enqueue = { id, work, link -> queued += Triple(id, work, link.groupId) },
            ) { listOf("g1" to "Hero") }
            if (mode == "open") {
                assertTrue(auto.onMangaOpened(candidate.id) is AutomaticExactNameGroupJoin.Joined)
            } else {
                assertEquals(1, auto.onCandidatesFound(listOf(candidate, candidate)) { mode != "stale" || !shared }.size)
            }
            assertTrue(auto.onCandidatesFound(listOf(candidate)).isEmpty())
            val expected = if (mode == "feed" || mode == "open") listOf(Triple(42L, "shared", "g1")) else emptyList()
            assertEquals(expected, queued, mode)
        }
    }

    private class SingleJoinFixture(
        join: JoinFixture,
        val manga: Manga,
        groupFinder: Lazy<GroupMatchFinder> = lazy { mockk() },
    ) {
        val choice = GroupChoice("g1", "Hero", listOf("Hero"), 1, null, null, false)
        val start = mockk<StartLocalTracking>()
        val model: TrackInfoDialogHomeScreen.Model
        val preferences = SourcePreferences(FakePreferenceStore())

        init {
            val getManga = mockk<GetManga>()
            coEvery { getManga.await(manga.id) } returns manga
            val getTracks = mockk<GetTracks>()
            every { getTracks.subscribe(manga.id) } returns emptyFlow()
            val refreshTracks = mockk<RefreshTracks>()
            coEvery { refreshTracks.await(manga.id) } returns emptyList()
            preferences.automaticLocalTrackingStatusInferenceEnabled().set(false)
            preferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().set(false)
            coEvery { join.tracker.getWorkIdBySourceUrl(manga.source, manga.url) } returns null
            every { join.tracker.observeWorkIdBySourceUrl(manga.source, manga.url) } returns emptyFlow()
            every { join.tracker.getAllWorksAsFlow() } returns emptyFlow()
            model = TrackInfoDialogHomeScreen.Model(
                mangaId = manga.id,
                sourceId = manga.source,
                getTracks = getTracks,
                trackerManager = mockk(),
                trackPreferences = eu.kanade.domain.track.service.TrackPreferences(FakePreferenceStore()),
                sourceManager = mockk(),
                localTrackerRepository = join.tracker,
                getHistory = mockk(),
                getChapter = mockk(),
                getChaptersByMangaId = mockk(),
                sourcePreferences = preferences,
                confirmedMangaGroupTargets = mockk(),
                recordLocalTrackedChapterProgress = mockk(relaxUnitFun = true),
                startLocalTracking = start,
                groupMatchFinder = groupFinder,
                groupJoinAction = lazy { join.action },
                application = mockk(),
                getMangaById = getManga,
                refreshTracks = lazy { refreshTracks },
            )
        }
    }

    @Test
    fun unavailableSingleJoinOffersStandaloneOnlyAfterExplicitConsent() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val f = join(emptyList())
            val manga = manga(9L, "/x", "Hero")
            val single = SingleJoinFixture(f, manga, lazy { finder(emptyList(), readLinks = f.links::awaitAll) })
            val status = LocalTrackedWorkStatus.READING
            coEvery { single.start.start(manga, status) } returns Unit

            single.model.addToGroup(single.choice)
            runCurrent()
            assertTrue(single.model.state.value.showUnavailableGroupDialog)
            assertNull(single.model.state.value.groupPicker)
            assertFalse(single.model.state.value.showLocalStatusDialog)

            single.model.dismissGroupPicker()
            runCurrent()
            assertFalse(single.model.state.value.showUnavailableGroupDialog)
            assertFalse(single.model.state.value.showLocalStatusDialog)
            coVerify(exactly = 0) { single.start.start(any(), any()) }

            single.model.addToGroup(single.choice)
            runCurrent()
            assertTrue(single.model.state.value.showUnavailableGroupDialog)
            single.model.trackOnItsOwn()
            runCurrent()
            assertFalse(single.model.state.value.showUnavailableGroupDialog)
            assertTrue(single.model.state.value.showLocalStatusDialog)
            coVerify(exactly = 0) { single.start.start(any(), any()) }

            single.model.dismissLocalStatusDialog()
            runCurrent()
            assertTrue(single.preferences.automaticExactNameGroupJoinExclusions().get().isEmpty())
            coVerify(exactly = 0) { single.start.start(any(), any()) }

            single.model.trackOnItsOwn()
            runCurrent()
            single.model.setLocalTrackingStatus(status)
            runCurrent()
            assertEquals(1, single.preferences.automaticExactNameGroupJoinExclusions().get().size)
            coVerify(exactly = 1) { single.start.start(manga, status) }
            coVerify(exactly = 0) { f.restore.await(any(), any(), any(), any()) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun unavailableSingleJoinRefreshesSurvivingGroupsWithoutOfferingStandaloneForExistingMembership() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val other = link("surviving", 2L, "/other", "Hero")
            val f = join(listOf(other))
            val manga = manga(9L, "/x", "Hero")
            val single = SingleJoinFixture(f, manga, lazy { finder(emptyList(), readLinks = f.links::awaitAll) })

            single.model.addToGroup(single.choice)
            runCurrent()
            assertEquals("surviving", single.model.state.value.groupPicker?.exact?.single()?.groupId)
            assertFalse(single.model.state.value.showUnavailableGroupDialog)

            f.replaceMembers(listOf(other, link("surviving", manga.source, manga.url, manga.title)))
            single.model.addToGroup(single.choice)
            runCurrent()
            assertNull(single.model.state.value.groupPicker)
            assertFalse(single.model.state.value.showUnavailableGroupDialog)
            assertFalse(single.model.state.value.showLocalStatusDialog)
            coVerify(exactly = 0) { single.start.start(any(), any()) }
            coVerify(exactly = 0) { f.restore.await(any(), any(), any(), any()) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun singleJoinSavesOnceAndFencesConcurrentRetryAndUndo() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val f = join(listOf(link("g1", 1L, "/a", "Hero")))
            val single = SingleJoinFixture(f, manga(9L, "/x", "Hero"))
            coEvery { single.start.publishNewLinks(any()) } returns Unit
            val retry = CompletableDeferred<ConfirmedGroupJoinSynchronizer.JoinOutcome>()
            var attempts = 0
            coEvery { f.synchronizer.resumeJoinForLocalTracking(any(), any(), any(), any(), any()) } coAnswers {
                if (++attempts == 1) ConfirmedGroupJoinSynchronizer.JoinOutcome(false) else retry.await()
            }

            single.model.addToGroup(single.choice)
            runCurrent()
            val notice = requireNotNull(single.model.state.value.groupNotice)
            val pending = requireNotNull(notice.pendingSetup)
            assertEquals(notice.entryId, GroupUndoJournal.snapshot().single().id)
            assertFalse(single.model.state.value.isLocalTrackingActionInProgress)

            single.model.retryGroupSetup()
            runCurrent()
            assertTrue(single.model.state.value.isLocalTrackingActionInProgress)
            single.model.retryGroupSetup()
            single.model.undoGroupAdd()
            single.model.addToGroup(single.choice)
            runCurrent()
            assertSame(pending, single.model.state.value.groupNotice?.pendingSetup)
            assertEquals(2, attempts)

            // Sharing successfully attached the existing group work.
            coEvery { f.tracker.getWorkIdBySourceUrl(9L, "/x") } returns "shared"
            coVerify(exactly = 0) { single.start.publishNewLinks(any()) }
            retry.complete(ConfirmedGroupJoinSynchronizer.JoinOutcome(true))
            runCurrent()
            coVerify(exactly = 1) { single.start.publishNewLinks(pending.localSetup) }
            assertEquals(notice.entryId, single.model.state.value.groupNotice?.entryId)
            assertNull(single.model.state.value.groupNotice?.pendingSetup)
            assertFalse(single.model.state.value.isLocalTrackingActionInProgress)
            coVerify(exactly = 1) { f.restore.await(any(), any(), any(), any()) }
            coVerify(exactly = 2) {
                f.synchronizer.resumeJoinForLocalTracking("g1", 9L to "/x", notice.entryId, pending.saved.sharing, any())
            }
            coVerify(exactly = 0) { single.start.completeBatchSetup(any(), any(), any(), any()) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun singleJoinKeepsManualStatusAndLocalCheckpointAcrossFailure() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val f = join(listOf(link("g1", 1L, "/a", "Hero")))
            val single = SingleJoinFixture(f, manga(9L, "/x", "Hero"))
            val status = LocalTrackedWorkStatus.ON_HOLD
            coEvery { f.synchronizer.resumeJoinForLocalTracking(any(), any(), any(), any(), any()) } returns
                ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
            coEvery { single.start.completeBatchSetup(single.manga, null, any(), any()) } returns
                StartLocalTracking.BatchSetupResult.NEEDS_STATUS

            single.model.addToGroup(single.choice)
            runCurrent()
            val pending = requireNotNull(single.model.state.value.groupNotice?.pendingSetup)
            assertTrue(single.model.state.value.showGroupSetupStatusDialog)
            single.model.dismissLocalStatusDialog()
            assertFalse(single.model.state.value.showGroupSetupStatusDialog)
            assertSame(pending, single.model.state.value.groupNotice?.pendingSetup)
            coVerify(exactly = 0) { single.start.completeBatchSetup(single.manga, status, any(), any()) }

            single.model.retryGroupSetup()
            runCurrent()
            assertTrue(single.model.state.value.showGroupSetupStatusDialog)
            coEvery { single.start.completeBatchSetup(single.manga, status, pending.localSetup, any()) } coAnswers {
                // Local setup attached a work before failing during a later step.
                coEvery { f.tracker.getWorkIdBySourceUrl(9L, "/x") } returns "attached"
                throw IllegalStateException("local setup failed")
            }
            single.model.retryGroupSetup(status)
            runCurrent()
            assertFalse(single.model.state.value.showGroupSetupStatusDialog)
            assertEquals(status, single.model.state.value.groupNotice?.pendingSetup?.status)
            assertSame(pending.localSetup, single.model.state.value.groupNotice?.pendingSetup?.localSetup)

            coEvery { single.start.completeBatchSetup(single.manga, status, pending.localSetup, any()) } returns
                StartLocalTracking.BatchSetupResult.COMPLETE
            single.model.retryGroupSetup()
            runCurrent()
            assertEquals(pending.saved.entryId, single.model.state.value.groupNotice?.entryId)
            assertNull(single.model.state.value.groupNotice?.pendingSetup)
            coVerify(exactly = 2) { single.start.completeBatchSetup(single.manga, status, pending.localSetup, any()) }
            coVerify(exactly = 1) { f.synchronizer.resumeJoinForLocalTracking(any(), any(), any(), any(), any()) }
            coVerify(exactly = 1) { f.restore.await(any(), any(), any(), any()) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun singleJoinRejectsAStatusAnswerForStaleMembership() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val original = link("g1", 1L, "/a", "Hero")
            val f = join(listOf(original))
            val single = SingleJoinFixture(f, manga(9L, "/x", "Hero"))
            val status = LocalTrackedWorkStatus.READING
            coEvery { f.synchronizer.resumeJoinForLocalTracking(any(), any(), any(), any(), any()) } returns
                ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
            coEvery { single.start.completeBatchSetup(single.manga, null, any(), any()) } returns
                StartLocalTracking.BatchSetupResult.NEEDS_STATUS
            coEvery { single.start.completeBatchSetup(single.manga, status, any(), any()) } coAnswers {
                val isCurrent = arg<suspend () -> Boolean>(3)
                assertFalse(GroupTrackingMembershipCoordinator.withMembershipLock(isCurrent))
                StartLocalTracking.BatchSetupResult.MEMBERSHIP_CHANGED
            }

            single.model.addToGroup(single.choice)
            runCurrent()
            val pending = requireNotNull(single.model.state.value.groupNotice?.pendingSetup)
            assertTrue(single.model.state.value.showGroupSetupStatusDialog)
            f.replaceMembers(listOf(original, pending.saved.link.copy(groupId = "moved")))
            single.model.retryGroupSetup(status)
            runCurrent()
            assertTrue(single.model.state.value.groupNotice?.membershipChanged == true)
            assertNull(single.model.state.value.groupNotice?.pendingSetup)
            assertFalse(single.model.state.value.showGroupSetupStatusDialog)
            single.model.retryGroupSetup()
            runCurrent()
            coVerify(exactly = 1) { single.start.completeBatchSetup(single.manga, status, pending.localSetup, any()) }
            coVerify(exactly = 1) { f.synchronizer.resumeJoinForLocalTracking(any(), any(), any(), any(), any()) }
            coVerify(exactly = 1) { f.restore.await(any(), any(), any(), any()) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun singleJoinUndoClearsIncompleteSetup() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val f = join(listOf(link("g1", 1L, "/a", "Hero")))
            val single = SingleJoinFixture(f, manga(9L, "/x", "Hero"))
            coEvery { f.synchronizer.resumeJoinForLocalTracking(any(), any(), any(), any(), any()) } returns
                ConfirmedGroupJoinSynchronizer.JoinOutcome(false)

            single.model.addToGroup(single.choice)
            runCurrent()
            val pending = requireNotNull(single.model.state.value.groupNotice?.pendingSetup)
            single.model.undoGroupAdd()
            runCurrent()
            assertNull(single.model.state.value.groupNotice)
            assertTrue(GroupUndoJournal.snapshot().isEmpty())
            single.model.retryGroupSetup()
            runCurrent()

            assertEquals(GroupJoinResult.Unavailable, f.action.resume(pending.saved))
            coVerify(exactly = 1) { f.synchronizer.resumeJoinForLocalTracking(any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { single.start.completeBatchSetup(any(), any(), any(), any()) }
            coVerify { f.confirmations.reverseForAction(pending.saved.entryId, requireComplete = true) }
            coVerify { f.tracker.separateSources(setOf(9L to "/x"), 42L) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun retryUsesSavedMembershipAndOriginalUndoId() = runTest {
        val f = join(listOf(link("g1", 1L, "/a", "Hero")))
        val saved = f.action.save(manga(9L, "/x", "Hero"), "g1") as GroupJoinResult.Saved
        coEvery { f.synchronizer.resumeJoin("g1", 9L to "/x", saved.entryId, saved.sharing, any()) } returnsMany
            listOf(ConfirmedGroupJoinSynchronizer.JoinOutcome(false), ConfirmedGroupJoinSynchronizer.JoinOutcome(true))

        assertEquals(GroupJoinResult.Added(saved.entryId, false), f.action.resume(saved))
        assertEquals(GroupJoinResult.Added(saved.entryId, true), f.action.resume(saved))
        assertEquals(saved.entryId, GroupUndoJournal.snapshot().single().id)
        coVerify(exactly = 1) { f.restore.await(any(), any(), any(), any()) }
        coVerify(exactly = 0) { f.synchronizer.join(any(), any(), any()) }
    }

    @Test
    fun retryRefusesMovedAndRejoinedRows() = runTest {
        val original = link("g1", 1L, "/a", "Hero")
        val f = join(listOf(original))
        val saved = f.action.save(manga(9L, "/x", "Hero"), "g1") as GroupJoinResult.Saved
        f.replaceMembers(listOf(original, saved.link.copy(groupId = "g2")))
        assertEquals(GroupJoinResult.Unavailable, f.action.resume(saved))
        f.replaceMembers(listOf(original, saved.link.copy(createdAt = 43L, updatedAt = 43L)))
        assertEquals(GroupJoinResult.Unavailable, f.action.resume(saved))
        coVerify(exactly = 0) { f.synchronizer.resumeJoin(any(), any(), any(), any(), any()) }
        coVerify(exactly = 1) { f.restore.await(any(), any(), any(), any()) }
    }

    @Test
    fun `add to group links the manga, records one undo and runs the group join`() = runTest {
        val f = join(listOf(link("g1", 1L, "/a", "Hero")))
        val linked = slot<List<CrossSourceMangaLink>>()
        coEvery { f.restore.await(capture(linked), any(), any(), any()) } returns Unit

        val added = f.action.add(manga(9L, "/x", "Hero"), "g1") as GroupJoinResult.Added
        val id = added.entryId

        assertTrue(added.sharingComplete)
        assertEquals(CrossSourceMangaLink(9L, "/x", "g1", "Hero", 42L, 42L), linked.captured.single())
        assertEquals(id, GroupUndoJournal.snapshot().single().id)
        coVerify { f.synchronizer.join("g1", listOf(9L to "/x"), id) }
    }

    @Test
    fun `add does nothing when the manga is already grouped or the group is gone`() = runTest {
        val f = join(listOf(link("g1", 9L, "/x", "Hero")))
        assertEquals(GroupJoinResult.Unavailable, f.action.add(manga(9L, "/x", "Hero"), "g1"))
        assertEquals(GroupJoinResult.Unavailable, join(listOf(link("g1", 1L, "/a", "Hero"))).action.add(manga(9L, "/x", "Hero"), "g2"))
    }

    @Test
    fun `add refuses a group holding a title marked not the same manga`() = runTest {
        val f = join(listOf(link("g1", 1L, "/a", "Hero")))
        coEvery { f.confirmations.rejectedAmong(any(), any()) } returns
            listOf(CrossSourceIdentityPair(CrossSourceRecordKey(1L, "/a"), CrossSourceRecordKey(9L, "/x")))

        assertEquals(GroupJoinResult.Rejected, f.action.add(manga(9L, "/x", "Hero"), "g1"))
        coVerify(exactly = 0) { f.restore.await(any(), any(), any(), any()) }
        assertTrue(GroupUndoJournal.snapshot().isEmpty())
    }

    @Test
    fun `a failed decision read leaves the group and journal untouched`() = runTest {
        val f = join(listOf(link("g1", 1L, "/a", "Hero")))
        coEvery { f.confirmations.rejectedAmong(any(), any()) } throws IllegalStateException("read failed")
        val failure = runCatching { f.action.add(manga(9L, "/x", "Hero"), "g1") }.exceptionOrNull()
        assertEquals("read failed", failure?.message)
        coVerify(exactly = 0) { f.restore.await(any(), any(), any(), any()) }
        coVerify(exactly = 0) { f.synchronizer.join(any(), any(), any()) }
        assertTrue(GroupUndoJournal.snapshot().isEmpty())
    }

    @Test
    fun `partial sharing keeps the undo id and reports incomplete sharing`() = runTest {
        val f = join(listOf(link("g1", 1L, "/a", "Hero")))
        coEvery { f.synchronizer.join(any(), any(), any()) } returns ConfirmedGroupJoinSynchronizer.JoinOutcome(false)
        val result = f.action.add(manga(9L, "/x", "Hero"), "g1")
        assertEquals(GroupJoinResult.Added(GroupUndoJournal.snapshot().single().id, false), result)
    }

    @Test
    fun `undo takes back the link and what joining confirmed, and separates the tracking`() = runTest {
        val f = join(listOf(link("g1", 1L, "/a", "Hero")))

        val saved = f.action.save(manga(9L, "/x", "Hero"), "g1") as GroupJoinResult.Saved
        assertEquals(GroupUndoResult.RESTORED, f.action.undo(saved.entryId).result)

        coVerify { f.confirmations.reverseForAction(saved.entryId, requireComplete = true) }
        coVerify { f.tracker.separateSources(setOf(9L to "/x"), 42L) }
    }
}
