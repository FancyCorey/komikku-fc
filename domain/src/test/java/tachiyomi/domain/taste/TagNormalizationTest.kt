package tachiyomi.domain.taste

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.taste.model.normalizeTag
import java.util.Locale

class TagNormalizationTest {

    @Test
    fun `tags are cleaned up the same way as with the old patterns`() {
        val tags = listOf(
            "Sci-Fi", "Girls' Love", "  Slice of   Life ", "", " ", "---", "4-Koma", "Boys’ Love", "ShOuJo",
            "Isekai/Reincarnation (Villainess)", "日常", "異世界 転生", "로맨스", "Приключения", "Comédie", "Come\u0301die",
            "Ⅱ part", "x²", "½ price", "٣ أكشن", "İstanbul", "Straße", "tag_with_underscores", "emoji 😀 tag", "𝒜ction",
            "a\u00a0b", "tab\tand\nline", "-lead", "trail-", "हिन्दी",
        )
        tags.forEach { assertEquals(withPatterns(it), it.normalizeTag(), it) }
    }

    @Test
    fun `examples stay as they are saved`() {
        assertEquals("sci fi", "Sci-Fi".normalizeTag())
        assertEquals("girls love", "Girls Love".normalizeTag())
    }

    private fun withPatterns(tag: String) = tag.lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .replace(Regex(" +"), " ")
        .trim()
}
