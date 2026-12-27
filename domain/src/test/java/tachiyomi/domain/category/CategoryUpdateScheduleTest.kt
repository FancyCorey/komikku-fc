package tachiyomi.domain.category

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.CategoryUpdateInterval
import tachiyomi.domain.category.model.CategoryUpdateSchedule

class CategoryUpdateScheduleTest {
    private val day = 24 * 60 * 60 * 1000L
    private val now = 100 * day

    // Manga (1) has Reading (2) and Finished (3); Manhwa (4) stands alone
    private val categories = listOf(category(0), category(1), category(2, 1), category(3, 1), category(4))

    private fun category(id: Long, parent: Long? = null) =
        Category(id = id, name = "$id", order = id, flags = 0, hidden = false, parentId = parent)

    private fun schedule(
        vararg chosen: Pair<Long, CategoryUpdateInterval>,
        lastChecked: Map<Long, Long> = emptyMap(),
    ) = CategoryUpdateSchedule(categories, mapOf(*chosen), lastChecked, now)

    @Test
    fun `without any choice every manga is checked and nothing is remembered`() {
        val schedule = schedule()
        listOf(emptyList(), listOf(0L), listOf(2L), listOf(1L, 4L)).forEach {
            schedule.isDue(it, emptySet()) shouldBe true
        }
        schedule.checked() shouldBe emptyMap()
    }

    @Test
    fun `a category waits until its interval has passed`() {
        fun due(daysAgo: Double) = schedule(
            4L to CategoryUpdateInterval.WEEKLY,
            lastChecked = mapOf(4L to now - (daysAgo * day).toLong()),
        ).isDue(listOf(4), emptySet())

        due(1.0) shouldBe false
        due(6.5) shouldBe false
        // Updates don't run at the exact same time of day
        due(6.95) shouldBe true
        due(8.0) shouldBe true
        // The clock was set back
        due(-3.0) shouldBe true
    }

    @Test
    fun `a sub-category follows its main category unless it chose for itself`() {
        val schedule = schedule(
            1L to CategoryUpdateInterval.MONTHLY,
            2L to CategoryUpdateInterval.EVERY_UPDATE,
            lastChecked = mapOf(1L to now - day, 3L to now - day),
        )
        schedule.isDue(listOf(1), emptySet()) shouldBe false
        schedule.isDue(listOf(3), emptySet()) shouldBe false
        schedule.isDue(listOf(2), emptySet()) shouldBe true
    }

    @Test
    fun `a manga in several categories follows the one checked most often`() {
        val schedule = schedule(4L to CategoryUpdateInterval.MONTHLY, lastChecked = mapOf(4L to now - day))
        schedule.isDue(listOf(4), emptySet()) shouldBe false
        schedule.isDue(listOf(4, 2), emptySet()) shouldBe true
        // Only the categories that are part of automatic updates count
        schedule.isDue(listOf(4, 2), setOf(4)) shouldBe false
    }

    @Test
    fun `only the categories that were checked get a new time`() {
        val schedule = schedule(
            1L to CategoryUpdateInterval.WEEKLY,
            4L to CategoryUpdateInterval.WEEKLY,
            // 2 no longer has an interval of its own choosing, 99 was deleted
            2L to CategoryUpdateInterval.EVERY_UPDATE,
            lastChecked = mapOf(1L to now - day, 3L to now - day, 2L to now - day, 99L to now - day),
        )
        schedule.checked() shouldBe mapOf(1L to now - day, 3L to now - day, 4L to now)
    }

    @Test
    fun `times survive saving, and damaged ones are ignored`() {
        val times = mapOf(1L to now, 4L to 5L)
        CategoryUpdateSchedule.decode(CategoryUpdateSchedule.encode(times)) shouldBe times
        CategoryUpdateSchedule.decode(setOf("", "1", "a:1", "2:b", "3:7")) shouldBe mapOf(3L to 7L)
    }
}
