package exh.recs.links

import exh.recs.links.SameNameGroupPlanner.GroupFacts
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

class SameNameGroupPlannerTest {

    private fun key(source: Long, url: String) = CrossSourceRecordKey(source, url)

    private fun group(
        id: String,
        label: String,
        vararg members: CrossSourceRecordKey,
        names: Set<String> = setOf(label),
        rated: Int = 0,
        createdAt: Long = 0L,
    ) = GroupFacts(id, label, names, members.toList(), rated, tracked = false, createdAt = createdAt)

    @Test
    fun `picker review shows only whole matching sets and preserves Keep apart`() {
        val groups = listOf(
            group("a", "Hero", names = setOf("Hero", "Alias")),
            group("b", "Hero", names = setOf("Hero", "Alias")),
            group("c", "Alias"),
            group("d", "Other"),
            group("e", "Other"),
        )
        val plan = SameNameGroupPlanner.plan(groups, emptySet(), setOf("a,b"))
        val scoped = plan.forPicker(setOf("a", "b"))
        assertTrue(scoped.sets.isEmpty())
        assertEquals(listOf("a,b"), scoped.keptApart.map { it.key })
        assertTrue(plan.sets.isNotEmpty())
    }

    @Test
    fun `keeping the only set apart leaves it reachable from the manager`() {
        val groups = listOf("a", "b").map { id ->
            LinkGroup(id, listOf(CrossSourceMangaLink(1, id, id, "Shared", 1, 1)))
        }
        val plan = SameNameGroupPlanner.plan(SameNameGroupFactsLoader.basicFacts(groups), emptySet(), setOf("a,b"))
        assertTrue(plan.sets.isEmpty())
        assertEquals(1, plan.keptApart.size)
        assertEquals(1, SameNameGroupFactsLoader.setCount(groups))
    }

    @Test
    fun `review cannot offer candidates after a decision read fails`() = runTest {
        val decisions = mockk<GetCrossSourceIdentityDecisions>()
        val failure = IllegalStateException("unavailable")
        coEvery { decisions.awaitAll() } throws failure
        val loader = SameNameGroupFactsLoader(mockk(relaxed = true), mockk(), decisions)
        assertEquals(failure, runCatching { loader.load(emptyList()) }.exceptionOrNull())
    }

    @Test
    fun `a failed ratings read cannot silently choose the wrong group to keep`() = runTest {
        val ratings = mockk<tachiyomi.domain.taste.interactor.GetMangaTaste>()
        val failure = IllegalStateException("unavailable")
        coEvery { ratings.awaitAll() } throws failure
        val loader = SameNameGroupFactsLoader(ratings, mockk(), mockk(relaxed = true))
        assertEquals(failure, runCatching { loader.load(emptyList()) }.exceptionOrNull())
    }

    @Test
    fun `tracking badges ask once for exact pairs in same-name sets only`() = runTest {
        fun links(id: String, title: String, vararg keys: Pair<Long, String>) = LinkGroup(
            id,
            keys.map { (source, url) -> CrossSourceMangaLink(source, url, id, title, 1, 1) },
        )
        val tracked = links("a", "Shared", 1L to "/missing", 2L to "/same-url")
        val untracked = links("b", "Shared", 3L to "/same-url")
        val unrelated = links("c", "Unique", 4L to "/other")
        val tracker = mockk<LocalTrackerRepository>()
        val requested = setOf(1L to "/missing", 2L to "/same-url", 3L to "/same-url")
        coEvery { tracker.getTrackedSourceKeys(requested) } returns setOf(2L to "/same-url")
        val loader = SameNameGroupFactsLoader(mockk(relaxed = true), tracker, mockk(relaxed = true))

        assertEquals(emptyList<GroupFacts>(), loader.load(emptyList()).groups)
        assertFalse(loader.load(listOf(unrelated)).groups.single().tracked)
        val result = loader.load(listOf(tracked, untracked, unrelated))

        assertEquals(mapOf("a" to true, "b" to false, "c" to false), result.groups.associate { it.groupId to it.tracked })
        coVerify(exactly = 1) { tracker.getTrackedSourceKeys(any()) }
        coVerify(exactly = 0) { tracker.getWorkIdBySourceUrl(any(), any()) }
    }

    @Test
    fun `two shared aliases for the same two groups count once`() {
        val groups = listOf("a", "b").map { id ->
            LinkGroup(id, listOf("Hero", "Other title").map { name -> CrossSourceMangaLink(1, "$id/$name", id, name, 1, 1) })
        }
        val planned = SameNameGroupPlanner.plan(SameNameGroupFactsLoader.basicFacts(groups), emptySet())
        assertEquals(1, planned.sets.size)
        assertEquals(planned.sets.size, SameNameGroupFactsLoader.setCount(groups))
    }

    @Test
    fun `groups with one name form a set that keeps the rated group and ticks the other`() {
        val rated = group("g1", "Overgeared", key(1, "/a"), key(2, "/b"), rated = 2)
        val unrated = group("g2", "Overgeared", key(3, "/c"), key(4, "/d"), key(5, "/e"))
        val plan = SameNameGroupPlanner.plan(listOf(unrated, rated), emptySet())

        val set = plan.sets.single()
        assertEquals("Overgeared", set.name)
        assertEquals("g1", set.kept.groupId)
        assertEquals(setOf("g2"), set.ticked)
        assertTrue(set.sameTitle)
    }

    @Test
    fun `without ratings the larger group is kept, then the older one`() {
        val small = group("g1", "Hero", key(1, "/a"), createdAt = 1)
        val big = group("g2", "Hero", key(2, "/b"), key(3, "/c"), createdAt = 9)
        assertEquals("g2", SameNameGroupPlanner.plan(listOf(small, big), emptySet()).sets.single().kept.groupId)

        val older = group("g3", "Villain", key(4, "/d"), createdAt = 1)
        val newer = group("g4", "Villain", key(5, "/e"), createdAt = 5)
        assertEquals("g3", SameNameGroupPlanner.plan(listOf(newer, older), emptySet()).sets.single().kept.groupId)
    }

    @Test
    fun `a group marked not the same manga as the kept group is shown but not ticked`() {
        val kept = group("g1", "Magic Emperor", key(1, "/a"), rated = 1)
        val other = group("g2", "Magic Emperor", key(2, "/b"))
        val rejected = setOf(CrossSourceIdentityDecisionPolicy.canonicalPair(key(2, "/b"), key(1, "/a")))

        val set = SameNameGroupPlanner.plan(listOf(kept, other), rejected).sets.single()
        assertEquals(setOf("g2"), set.blocked)
        assertTrue(set.ticked.isEmpty())
    }

    @Test
    fun `of two others marked not the same manga as each other, only the first is ticked`() {
        val kept = group("g1", "Hero", key(1, "/a"), rated = 3)
        val b = group("g2", "Hero", key(2, "/b"), key(4, "/x"))
        val c = group("g3", "Hero", key(3, "/c"))
        val rejected = setOf(CrossSourceIdentityDecisionPolicy.canonicalPair(key(2, "/b"), key(3, "/c")))

        val set = SameNameGroupPlanner.plan(listOf(kept, b, c), rejected).sets.single()
        assertEquals(setOf("g2"), set.ticked)
        assertEquals(setOf("g3"), set.blocked)
    }

    @Test
    fun `changing the selection unlocks the alternative without selecting it for the user`() {
        val a = group("a", "First", key(1, "/a"), names = setOf("First", "Shared Alias"), rated = 1)
        val b = group("b", "Second", key(2, "/b"), names = setOf("Second", "Shared Alias"))
        val c = group("c", "Third", key(3, "/c"), names = setOf("Third", "Shared Alias"))
        val groups = listOf(a, b, c)
        val rejected = setOf(CrossSourceIdentityDecisionPolicy.canonicalPair(b.members.single(), c.members.single()))
        val initial = SameNameGroupPlanner.plan(groups, rejected).sets.single()
        assertEquals("Shared Alias", initial.name)
        assertEquals(setOf("b"), initial.ticked)
        assertEquals(setOf("c"), initial.blocked)

        fun select(ids: Set<String>) =
            SameNameGroupPlanner.plan(groups, rejected, selectedBySet = mapOf(initial.key to ids)).sets.single()
        assertTrue(select(emptySet()).ticked.isEmpty())
        assertTrue(select(emptySet()).blocked.isEmpty())
        assertEquals(setOf("c"), select(setOf("c")).ticked)
        assertEquals(setOf("b"), select(setOf("c")).blocked)
    }

    @Test
    fun `groups sharing several names are one set, named by a group's own title`() {
        val a = group("g1", "Blink Master of the Magic Academy", key(1, "/a"), names = setOf("Blink Master of the Magic Academy", "Magic Academy's Genius Blinker"))
        val b = group("g2", "Magic Academy's Genius Blinker", key(2, "/b"), names = setOf("Magic Academy's Genius Blinker", "Blink Master of the Magic Academy"))

        val set = SameNameGroupPlanner.plan(listOf(a, b), emptySet()).sets.single()
        assertTrue(set.name == a.label || set.name == b.label)
        assertFalse(set.sameTitle)
    }

    @Test
    fun `a group only sharing another member's name comes after sets with the same title`() {
        val sameTitleA = group("g1", "Zeta", key(1, "/a"))
        val sameTitleB = group("g2", "Zeta", key(2, "/b"))
        val otherNameA = group("g3", "Alpha", key(3, "/c"), names = setOf("Alpha", "Beta"))
        val otherNameB = group("g4", "Beta", key(4, "/d"))

        val names = SameNameGroupPlanner.plan(listOf(sameTitleA, sameTitleB, otherNameA, otherNameB), emptySet()).sets.map { it.name }
        assertEquals(listOf("Zeta", "Beta"), names)
    }

    @Test
    fun `kept apart sets are listed separately and a chosen kept group is honoured`() {
        val a = group("g1", "Hero", key(1, "/a"), rated = 5)
        val b = group("g2", "Hero", key(2, "/b"))
        val setKey = SameNameGroupPlanner.setKey(listOf("g2", "g1"))

        val apart = SameNameGroupPlanner.plan(listOf(a, b), emptySet(), keptApart = setOf(setKey))
        assertTrue(apart.sets.isEmpty())
        assertEquals(setKey, apart.keptApart.single().key)

        val chosen = SameNameGroupPlanner.plan(listOf(a, b), emptySet(), keepOverride = mapOf(setKey to "g2")).sets.single()
        assertEquals("g2", chosen.kept.groupId)
        assertEquals(setOf("g1"), chosen.ticked)
    }

    @Test
    fun `names differing only in case, accents and punctuation are the same name, and a group alone is no set`() {
        val a = group("g1", "Goblin's Night", key(1, "/a"))
        val b = group("g2", "GOBLIN’S NIGHT", key(2, "/b"))
        val alone = group("g3", "Solo", key(3, "/c"))

        val plan = SameNameGroupPlanner.plan(listOf(a, b, alone), emptySet())
        assertEquals(1, plan.sets.size)
        assertEquals(setOf("g1", "g2"), (listOf(plan.sets.single().kept) + plan.sets.single().others).map { it.groupId }.toSet())
    }
}
