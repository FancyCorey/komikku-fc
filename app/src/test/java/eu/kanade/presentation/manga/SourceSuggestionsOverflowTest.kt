package eu.kanade.presentation.manga

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class SourceSuggestionsOverflowTest {

    @Test
    fun `overflow placement follows the master switch automatic expansion and source availability`() {
        assertTrue(showSourceSuggestionsInOverflow(enabled = true, autoExpand = false, inOverflow = true, hasSource = true))
        assertFalse(showSourceSuggestionsInOverflow(enabled = false, autoExpand = false, inOverflow = true, hasSource = true))
        assertFalse(showSourceSuggestionsInOverflow(enabled = true, autoExpand = true, inOverflow = true, hasSource = true))
        assertFalse(showSourceSuggestionsInOverflow(enabled = true, autoExpand = false, inOverflow = false, hasSource = true))
        assertFalse(showSourceSuggestionsInOverflow(enabled = true, autoExpand = false, inOverflow = true, hasSource = false))
    }

    @Test
    fun `both manga layouts apply the overflow visibility rule`() {
        val screen = File("src/main/java/eu/kanade/presentation/manga/MangaScreen.kt").readText()
        assertEquals(
            2,
            Regex("""onClickRelatedMangas = onRelatedMangasScreenClick.takeIf \{\s*showSourceSuggestionsInOverflow\(""")
                .findAll(screen)
                .count(),
        )
    }
}
