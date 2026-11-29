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
    fun `title selection survives new groups and requires review when the chosen group disappears`() {
        val choice = mapOf("hero" to SameNameGroupPlanner.TitleSelection("a", setOf("b")))
        val groups = listOf("a", "b", "c", "d").map { group(it, "Hero") }
        fun plan(groups: List<GroupFacts>) = SameNameGroupPlanner.plan(groups, emptySet(), titleSelections = choice)
        assertEquals(setOf("b"), plan(groups).directBatch(emptySet()).matches.single().ticked)
        assertTrue(plan(groups.drop(1)).directBatch(emptySet()).matches.isEmpty())
    }

    @Test
    fun `direct batch respects checked sources picker scope and keep apart`() {
        val groups = listOf(
            group("a", "Hero"),
            group("b", "Hero"),
            group("c", "Hero"),
            group("d", "Knight"),
            group("e", "Knight"),
            group("f", "The Knight"),
            group("g", "Other"),
            group("h", "Other"),
        )
        val plan = SameNameGroupPlanner.plan(groups, emptySet(), selectedBySet = mapOf("a,b,c" to setOf("b")))
        val visible = plan.directBatch(emptySet()).matches
        assertEquals(setOf("Hero", "Knight", "Other"), visible.map { it.name }.toSet())
        assertEquals(setOf("b"), visible.single { it.name == "Hero" }.ticked)
        assertEquals(setOf("Knight", "Other"), plan.directBatch(setOf("a,b")).matches.map { it.name }.toSet())
        assertEquals(listOf("Hero"), plan.forPicker(setOf("a", "b", "c")).directBatch(emptySet()).matches.map { it.name })
    }

    @Test
    fun `direct batch includes independent display titles and normalized or shared names`() {
        val groups = listOf(
            group("a", "  Hero"),
            group("b", "hERO  "),
            group("c", "The Hero"),
            group("d", "Café Night"),
            group("e", "Cafe  Night"),
            group("f", "Different", names = setOf("Different", "Shared")),
            group("g", "Shared"),
            group("h", "Title I"),
            group("i", "Title İ"),
            group("j", "?!"),
            group("k", "?!"),
        )
        val plan = SameNameGroupPlanner.plan(groups, emptySet())

        val batch = plan.directBatch(emptySet())
        val hero = batch.matches.single { it.kept.groupId == "a" }
        assertEquals(setOf("b", "c"), hero.ticked)
        assertEquals(setOf("a,b,c", "d,e", "f,g", "h,i"), batch.matches.map { it.key }.toSet())
        assertTrue(batch.deferred.isEmpty())
        assertEquals(setOf("d,e", "f,g", "h,i"), plan.directBatch(setOf("a,b")).matches.map { it.key }.toSet())
    }

    @Test
    fun `nested matches keep the exact operation when names or destinations differ`() {
        val a = group("a", "Hero", names = setOf("Hero", "Second name"))
        val b = group("b", "Hero", names = setOf("Hero", "Second name"))
        val differentName = group("c", "Second name")
        val differentDestination = group("c", "The Hero", rated = 1)
        for (third in listOf(differentName, differentDestination)) {
            val batch = SameNameGroupPlanner.plan(listOf(a, b, third), emptySet()).directBatch(emptySet())
            val match = batch.matches.single()
            assertEquals("a", match.kept.groupId)
            assertEquals(setOf("b"), match.ticked)
            assertEquals(listOf("a,b,c"), batch.deferred.map { it.key })
        }
    }

    @Test
    fun `an alias across two exact title pairs defers while both exact pairs merge`() {
        val groups = listOf(
            group("a", "Hero"),
            group("b", "Hero"),
            group("c", "Knight", names = setOf("Knight", "Hero")),
            group("d", "Knight"),
        )
        val batch = SameNameGroupPlanner.plan(groups, emptySet()).directBatch(emptySet())
        assertEquals(
            mapOf("a" to setOf("b"), "c" to setOf("d")),
            batch.matches.associate { it.kept.groupId to it.ticked },
        )
        assertEquals(listOf("a,b,c"), batch.deferred.map { it.key })
    }

    @Test
    fun `an outside alias competing for the additional group prevents nested expansion`() {
        val groups = listOf(
            group("a", "Hero"),
            group("b", "Hero"),
            group("c", "The Hero", names = setOf("The Hero", "Another name")),
            group("d", "Another name"),
        )
        val batch = SameNameGroupPlanner.plan(groups, emptySet()).directBatch(emptySet())
        assertEquals(setOf("a", "b"), batch.matches.single { "a" in it.mergeIds }.mergeIds)
        assertTrue(batch.deferred.any { it.key == "a,b,c" })
        assertTrue((batch.matches + batch.deferred).any { it.key == "c,d" })
    }

    @Test
    fun `review respects hidden sets and rejected or unchecked sources without expanding the checked groups`() {
        val a = group("a", "Hero", key(1, "/a"))
        val b = group("b", "The Hero", key(2, "/b"))
        val c = group("c", "Héro", key(3, "/c"))
        val d = group("d", "Other")
        val e = group("e", "Other")
        val apart = setOf("d,e")
        val rejected = setOf(CrossSourceIdentityDecisionPolicy.canonicalPair(a.members.single(), c.members.single()))
        val groups = listOf(a, b, c, d, e)
        val plan = SameNameGroupPlanner.plan(groups, rejected, keptApart = apart)

        assertEquals(listOf("d,e"), plan.keptApart.map { it.key })
        assertEquals(setOf("a", "b"), plan.directBatch(apart).matches.single().mergeIds)
        assertTrue(plan.directBatch(apart + "a,b").matches.isEmpty())
        val unchecked = SameNameGroupPlanner.plan(groups, rejected, keptApart = apart, selectedBySet = mapOf("a,b,c" to emptySet()))
        assertTrue(unchecked.directBatch(apart).matches.isEmpty())
    }

    @Test
    fun `competing aliases stay deferred while independent choices run in deterministic order`() {
        val groups = listOf(
            group("a", "East", names = setOf("East", "Dawn")),
            group("b", "Morning", names = setOf("Morning", "Dawn", "Daybreak")),
            group("c", "Sunrise", names = setOf("Sunrise", "Daybreak")),
            group("d", "Zeta"),
            group("e", "Zeta"),
            group("f", "Alpha", names = setOf("Alpha", "First")),
            group("g", "First"),
        )
        for (input in listOf(groups, groups.reversed())) {
            val plan = SameNameGroupPlanner.plan(input, emptySet())
            val batch = plan.directBatch(emptySet())
            assertEquals(listOf("d,e", "f,g"), batch.matches.map { it.key })
            assertEquals(setOf("a,b", "b,c"), batch.deferred.map { it.key }.toSet())
            assertTrue(plan.sets.containsAll(batch.deferred))
        }
    }

    @Test
    fun `edited alias outranks an exact title and equivalent checked operations run once`() {
        val groups = listOf(group("a", "Hero"), group("b", "Hero"), group("c", "The Hero"))
        fun edited(keep: String, sources: Set<String>) = SameNameGroupPlanner.plan(
            groups,
            emptySet(),
            keepOverride = mapOf("a,b,c" to keep),
            selectedBySet = mapOf("a,b,c" to sources),
        ).directBatch(emptySet())

        val preferred = edited("c", setOf("a", "b"))
        assertEquals("c", preferred.matches.single().kept.groupId)
        assertEquals(setOf("a", "b"), preferred.matches.single().ticked)
        assertEquals(listOf("a,b"), preferred.deferred.map { it.key })

        val duplicate = edited("a", setOf("b"))
        val operation = duplicate.matches.single()
        assertEquals("a", operation.kept.groupId)
        assertEquals(setOf("b"), operation.ticked)
        assertTrue(duplicate.deferred.isEmpty())
    }

    @Test
    fun `wider alias respects empty and partial exact card selections`() {
        val pair = listOf(group("a", "Hero"), group("b", "Hero"))
        val variant = group("d", "The Hero")
        val independent = listOf(group("x", "Other"), group("y", "Other"))
        val noneChecked = SameNameGroupPlanner.plan(
            pair + variant + independent,
            emptySet(),
            selectedBySet = mapOf("a,b" to emptySet()),
        ).directBatch(emptySet())
        assertEquals(listOf("x,y"), noneChecked.matches.map { it.key })
        assertEquals(listOf("a,b,d"), noneChecked.deferred.map { it.key })

        val explicitlyChecked = SameNameGroupPlanner.plan(
            pair + variant,
            emptySet(),
            selectedBySet = mapOf("a,b" to setOf("b")),
        ).directBatch(emptySet())
        assertEquals(setOf("a", "b"), explicitlyChecked.matches.single().mergeIds)
        assertEquals(listOf("a,b,d"), explicitlyChecked.deferred.map { it.key })

        val partiallyChecked = SameNameGroupPlanner.plan(
            pair + group("c", "Hero") + variant + independent,
            emptySet(),
            selectedBySet = mapOf("a,b,c" to setOf("b")),
        ).directBatch(emptySet())
        assertEquals(
            mapOf("a" to setOf("b"), "x" to setOf("y")),
            partiallyChecked.matches.associate { it.kept.groupId to it.ticked },
        )
    }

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
