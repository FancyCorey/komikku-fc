package exh.recs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class ForYouRecoveryAndArrangementRegressionTest {
    @Test
    fun `settled failures keep the feed rows when no source returned a title`() {
        assertEquals(ForYouSettledPresentation.SourceFailures, forYouSettledPresentation(true, false, 2))
        assertEquals(ForYouSettledPresentation.SourceFailures, forYouSettledPresentation(true, false, 1))
        assertEquals(ForYouSettledPresentation.NoMatches, forYouSettledPresentation(true, false, 0))
    }

    @Test
    fun `partial success and retry keep the feed visible`() {
        assertEquals(ForYouSettledPresentation.Feed, forYouSettledPresentation(true, true, 1))
        assertEquals(ForYouSettledPresentation.Feed, forYouSettledPresentation(false, true, 1))
        assertEquals(ForYouSettledPresentation.Feed, forYouSettledPresentation(false, false, 1))
    }

    @Test
    fun `arrangement changes include order and net effective eligibility`() {
        val before = arrangement()
        assertNotEquals(before, arrangement(order = listOf(2L, 1L)))
        assertNotEquals(before, arrangement(order = emptyList()))
        assertNotEquals(before, arrangement(disabled = setOf(1L)))
        assertNotEquals(before, arrangement(disliked = setOf(2L)))
        assertEquals(before, arrangement())
        assertEquals(arrangement(disliked = setOf(1L)), arrangement(disabled = setOf(1L)))
        assertEquals(arrangement(qualityDisliked = setOf(1L)), arrangement(disabled = setOf(1L), qualityDisliked = setOf(1L)))
    }

    @Test
    fun `clear focus cannot save draft chapters but apply still does`() {
        val tab = File("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt").readText()
        val dialogActions = tab.substringAfter("FocusDraftActions(", "").substringBefore("if (saveAsDialogOpen)")
        val apply = dialogActions.substringAfter("onApply = {", "")
        val clear = dialogActions.substringAfter("onClear = {", "").substringBefore("onSaveAs = {")
        assertTrue(apply.contains("screenModel.setMinChapterCount(pendingMinChapters)"))
        assertTrue(apply.contains("screenModel.setActiveFocus(focusCriteria)"))
        assertFalse(clear.contains("setMinChapterCount("))
        assertTrue(clear.contains("screenModel.setActiveFocus(RecommendationFocusPolicy.FocusCriteria.EMPTY)"))
    }

    @Test
    fun `saved modes are observed only inside Focus and edits read current storage`() {
        val tab = File("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt").readText()
        val model = File("src/main/java/exh/recs/BrowsePersonalRecommendationsScreenModel.kt").readText()
        assertFalse(tab.substringBefore("if (focusDialogOpen) {").contains("screenModel.savedFocusModes"))
        val dialog = tab.substringAfter("if (focusDialogOpen) {", "").substringBefore("if (saveAsDialogOpen)")
        assertTrue(dialog.contains("screenModel.savedFocusModes"))
        assertTrue(model.contains("savedFocusModes by lazy"))
        assertTrue(model.contains("SavedFocusModeStore.parse(savedFocusModes.get())"))
    }

    @Test
    fun `Focus mounts draft actions outside the tag list and matching before the catalogue`() {
        val tab = File("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt").readText()
        val focus = tab.substringAfter("if (focusDialogOpen) {", "").substringBefore("if (saveAsDialogOpen)")
        val list = focus.substringBefore("confirmButton = {")
        val actions = focus.substringAfter("confirmButton = {", "")
        val draft = list.substringAfter("beforeTags = {", "").substringBefore("if (savedFocusModes.isNotEmpty())")

        assertTrue(draft.contains("FocusMatchOptions(focusInclude.size, focusMatchAll"))
        assertFalse(list.contains("FocusDraftActions("))
        assertTrue(actions.contains("FocusDraftActions("))
        assertTrue(actions.contains("canSave = focusCriteria.isActive"))
        assertTrue(actions.contains("onSaveAs = { saveAsDialogOpen = true }"))
    }

    @Test
    fun `arrangement read failures leave a retry and do not report a confirmed change`() {
        val panel = File("src/main/java/exh/recs/ForYouArrangeSources.kt").readText()
        val finish = panel.substringAfter("val finish: () -> Unit").substringBefore("BackHandler")
        assertTrue(finish.contains("onDone(before != screenModel.readForYouArrangement())"))
        assertTrue(finish.contains("exitReadFailed = true"))
        assertTrue(panel.contains("if (exitReadFailed) finish()"))
        assertFalse(panel.contains("withTimeoutOrNull"))
    }

    private fun arrangement(
        order: List<Long> = listOf(1L, 2L),
        disabled: Set<Long> = emptySet(),
        disliked: Set<Long> = emptySet(),
        qualityDisliked: Set<Long> = emptySet(),
    ) = ForYouArrangementSnapshot.from(order, disabled, disliked, qualityDisliked)
}
