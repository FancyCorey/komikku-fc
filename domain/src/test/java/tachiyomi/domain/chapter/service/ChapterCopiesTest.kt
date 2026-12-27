package tachiyomi.domain.chapter.service

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter

class ChapterCopiesTest {
    private var nextId = 1L

    private fun chapter(number: Double, group: String?, read: Boolean = false, page: Long = 0, bookmark: Boolean = false) =
        Chapter.create().copy(
            id = nextId,
            sourceOrder = nextId++,
            chapterNumber = number,
            scanlator = group,
            read = read,
            lastPageRead = page,
            bookmark = bookmark,
        )

    private fun List<Chapter>.shown(preferred: String? = null): List<Pair<Double, String?>> {
        val hidden = copiesFromOtherGroups(preferred)
        return filterNot { it.id in hidden }.map { it.chapterNumber to it.scanlator }
    }

    @Test
    fun `the group with the most chapters is kept, others fill the gaps`() {
        val chapters = listOf(
            chapter(3.0, "Fast"),
            chapter(1.0, "Fast"),
            chapter(1.0, "Main"),
            chapter(2.0, "Main"),
            chapter(4.0, "Main"),
        )
        chapters.shown() shouldBe listOf(3.0 to "Fast", 1.0 to "Main", 2.0 to "Main", 4.0 to "Main")
    }

    @Test
    fun `the preferred group comes before the biggest, and the one being read before that`() {
        val unread = listOf(chapter(1.0, "Small"), chapter(1.0, "Big"), chapter(2.0, "Big"))
        unread.shown(preferred = "Small") shouldBe listOf(1.0 to "Small", 2.0 to "Big")

        val reading = listOf(
            chapter(1.0, "Small", read = true),
            chapter(1.0, "Big"),
            chapter(2.0, "Small"),
            chapter(2.0, "Big"),
            chapter(3.0, "Big"),
        )
        reading.shown() shouldBe listOf(1.0 to "Small", 2.0 to "Small", 3.0 to "Big")
    }

    @Test
    fun `a chapter that was read, started or bookmarked is never replaced by an untouched copy`() {
        for (touched in listOf(chapter(1.0, "A", read = true), chapter(1.0, "A", page = 3), chapter(1.0, "A", bookmark = true))) {
            listOf(chapter(1.0, "B"), touched, chapter(2.0, "B")).shown(preferred = "B") shouldBe
                listOf(1.0 to "A", 2.0 to "B")
        }
    }

    @Test
    fun `parts, notices and chapters from one or no named group all stay`() {
        val chapters = listOf(
            chapter(1.0, "A"),
            chapter(1.0, "A"),
            chapter(-1.0, "A"),
            chapter(-1.0, "B"),
            chapter(5.0, null),
            chapter(5.0, " "),
        )
        chapters.copiesFromOtherGroups(null) shouldBe emptySet()
        emptyList<Chapter>().copiesFromOtherGroups("A") shouldBe emptySet()
    }
}
