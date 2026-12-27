package tachiyomi.domain.category

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.CategoryChoices
import tachiyomi.domain.category.model.CategoryScope
import tachiyomi.domain.category.model.inTreeOrder
import tachiyomi.domain.category.model.promotedNames

class CategoryTreeTest {
    private fun category(id: Long, name: String, parentId: Long? = null, order: Long = id) =
        Category(id = id, name = name, order = order, flags = 0, hidden = false, parentId = parentId)

    private val default = category(0, "", order = -1)
    private val manga = category(1, "Manga")
    private val manhwa = category(2, "Manhwa")
    private val reading = category(3, "Reading", parentId = 1)
    private val onHold = category(4, "On hold", parentId = 1)
    private val manhwaReading = category(5, "Reading", parentId = 2)
    private val all = listOf(default, manga, manhwa, reading, onHold, manhwaReading)

    @Test
    fun `each main category is followed by its own sub-categories`() {
        all.shuffled().inTreeOrder() shouldContainExactly listOf(default, manga, reading, onHold, manhwa, manhwaReading)
    }

    @Test
    fun `flat categories keep their order`() {
        val flat = listOf(default, category(9, "B", order = 0), category(8, "A", order = 1))
        flat.inTreeOrder() shouldBe flat
    }

    @Test
    fun `nothing goes missing when a main category is missing, too deep, or Default`() {
        val lost = category(6, "Lost", parentId = 99)
        val tooDeep = category(7, "Too deep", parentId = 3)
        val inDefault = category(8, "In Default", parentId = 0)
        val self = category(9, "Self", parentId = 9)
        val arranged = (all + lost + tooDeep + inDefault + self).inTreeOrder()
        arranged.size shouldBe all.size + 4
        arranged.filter { it.id in 6..9 }.map { it.parentId } shouldBe listOf(null, null, null, null)
    }

    @Test
    fun `a promoted sub-category takes its main category's name along only on a clash`() {
        val categories = all + category(6, "Reading") + category(7, "On hold (Manga)")
        categories.promotedNames(manga) shouldBe mapOf(3L to "Reading (Manga)", 4L to "On hold")
        (categories + category(8, "Reading (Manga)")).promotedNames(manga)[3L] shouldBe "Reading (Manga) 2"
        // The deleted category's own name is free again
        (all + category(6, "Manga", parentId = 1)).promotedNames(manga)[6L] shouldBe "Manga"
    }

    @Test
    fun `a sub-category follows its main category until it has its own choice`() {
        val updating = CategoryChoices(all, included = setOf(1), excluded = setOf(4))
        updating.allows(listOf(1)) shouldBe true
        updating.allows(listOf(3)) shouldBe true
        updating.allows(listOf(4)) shouldBe false
        updating.allows(listOf(5)) shouldBe false
        // An exclusion always wins
        updating.allows(listOf(1, 4)) shouldBe false

        val excluded = CategoryChoices(all, included = setOf(3), excluded = setOf(1))
        excluded.allows(listOf(3)) shouldBe true
        excluded.allows(listOf(4)) shouldBe false
        excluded.allows(listOf(2)) shouldBe false

        CategoryChoices(all, emptySet(), emptySet()).allows(listOf(0)) shouldBe true
    }

    @Test
    fun `the library filter needs every included category, through any sub-category`() {
        val filter = CategoryChoices(all, included = setOf(1, 2), excluded = setOf(4))
        filter.matchesAll(listOf(3, 5)) shouldBe true
        filter.matchesAll(listOf(3)) shouldBe false
        filter.matchesAll(listOf(1, 2, 4)) shouldBe false
        CategoryChoices(all, emptySet(), emptySet()).matchesAll(emptyList()) shouldBe true
        CategoryChoices(all, setOf(1), emptySet()).matchesAll(emptyList()) shouldBe false
    }

    @Test
    fun `Other is only what no sub-category holds`() {
        val other = CategoryScope(anyOf = setOf(1), noneOf = setOf(3, 4))
        other.includes(listOf(1)) shouldBe true
        other.includes(listOf(1, 3)) shouldBe false
        other.includes(listOf(2)) shouldBe false
    }
}
