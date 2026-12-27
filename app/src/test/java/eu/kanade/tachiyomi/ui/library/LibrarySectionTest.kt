package eu.kanade.tachiyomi.ui.library

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.model.Category

class LibrarySectionTest {
    private val manga = Category(1, "Manga", 0, 0, false)
    private val reading = Category(2, "Reading", 1, 0, false, parentId = 1)
    private val completed = Category(3, "Completed", 2, 0, false, parentId = 1)
    private val categoriesOf = mapOf(
        10L to listOf(1L),
        11L to listOf(2L),
        12L to listOf(1L, 2L, 3L),
        13L to listOf(3L, 9L),
    )

    private fun sections(ids: List<Long>, subs: List<Category> = listOf(reading, completed)) =
        LibrarySection.of(manga, subs, ids, { categoriesOf.getValue(it) }, categoriesOf.values.toSet())

    @Test
    fun `each manga shows once in All, and the sorting of the main category is kept`() {
        val sections = sections(listOf(13, 12, 11, 10))
        sections.map { it.id to it.mangaIds } shouldBe listOf(
            LibrarySection.ALL to listOf(13L, 12L, 11L, 10L),
            2L to listOf(12L, 11L),
            3L to listOf(13L, 12L),
            LibrarySection.OTHER to listOf(10L),
        )
    }

    @Test
    fun `there is no row without sub-categories, and no Other without anything in it`() {
        sections(listOf(10, 11), subs = emptyList()) shouldBe emptyList()
        LibrarySection.of(manga, listOf(reading), listOf(11), { listOf(2L) }, setOf(listOf(2L))).map { it.id } shouldBe
            listOf(LibrarySection.ALL, 2L)
    }

    @Test
    fun `Other stays while a search finds nothing in it`() {
        sections(listOf(11)).last().let {
            it.id shouldBe LibrarySection.OTHER
            it.mangaIds shouldBe emptyList()
        }
    }

    @Test
    fun `updating checks what is showing`() {
        val (all, inReading, _, other) = sections(listOf(10, 11, 12, 13))
        categoriesOf.filterValues(all.scope::includes).keys shouldBe setOf(10L, 11L, 12L, 13L)
        categoriesOf.filterValues(inReading.scope::includes).keys shouldBe setOf(11L, 12L)
        categoriesOf.filterValues(other.scope::includes).keys shouldBe setOf(10L)
    }

    @Test
    fun `picks survive a restart and damaged values are ignored`() {
        val picks = mapOf(1L to 2L, 5L to LibrarySection.OTHER, 6L to LibrarySection.ALL)
        LibrarySection.readPicks(LibrarySection.savePicks(picks)) shouldBe picks
        LibrarySection.readPicks(setOf("", "1", "a:b", "1:2:3", "7:8")) shouldBe mapOf(7L to 8L)
    }
}
