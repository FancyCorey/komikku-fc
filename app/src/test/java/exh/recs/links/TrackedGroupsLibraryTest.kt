package exh.recs.links

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TrackedGroupsLibraryTest {
    @Test
    fun `category assignments survive rename and serialization and deletion removes only that category`() {
        val initial = TrackedGroupCategories().saveName("Favorites").saveName("To revisit")
        val (favorites, revisit) = initial.categories
        val assigned = initial.assign(listOf("group-1", "group-2"), favorites.id, true)
            .assign(listOf("group-1"), revisit.id, true)
            .saveName("Keepers", favorites.id)
        val persisted = Json.encodeToString(TrackedGroupCategories.serializer(), assigned)
        val restored = Json.decodeFromString<TrackedGroupCategories>(persisted)
        assertEquals(assigned, restored)
        assertEquals(assigned, assigned.saveName(" keepers "))
        assertEquals(mapOf("group-1" to setOf(revisit.id)), restored.remove(favorites.id).membership)
        assertTrue(restored.assign(listOf("group-1", "group-2"), favorites.id, false).membership["group-2"].isNullOrEmpty())
    }

    @Test
    fun `undo of a bulk merge removes inherited categories and restores the absorbed groups' assignments`() {
        val state = TrackedGroupCategories(
            membership = mapOf(
                "keep" to setOf("existing", "shared"),
                "first" to setOf("shared", "from-first"),
                "second" to setOf("from-second"),
                "unrelated" to setOf("untouched"),
            ),
        )
        val absorbed = setOf("first", "second", "uncategorized")
        val merged = state.recordMerge("merge", "keep", absorbed, setOf("merge"))
        assertEquals(
            state.membership + ("keep" to setOf("existing", "shared", "from-first", "from-second")),
            merged.effectiveMembership,
        )
        assertEquals(merged, merged.recordMerge("merge", "keep", absorbed, setOf("merge")))
        val persisted = Json.encodeToString(TrackedGroupCategories.serializer(), merged)
        assertEquals(state, Json.decodeFromString<TrackedGroupCategories>(persisted).undoMerge("merge"))
    }

    @Test
    fun `undo preserves later explicit edits and another merge into the survivor`() {
        val categories = listOf("confirmed", "removed", "new", "shared").map { TrackedGroupCategory(it, it) }
        val state = TrackedGroupCategories(
            categories,
            membership = mapOf("first" to setOf("confirmed", "removed", "shared"), "second" to setOf("shared")),
        )
        val merged = state.recordMerge("one", "keep", setOf("first"), setOf("one"))
            .recordMerge("two", "keep", setOf("second"), setOf("one", "two"))
            .assign(listOf("keep"), "confirmed", add = true)
            .assign(listOf("keep"), "removed", add = false)
            .assign(listOf("keep"), "new", add = true)
        assertEquals(merged, merged.undoMerge("failed-or-unknown"))
        val undone = merged.undoMerge("one")
        assertEquals(setOf("confirmed", "new", "shared"), undone.effectiveMembership["keep"])
        assertEquals(setOf("confirmed", "new"), undone.undoMerge("two").effectiveMembership["keep"])
        assertEquals(state.membership["first"], undone.effectiveMembership["first"])
    }

    @Test
    fun `expired undo keeps categories and deleting a category clears its inherited assignments`() {
        val state = TrackedGroupCategories(
            categories = listOf(TrackedGroupCategory("a", "A"), TrackedGroupCategory("b", "B")),
            membership = mapOf("first" to setOf("a", "b")),
        )
        val merged = state.recordMerge("one", "keep", setOf("first"), setOf("one"))
            .remove("a")
            .recordMerge("two", "other", setOf("uncategorized"), setOf("two"))
        assertEquals(setOf("b"), merged.undoMerge("one").effectiveMembership["keep"])
        assertTrue(merged.inherited.isEmpty())
    }

    @Test
    fun `search finds normalized aliases acronyms and typos and ranks exact titles first`() {
        val entries = listOf(
            TrackedGroupSearchEntry("alias", "The Alchemist", listOf("Fullmetal Alchemist")),
            TrackedGroupSearchEntry("exact", "Fullmetal", emptyList()),
            TrackedGroupSearchEntry("accent", "Pokémon Adventures", emptyList()),
            TrackedGroupSearchEntry("acronym", "Attack on Titan", emptyList()),
        )
        fun results(query: String) = TrackedGroupSearch(query).order(entries, TrackedGroupSort.RELEVANCE, null)
        assertEquals(listOf("exact", "alias"), results("fullmetal"))
        assertEquals(listOf("alias"), results("fullmetl alchemist"))
        assertEquals(listOf("accent"), results("pokemon adventures"))
        assertEquals(listOf("acronym"), results("aot"))
        assertTrue(results("xyz").isEmpty())
    }

    @Test
    fun `category membership combines with search and explicit title order`() {
        val entries = listOf(
            TrackedGroupSearchEntry("a", "Alpha", listOf("Match")),
            TrackedGroupSearchEntry("b", "Beta", listOf("Match")),
            TrackedGroupSearchEntry("c", "Charlie", listOf("Match")),
        )
        assertEquals(listOf("c", "a"), TrackedGroupSearch("match").order(entries, TrackedGroupSort.TITLE_DESC, setOf("a", "c")))
        assertTrue(TrackedGroupSearch("").order(entries, TrackedGroupSort.TITLE_ASC, emptySet()).isEmpty())
    }
}
