package exh.recs.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/** Regression guard for the Compose infinite-height crash reported in the quick-access panel. */
class RecommendationQuickAccessPanelSourceTest {

    @Test
    fun `scrollable quick access panel uses a finite max height instead of fill height`() {
        val text = Files.readAllLines(
            Path.of("src/main/java/exh/recs/settings/RecommendationSettingsSharedComponents.kt"),
        ).joinToString("\n")
        val panel = text.substringAfter("internal fun <T> EdgeQuickAccessPanel(")
            .substringBefore("// KMK v0.8.19: RecommendationCollectionQuickAccessDestination")

        assertTrue(panel.contains("val maxPanelHeight"))
        assertTrue(panel.contains(".heightIn(max = maxPanelHeight)"))
        assertFalse(
            panel.contains(".fillMaxHeight(EdgeQuickAccessPanelLayoutPolicy.MAX_HEIGHT_FRACTION)"),
            "fillMaxHeight plus wrapContentHeight can leave verticalScroll unbounded",
        )
    }

    @Test
    fun `For You has no edge panel over its cards and every state fills the page`() {
        val text = Files.readAllLines(
            Path.of("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt"),
        ).joinToString("\n")
        val content = text.substringAfter("fun PersonalRecommendationsContent(")

        // KMK v0.9.0: the side panel covered the last cover on a phone; Recommendation settings is in the For You menu
        assertFalse(
            text.contains("RecommendationSettingsQuickAccessPanel("),
            "For You must not draw the edge quick-access panel over its cards",
        )
        assertFalse(text.contains("EdgeQuickAccessPanelLayoutPolicy.MIN_TOUCH_TARGET_DP"), "No space is reserved for a panel that is gone")
        assertEquals(
            5,
            Regex("modifier = modifier\\.fillMaxSize\\(\\)").findAll(content).count(),
            "Offline, loading, empty, no-results, and populated content must share the inset",
        )
    }
}
