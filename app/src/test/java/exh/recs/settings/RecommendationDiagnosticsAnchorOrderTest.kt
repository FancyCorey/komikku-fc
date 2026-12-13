package exh.recs.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

// KMK v0.9.4
class RecommendationDiagnosticsAnchorOrderTest {

    private val screen = File("src/main/java/exh/recs/settings/RecommendationDiagnosticsSettingsScreen.kt").readText()

    /** Static `item(key = "…")` rows in the order the LazyColumn declares them. */
    private val declaredKeys = Regex("""item\(key = "([a-z_]+)"\)""")
        .findAll(screen.substringAfter("LazyColumn("))
        .map { it.groupValues[1] }
        .toList()

    @Test
    fun `the anchor list mirrors the rows in their declared order`() {
        // An information row with nothing to search for; it only shows when diagnostics found no issues.
        val notAnchors = setOf("source_diagnostics_no_issues")
        assertEquals(declaredKeys - notAnchors, RecommendationDiagnosticsAnchorOrder.KEYS)
    }

    @Test
    fun `Speed and data opens with Use less data`() {
        val speed = RecommendationDiagnosticsAnchorOrder.KEYS.filter { RecommendationDiagnosticsSection.SPEED_AND_DATA.includes(it) }
        assertEquals(listOf("data_saving_header", "data_saving_content"), speed.take(2))
    }

    @Test
    fun `search for Use less data lands on its row`() {
        val speed = RecommendationDiagnosticsAnchorOrder.KEYS.filter { RecommendationDiagnosticsSection.SPEED_AND_DATA.includes(it) }
        assertEquals(1, resolveAnchorIndex(speed, "data_saving_content"))
        assertEquals(speed.lastIndex, resolveAnchorIndex(speed, "clear_discovery_history"))
    }

    @Test
    fun `reset and taste diagnostics anchors count the rows rendered before them`() {
        val section = RecommendationDiagnosticsSection.TROUBLESHOOTING
        val quiet = RecommendationDiagnosticsAnchorOrder.visibleKeys(
            section,
            diagnosticsRows = listOf("source_diagnostics_no_issues", "copy_diagnostics"),
            hasSkippedSources = false,
        )
        val populated = RecommendationDiagnosticsAnchorOrder.visibleKeys(
            section,
            diagnosticsRows = listOf("safety_diagnostics", "runtime_health_warning", "copy_diagnostics"),
            hasSkippedSources = true,
        )
        assertEquals(3, resolveAnchorIndex(quiet, "reset_and_clear_header"))
        assertEquals(5, resolveAnchorIndex(populated, "reset_and_clear_header"))
        assertEquals(10, resolveAnchorIndex(populated, "taste_diagnostics_header"))
    }
}
