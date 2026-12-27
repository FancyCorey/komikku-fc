package exh.recs.links

import exh.recs.links.LibraryGroupSuggestionPlanner.Confidence
import exh.recs.links.LibraryGroupSuggestionPlanner.GroupNames
import exh.recs.links.LibraryGroupSuggestionPlanner.Target
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import kotlin.random.Random

class LibraryGroupSuggestionPlannerTest {

    private fun manga(id: Long, title: String) = Manga.create().copy(id = id, source = id, url = "/$id", ogTitle = title)
    private val solo = GroupNames("g-solo", "Solo Leveling", setOf("Solo Leveling", "Only I Level Up"))
    private val tower = GroupNames("g-tower", "Tower of God", setOf("Tower of God", "Kami no Tou"))

    @Test
    fun `same name as a group member joins that group, ignoring case and punctuation`() {
        val s = LibraryGroupSuggestionPlanner.plan(listOf(manga(1, "SOLO  Leveling!")), listOf(solo, tower)).single()
        assertEquals(Confidence.EXACT, s.confidence)
        assertEquals(Target.Group("g-solo", "Solo Leveling"), s.target)
    }

    @Test
    fun `another name used by a group member also matches`() {
        val s = LibraryGroupSuggestionPlanner.plan(listOf(manga(1, "Kami no Tou")), listOf(solo, tower)).single()
        assertEquals(Target.Group("g-tower", "Tower of God"), s.target)
    }

    @Test
    fun `two ungrouped titles with the same name suggest a new group`() {
        val list = listOf(manga(1, "One Piece"), manga(2, "one piece"), manga(3, "Unrelated"))
        val s = LibraryGroupSuggestionPlanner.plan(list, emptyList())
        assertEquals(2, s.size)
        assertTrue(s.all { it.target is Target.NewGroup && it.confidence == Confidence.EXACT })
    }

    @Test
    fun `a close name is only a possible match and preselects nothing`() {
        val s = LibraryGroupSuggestionPlanner.plan(listOf(manga(1, "Tower of God Season 2")), listOf(solo, tower)).single()
        assertEquals(Confidence.POSSIBLE, s.confidence)
        assertNull(s.target)
        assertEquals("g-tower", s.alternatives.first().groupId)
    }

    @Test
    fun `names with different numbers are never offered as possible matches`() {
        val eleven = GroupNames("g-11", "Fixture Manga 11", setOf("Fixture Manga 11"))
        val volumeFive = GroupNames("g-v5", "Tower of God Volume 5", setOf("Tower of God Volume 5"))
        assertTrue(LibraryGroupSuggestionPlanner.plan(listOf(manga(1, "Fixture Manga 0")), listOf(eleven)).isEmpty())
        assertTrue(LibraryGroupSuggestionPlanner.plan(listOf(manga(2, "Tower of God Volume 3")), listOf(volumeFive)).isEmpty())
        // the same number with extra words is still a possible match
        assertEquals("g-11", LibraryGroupSuggestionPlanner.plan(listOf(manga(3, "Fixture Manga 11 (Colored)")), listOf(eleven)).single().alternatives.firstOrNull()?.groupId)
    }

    @Test
    fun `a title matching two different groups makes the user choose`() {
        val other = GroupNames("g-other", "Other", setOf("Tower of God"))
        val s = LibraryGroupSuggestionPlanner.plan(listOf(manga(1, "Tower of God")), listOf(tower, other)).single()
        assertEquals(Confidence.POSSIBLE, s.confidence)
        assertNull(s.target)
        assertEquals(2, s.alternatives.size)
    }

    @Test
    fun `many close matches retain the first four in their original order`() {
        val groups = (1..12).map { GroupNames("g-$it", "Volume $it", setOf("Tower of God Volume $it")) }
        val suggestion = LibraryGroupSuggestionPlanner.plan(listOf(manga(1, "Tower of God")), groups).single()
        assertNull(suggestion.target)
        assertEquals(groups.take(4).map { it.groupId }, suggestion.alternatives.map { it.groupId })
    }

    @Test
    fun `the grouping screen hides source names when technical names are hidden`() {
        val screen = java.io.File("src/main/java/exh/recs/links/BulkGroupSuggestionsScreen.kt").readText()
        assertTrue(screen.contains("rememberEvaluationModeEnabled()"))
        assertTrue(screen.contains("EvaluationModeFormatter.sourceLabel(it.manga.source)"))
    }

    @Test
    fun `unrelated titles produce no suggestion and exact ones sort first`() {
        val list = listOf(manga(1, "Tower of God Season 2"), manga(2, "Kami no Tou"), manga(3, "Something Else"))
        val s = LibraryGroupSuggestionPlanner.plan(list, listOf(solo, tower))
        assertEquals(listOf(2L, 1L), s.map { it.manga.id })
    }

    @Test
    fun `looking only at names that can match finds the same groups as comparing every name`() {
        val words = listOf(
            "tower", "god", "of", "the", "level", "leveling", "solo", "academy", "academys", "undercover", "professor", "return",
            "returner", "mage", "magic", "s", "2", "11", "season", "official", "나", "혼자만", "레벨업", "神之塔", "reincarnated", "a",
        )
        val random = Random(26)
        fun title(): String {
            val title = List(random.nextInt(1, 6)) { words.random(random) }.joinToString(if (random.nextInt(8) == 0) "" else " ")
            // some names are cut in the middle of a word
            return if (random.nextInt(4) == 0) title.drop(random.nextInt(4)).ifBlank { title } else title
        }
        val groups = List(400) { index -> List(random.nextInt(1, 5)) { title() }.let { GroupNames("g-$index", it.first(), it.toSet()) } }
        val library = List(500) { manga(it.toLong(), title()) }

        val normalized = groups.map { group -> group to group.names.map(LibraryGroupSuggestionPlanner::normalize).filter { it.isNotEmpty() } }
        val expected = library.associate { manga ->
            val name = LibraryGroupSuggestionPlanner.normalize(manga.title)
            val exact = normalized.filter { (_, names) -> name in names }.map { it.first.groupId }
            val close = normalized
                .filter { (group, names) -> group.groupId !in exact && names.any { LibraryGroupSuggestionPlanner.close(name, it) } }
                .map { it.first.groupId }
                .take(4)
            manga.id to (exact to close)
        }
        val found = LibraryGroupSuggestionPlanner.plan(library, groups).associateBy { it.manga.id }

        assertTrue(expected.values.count { it.second.isNotEmpty() } > 100)
        expected.forEach { (id, groupsOfTitle) ->
            val (exact, close) = groupsOfTitle
            val wanted = if (exact.size > 1) (exact + close).take(4) else close
            val actual = found[id]?.alternatives.orEmpty().map { it.groupId }
            val shown = if (found[id]?.confidence == Confidence.EXACT) 3 else 4
            assertEquals(wanted.take(shown), actual, library.first { it.id == id }.title)
        }
    }
}
