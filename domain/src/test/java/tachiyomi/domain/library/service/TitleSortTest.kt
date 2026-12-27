package tachiyomi.domain.library.service

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class TitleSortTest {
    @Test
    fun `only a whole word in front is left out`() {
        listOf("the promised", "a silent", "an hour", "thesis", "another", "a", "the ", "in the a").map {
            it.withoutLeadingArticle()
        } shouldBe listOf("promised", "silent", "hour", "thesis", "another", "a", "the ", "in the a")
    }
}
