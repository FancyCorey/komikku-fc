package exh.recs.loved

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class RatedMangaOtherVersionsSelectionCleanupSourceTest {

    @Test
    fun `alternate version actions clear rated selection before leaving selection mode`() {
        val source = File("src/main/java/exh/recs/loved/RatedMangaScreen.kt").readText()

        assertSelectionRoute(source, "FindOtherVersions", "Group")
        assertSelectionRoute(source, "FavoriteOtherVersions", "Favorite")
    }

    private fun assertSelectionRoute(source: String, action: String, mode: String) {
        val route = Regex(
            """RatedSelectionActionKind\.$action -> selectedItem\?\.let \{\s+""" +
                """onClearSelection\(\)\s+""" +
                """navigator\.push\(CrossExtensionMatchScreen\.fromMode\(it\.taste\.mangaId, CrossExtensionMatchMode\.$mode\)\)""",
        )
        assertEquals(2, route.findAll(source).count(), action)
    }

    @Test
    fun `item menu opens grouping and library actions separately`() {
        val source = File("src/main/java/exh/recs/loved/RatedMangaScreen.kt").readText()
            .substringAfter("private fun RatedMangaItemMenu(")

        assertItemRoute(source, "find", "Group")
        assertItemRoute(source, "favorite", "Favorite")
    }

    private fun assertItemRoute(source: String, action: String, mode: String) {
        val route = Regex(
            """rated_manga_action_${action}_other_versions\)\) \},\s+""" +
                """onClick = \{\s+onDismiss\(\)\s+navigator\.push\(\s+""" +
                """CrossExtensionMatchScreen\.fromMode\(item\.taste\.mangaId, CrossExtensionMatchMode\.$mode\),""",
        )
        assertTrue(route.containsMatchIn(source), action)
    }

    @Test
    fun `matching cards keep active selection local to the matching route`() {
        val matchScreen = File("src/main/java/exh/recs/matching/CrossExtensionMatchScreen.kt").readText()

        assertTrue(matchScreen.contains("selection = selectedMangaList"))
        assertTrue(
            matchScreen.contains(
                "MangaIdentityKey(manga.source, manga.url) in state.selectedKeys",
            ),
        )
        assertTrue(matchScreen.contains("isSelected = { manga ->"))
    }
}
