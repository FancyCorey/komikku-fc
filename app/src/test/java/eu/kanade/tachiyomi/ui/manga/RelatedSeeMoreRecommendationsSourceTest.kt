package eu.kanade.tachiyomi.ui.manga

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class RelatedSeeMoreRecommendationsSourceTest {

    private fun read(path: String) = Files.readAllLines(Path.of(path)).joinToString("\n")

    @Test
    fun `See more recommendations closes the suggestions first so Back returns to the manga`() {
        val screen = read("src/main/java/eu/kanade/tachiyomi/ui/manga/MangaScreen.kt")
        val handler = screen.substringAfter("onSeeMoreRecommendations = ").substringBefore("\n                    )")
        val close = handler.indexOf("showingRelatedMangasScreen.value = false")
        val open = handler.indexOf("openRecommends(navigator, mainSource, successState.manga)")
        assertTrue(close in 0 until open, "the suggestions page must close before the recommendation page opens")

        val related = read("src/main/java/eu/kanade/tachiyomi/ui/manga/RelatedMangasScreen.kt")
        assertTrue(
            related.contains("onSeeMoreRecommendations != null && !bulkFavoriteState.selectionMode"),
            "the button shows only when the source offers recommendations and nothing is being selected",
        )
    }
}
