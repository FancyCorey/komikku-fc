package exh.util

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// KMK v0.8.20 -->
class GroupUndoJournalTest {

    @AfterEach
    fun tearDown() {
        GroupUndoJournal.clear()
    }

    private fun entry(id: String, keys: Set<RatedLinkKey> = setOf(RatedLinkKey(1L, "/m/$id"))) = GroupJournalEntry(
        id = id,
        timestamp = System.currentTimeMillis(),
        actionType = GroupJournalActionType.UNGROUP,
        touchedKeys = keys,
        previousLinks = keys.associateWith { null },
        expectedPostLinks = keys.associateWith { null },
        touchedGroupIds = emptySet(),
        previousPrimaries = emptyMap(),
        expectedPostPrimaries = emptyMap(),
    )

    @Test
    fun `rated merge with a new destination inherits categories until undo`() {
        val key = RatedLinkKey(1L, "/rated")
        val before = GroupLinkSnapshot(1L, key.url, "original", "Title", 1L, 1L)
        val merge = entry("rated", setOf(key)).copy(
            actionType = GroupJournalActionType.MERGE,
            previousLinks = mapOf(key to before),
            expectedPostLinks = mapOf(key to before.copy(groupId = "target")),
        )
        val original = exh.recs.links.TrackedGroupCategories(membership = mapOf("original" to setOf("weekend")))
        val updated = original.recordMerge(merge, setOf(merge.id))
        assertEquals(setOf("weekend"), updated.effectiveMembership["target"])
        assertEquals(original, updated.undoMerge(merge.id))
    }

    @Test
    fun `record then snapshot returns the entry newest-first`() {
        GroupUndoJournal.record(entry("e1"))
        GroupUndoJournal.record(entry("e2"))
        val snapshot = GroupUndoJournal.snapshot()
        assertEquals(listOf("e2", "e1"), snapshot.map { it.id })
    }

    @Test
    fun `journal starts empty and reports isEmpty correctly`() {
        assertTrue(GroupUndoJournal.isEmpty())
        GroupUndoJournal.record(entry("e1"))
        assertFalse(GroupUndoJournal.isEmpty())
    }

    @Test
    fun `eviction never splits an operation -- the oldest whole entry is evicted, not partial rows`() {
        // Each entry already encapsulates a whole operation (potentially many touched keys), so
        // eviction always removes a whole entry -- this test documents that invariant by recording
        // more than MAX_ENTRIES operations, each with multiple touched keys, and confirming every
        // surviving entry is intact (no entry ever has a subset of its original touchedKeys).
        val recorded = (1..GroupUndoJournal.MAX_ENTRIES + 5).map { i ->
            val e = entry("e$i", keys = setOf(RatedLinkKey(1L, "/m/$i/a"), RatedLinkKey(1L, "/m/$i/b")))
            GroupUndoJournal.record(e)
            e
        }
        val snapshot = GroupUndoJournal.snapshot()
        assertEquals(GroupUndoJournal.MAX_ENTRIES, snapshot.size)
        // The 5 oldest entries were fully evicted -- none of their ids survive.
        val evictedIds = recorded.take(5).map { it.id }
        assertTrue(snapshot.none { it.id in evictedIds })
        // Every surviving entry still has both of its original touched keys -- eviction removed whole
        // entries, never trimmed a surviving entry's touchedKeys down to a partial set.
        snapshot.forEach { assertEquals(2, it.touchedKeys.size) }
    }

    @Test
    fun `later membership changes supersede old entries but metadata refresh does not`() {
        val key = RatedLinkKey(1L, "/member")
        val a = GroupLinkSnapshot(key.source, key.url, "a", "Original", 1, 1)
        val b = a.copy(groupId = "b")
        fun move(id: String, before: GroupLinkSnapshot, after: GroupLinkSnapshot) = entry(id, setOf(key)).copy(
            actionType = GroupJournalActionType.MOVE_MEMBER,
            previousLinks = mapOf(key to before),
            expectedPostLinks = mapOf(key to after),
        )
        GroupUndoJournal.record(move("original", a, b))
        GroupUndoJournal.record(move("metadata", b, b.copy(title = "Refreshed", updatedAt = 2)))
        assertFalse(GroupUndoJournal.isSuperseded("original"))
        GroupUndoJournal.record(move("later", b, b.copy(groupId = "c")))
        GroupUndoJournal.removeById("later")
        assertTrue(GroupUndoJournal.isSuperseded("original"))
        assertTrue(GroupUndoJournal.snapshot().any { it.id == "original" })

        repeat(GroupUndoJournal.MAX_ENTRIES) { GroupUndoJournal.record(entry("new-$it")) }
        assertFalse(GroupUndoJournal.isSuperseded("original"))
        assertEquals(GroupUndoJournal.MAX_ENTRIES, GroupUndoJournal.snapshot().size)
    }

    @Test
    fun `changing a primary away and back invalidates its older undo`() {
        val first = GroupPrimarySnapshot("group", 1L, "/a", 1L)
        val second = first.copy(source = 2L, url = "/b")
        fun primary(id: String, before: GroupPrimarySnapshot, after: GroupPrimarySnapshot) = entry(id, emptySet()).copy(
            actionType = GroupJournalActionType.SET_PRIMARY,
            touchedGroupIds = setOf("group"),
            previousPrimaries = mapOf("group" to before),
            expectedPostPrimaries = mapOf("group" to after),
        )
        GroupUndoJournal.record(primary("original", first, second))
        GroupUndoJournal.record(primary("metadata", second, second.copy(updatedAt = 4)))
        assertFalse(GroupUndoJournal.isSuperseded("original"))
        GroupUndoJournal.record(primary("away", second, first))
        GroupUndoJournal.record(primary("back", first, second))
        assertTrue(GroupUndoJournal.isSuperseded("original"))
        assertFalse(GroupUndoJournal.isSuperseded("back"))
        GroupUndoJournal.clear()
        assertFalse(GroupUndoJournal.isSuperseded("original"))
    }

    @Test
    fun `removeById removes exactly one entry`() {
        GroupUndoJournal.record(entry("e1"))
        GroupUndoJournal.record(entry("e2"))
        GroupUndoJournal.removeById("e1")
        assertEquals(listOf("e2"), GroupUndoJournal.snapshot().map { it.id })
    }

    @Test
    fun `clear empties the journal`() {
        GroupUndoJournal.record(entry("e1"))
        GroupUndoJournal.clear()
        assertTrue(GroupUndoJournal.isEmpty())
    }
}
// KMK <--
