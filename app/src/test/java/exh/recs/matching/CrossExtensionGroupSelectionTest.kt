package exh.recs.matching

import exh.util.FakeTasteRepository
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.ReplaceCrossSourceIdentityDecisions
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceMangaLink

class CrossExtensionGroupSelectionTest {
    private val repo = FakeTasteRepository()
    private val links = GetCrossSourceMangaLinks(repo)
    private val decisions = GetCrossSourceIdentityDecisions(repo)
    private val identity = CrossSourceIdentityDecisionController(decisions, ReplaceCrossSourceIdentityDecisions(repo))
    private val writer = CrossExtensionGroupSelection(links, identity, repo::upsertCrossSourceMangaLinks)
    private val origin = manga(1)
    private val other = manga(2)
    private val sibling = manga(3)

    private fun manga(source: Long) = Manga.create().copy(source = source, url = "/hero", ogTitle = "Hero")
    private fun link(manga: Manga, groupId: String) = CrossSourceMangaLink(manga.source, manga.url, groupId, manga.title, 1, 1)
    private fun pair(a: Manga, b: Manga) = CrossSourceIdentityDecisionPolicy.canonicalPair(a.recordKey(), b.recordKey())

    @Test
    fun `same label in two groups requires a merge before any confirmation or membership change`() = runTest {
        val before = listOf(link(origin, "g1"), link(other, "g2"), link(sibling, "g2"))
        repo.upsertCrossSourceMangaLinks(before)
        assertEquals(MatchGroupWrite.MERGE_REQUIRED, writer.apply(origin, listOf(other), listOf(other)))
        // Rating's protected, already-rated candidates cannot hide the conflict in the original selection.
        assertEquals(MatchGroupWrite.MERGE_REQUIRED, writer.apply(origin, listOf(other), emptyList()))
        assertEquals(before.toSet(), links.awaitAll().toSet())
        assertNull(decisions.await(pair(origin, other)))
    }

    @Test
    fun `a legacy sibling rejection blocks apply and join before either changes the origin`() = runTest {
        repo.upsertCrossSourceMangaLinks(listOf(link(other, "legacy"), link(sibling, "legacy")))
        identity.mutate(pair(origin, sibling), CrossSourceIdentityMutation.REJECT)
        assertEquals(MatchGroupWrite.REJECTED, writer.apply(origin, listOf(other), listOf(other)))
        assertEquals(MatchGroupWrite.REJECTED, writer.joinSuggested(origin, "legacy", listOf(other.recordKey(), sibling.recordKey())))
        assertNull(decisions.await(pair(origin, other)))
        assertNull(links.awaitBySourceUrl(origin.source, origin.url))
    }

    @Test
    fun `a stale suggestion cannot resurrect a group or move a newly grouped origin`() = runTest {
        assertEquals(MatchGroupWrite.STALE, writer.joinSuggested(origin, "gone", listOf(other.recordKey())))
        repo.upsertCrossSourceMangaLinks(listOf(link(sibling, "shown")))
        assertEquals(MatchGroupWrite.STALE, writer.joinSuggested(origin, "shown", listOf(other.recordKey())))
        val before = listOf(link(origin, "current"), link(other, "shown"), link(sibling, "shown"))
        repo.upsertCrossSourceMangaLinks(before)
        assertEquals(MatchGroupWrite.STALE, writer.joinSuggested(origin, "shown", listOf(other.recordKey())))
        assertEquals(MatchGroupWrite.ALREADY_JOINED, writer.joinSuggested(origin, "current", listOf(other.recordKey())))
        assertEquals(before.toSet(), links.awaitAll().toSet())
    }

    @Test
    fun `two internally confirmed islands in one legacy group cannot authorize each other`() = runTest {
        val third = manga(4)
        val fourth = manga(5)
        repo.upsertCrossSourceMangaLinks(listOf(other, sibling, third, fourth).map { link(it, "legacy") })
        identity.mutate(pair(other, sibling), CrossSourceIdentityMutation.CONFIRM)
        identity.mutate(pair(third, fourth), CrossSourceIdentityMutation.CONFIRM)
        assertEquals(MatchGroupWrite.REVIEW_REQUIRED, writer.apply(origin, listOf(other), listOf(other)))
        assertEquals(MatchGroupWrite.REVIEW_REQUIRED, writer.joinSuggested(origin, "legacy", listOf(other, sibling, third, fourth).map { it.recordKey() }))
        assertNull(links.awaitBySourceUrl(origin.source, origin.url))
        assertNull(decisions.await(pair(origin, other)))
    }

    @Test
    fun `an explicit group choice attaches to one member of a connected group`() = runTest {
        repo.upsertCrossSourceMangaLinks(listOf(link(other, "legacy"), link(sibling, "legacy")))
        identity.mutate(pair(other, sibling), CrossSourceIdentityMutation.CONFIRM)
        assertEquals(MatchGroupWrite.SAVED, writer.joinSuggested(origin, "legacy", listOf(other.recordKey(), sibling.recordKey())))
        val explicitEdges = listOf(other, sibling).count {
            CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(decisions.await(pair(origin, it)))
        }
        assertEquals(1, explicitEdges)
    }

    @Test
    fun `one existing group is reused without confirming legacy siblings by association`() = runTest {
        repo.upsertCrossSourceMangaLinks(listOf(link(other, "legacy"), link(sibling, "legacy")))
        assertEquals(MatchGroupWrite.REVIEW_REQUIRED, writer.apply(origin, listOf(other), listOf(other)))
        assertEquals(MatchGroupWrite.REVIEW_REQUIRED, writer.joinSuggested(origin, "legacy", listOf(other.recordKey(), sibling.recordKey())))
        assertNull(decisions.await(pair(origin, other)))
        identity.mutate(pair(other, sibling), CrossSourceIdentityMutation.CONFIRM)
        assertEquals(MatchGroupWrite.SAVED, writer.apply(origin, listOf(other), listOf(other)))
        assertEquals(3, links.awaitByGroupId("legacy").size)
        assertNull(decisions.await(pair(origin, sibling)))
    }
}
