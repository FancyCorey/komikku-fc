package exh.recs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** v0.8.25: arranging the For You sources on the page itself. */
class ForYouArrangeSourcesTest {

    private val tab = File("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt").readText()
    private val panel = File("src/main/java/exh/recs/ForYouArrangeSources.kt").readText()

    @Test
    fun `the For You menu offers Arrange sources and the settings model exists only while arranging`() {
        assertTrue(tab.contains("title = stringResource(KMR.strings.rec_arrange_sources)"))
        assertTrue(tab.contains("arrangingTrackerLists = false\n                    arrangingSources = true"))
        assertTrue(tab.contains("var arrangingSources by rememberSaveable { mutableStateOf(false) }"))
        assertEquals(1, Regex("RecommendationsSettingsScreenModel\\(\\)").findAll(tab).count())
        val arranging = tab.substringAfter("if (arrangingSources) {").substringBefore("} else Box(")
        assertTrue(arranging.contains("rememberScreenModel { exh.recs.settings.RecommendationsSettingsScreenModel() }"))
        assertTrue(arranging.contains("if (arrangementChanged) screenModel.refresh()"))
    }

    @Test
    fun `the panel reuses the Settings rows and the Settings model for ordering`() {
        assertTrue(panel.contains("SourcePriorityItem("))
        assertTrue(panel.contains("screenModel.setSourceOrder(sourcesState.map { it.id }, /* KMK --> */ movedSourceId = item.id /* KMK <-- */)"))
        assertTrue(panel.contains("screenModel.setSourceIncluded(source.id, enabled)"))
        assertTrue(panel.contains("rememberSaveable(stateSaver = arrangementSaver)"))
        assertTrue(panel.contains("screenModel.state.value.savingSourceIds.isEmpty()"))
        assertTrue(panel.contains("BackHandler(onBack = finish)"), "Back leaves the mode the same way as Done")
        assertTrue(panel.contains("onMoveUp") && panel.contains("onMoveDown"), "reordering has a non-drag alternative")
    }
}
