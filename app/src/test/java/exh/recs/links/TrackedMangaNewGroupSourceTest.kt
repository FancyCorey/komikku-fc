package exh.recs.links

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class TrackedMangaNewGroupSourceTest {

    private val source = Files.readAllLines(Path.of("src/main/java/exh/recs/links/TrackedMangaGroupActions.kt")).joinToString("\n")

    @Test
    fun `New group searches other sources so several versions can be ticked`() {
        val handler = source.substringAfter("onCreateGroup = {").substringBefore("},")
        assertTrue(handler.contains("CrossExtensionMatchScreen.fromMode("), "New group opens the other-sources search")
        assertTrue(handler.contains("CrossExtensionMatchMode.Group"), "in its grouping mode")
        assertFalse(source.contains("TrackedGroupPicker.CREATE"), "the single-choice list it replaced is gone")
    }

    @Test
    fun `the group panel reloads when the reader comes back`() {
        assertTrue(source.contains("val onTop = navigator.lastItem === this"))
        assertTrue(source.contains("LaunchedEffect(onTop)"))
    }
}
