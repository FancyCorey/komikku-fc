package exh.recs.matching

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class CrossSourceIdentityReviewNavigationTest {
    @Test
    fun linkedSettingsAndPairReviewPushTheSameGroupManager() {
        val settings = File("src/main/java/exh/recs/settings/RecommendationDiagnosticsSettingsScreen.kt").readText()
        val sections = File("src/main/java/exh/recs/settings/RecommendationDiagnosticsSection.kt").readText()
        val review = File("src/main/java/exh/recs/matching/CrossSourceIdentityReviewScreen.kt").readText()

        assertTrue(sections.substringAfter("LINKED_VERSIONS(").substringBefore("FOCUS_MODES(").contains("manage_link_groups"))
        val manageSetting = settings.substringAfter("item(key = \"manage_link_groups\")")
            .substringBefore("item(key = \"identity_review\")")
        assertTrue(manageSetting.contains("navigator.push(LinkGroupManagementScreen())"))
        assertTrue(settings.contains("navigator.push(CrossSourceIdentityReviewScreen())"))
        assertTrue(review.substringBefore("LazyRow(").contains("navigator.push(LinkGroupManagementScreen())"))
    }
}
