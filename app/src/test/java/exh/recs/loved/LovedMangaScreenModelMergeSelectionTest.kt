package exh.recs.loved

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey

class LovedMangaScreenModelMergeSelectionTest {

    private fun link(source: Long, url: String, groupId: String) = CrossSourceMangaLink(
        source = source,
        url = url,
        groupId = groupId,
        title = url,
        createdAt = 1L,
        updatedAt = 1L,
    )

    @Test
    fun `screen model merge seam includes every member from two populated selected groups`() = runBlocking<Unit> {
        val selected = listOf(
            RatedGroupMergePlanner.SelectedEntry(RatedMangaKey(1L, "/a"), "A", "group-b"),
            RatedGroupMergePlanner.SelectedEntry(RatedMangaKey(3L, "/c"), "C", "group-a"),
        )
        val groups = mapOf(
            "group-a" to listOf(link(3L, "/c", "group-a"), link(4L, "/d", "group-a")),
            "group-b" to listOf(link(1L, "/a", "group-b"), link(2L, "/b", "group-b")),
        )

        val plan = planRatedGroupMerge(selected, groups, now = 10L, hasRejectedPair = { keys ->
            assertEquals(setOf("/a", "/b", "/c", "/d"), keys.map { it.url }.toSet())
            false
        }) { "unused" }

        assertNotNull(plan)
        assertEquals("group-a", plan!!.targetGroupId)
        // /d already belongs to the target group and therefore needs no rewrite; all members of
        // the merged-away group (/a and /b) must be included alongside the selected target entry.
        assertEquals(setOf("/a", "/b", "/c"), plan.writes.map { it.url }.toSet())
        assertEquals(setOf("group-a"), plan.writes.map { it.groupId }.toSet())
    }

    private val a = link(1L, "/a", "G1")
    private val x = link(2L, "/x", "G1")
    private val b = link(3L, "/b", "G2")
    private val selectedAB = listOf(a, b).map {
        RatedGroupMergePlanner.SelectedEntry(RatedMangaKey(it.source, it.url), it.title, it.groupId)
    }
    private val groups = mapOf("G1" to listOf(a, x), "G2" to listOf(b))

    @Test
    fun `rejecting an unselected survivor and a joining title blocks the merge`() {
        val rejected = setOf(CrossSourceRecordKey(x.source, x.url), CrossSourceRecordKey(b.source, b.url))
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                planRatedGroupMerge(selectedAB, groups, 10L, { keys -> keys.containsAll(rejected) }) { "unused" }
            }
        }
    }

    @Test
    fun `decision lookup failure cannot produce a writable merge plan`() {
        val failure = IllegalStateException("decision lookup failed")
        val thrown = assertThrows(IllegalStateException::class.java) {
            runBlocking {
                planRatedGroupMerge(selectedAB, groups, 10L, { throw failure }) { "unused" }
            }
        }
        assertSame(failure, thrown)
    }

    @Test
    fun `missing selected member in group snapshot blocks the merge`() {
        val incomplete = groups + ("G1" to listOf(x))
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                planRatedGroupMerge(selectedAB, incomplete, 10L, { false }) { "unused" }
            }
        }
    }
}
