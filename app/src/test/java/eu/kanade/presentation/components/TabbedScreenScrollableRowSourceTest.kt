package eu.kanade.presentation.components

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// KMK v0.8.25 -->
/** With five Browse tabs a fixed row cut "Sources" and "Extensions" short on a phone; more than four tabs scroll instead. */
class TabbedScreenScrollableRowSourceTest {
    private val source = File("src/main/java/eu/kanade/presentation/components/TabbedScreen.kt").readText().replace("\r\n", "\n")

    @Test
    fun `crowded labels can switch smaller tab sets to scrolling`() {
        assertTrue(source.contains("tabs.size > FIXED_TAB_ROW_MAX || tabLabelsNeedScroll(maxWidth, labels, tabs.map { it.badgeNumber })"))
        assertTrue(source.contains("private const val FIXED_TAB_ROW_MAX = 4"))
        assertTrue(source.contains("PrimaryScrollableTabRow("))
        assertTrue(source.contains("PrimaryTabRow("), "tabs that fit can keep equal widths")
    }
}
// KMK <--
