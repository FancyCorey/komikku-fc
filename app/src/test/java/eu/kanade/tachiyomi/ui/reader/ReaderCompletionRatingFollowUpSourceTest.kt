package eu.kanade.tachiyomi.ui.reader

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** Keeps completion-rating navigation alive long enough to launch the other-version follow-up. */
class ReaderCompletionRatingFollowUpSourceTest {

    @Test
    fun `other-version activity launches before completion dialog dismissal`() {
        val source = File("src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt").readText()
        val handler = source.substringAfter("                is ReaderViewModel.Dialog.ChapterCompletionRatingGroupOffer ->")
            .substringBefore("// KMK <--")
        val launch = handler.indexOf("startActivity(")
        val dismiss = handler.indexOf("onDismissRequest()")

        assertTrue(launch >= 0, "completion rating follow-up must launch the existing MainActivity route")
        assertTrue(dismiss > launch, "dialog dismissal must happen after the follow-up launch")
        assertTrue(handler.contains("OPEN_CROSS_EXTENSION_MATCH_FOR_RATING"))
    }

    @Test
    fun `reader uses the shared configurable follow-up policy for all rating values`() {
        val activity = File("src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt").readText()
        val prompt = activity.substringAfter("is ReaderViewModel.Dialog.ChapterCompletionRating -> {")
            .substringBefore("is ReaderViewModel.Dialog.ChapterCompletionRatingGroupOffer -> {")
        for (rating in listOf("LOVE", "LIKE", "DISLIKE")) {
            assertTrue(prompt.contains("rateFromChapterCompletionPrompt(dialog.mangaId, tachiyomi.domain.taste.model.MangaRating.$rating)"))
        }
        assertTrue(prompt.contains("markNotInterestedFromChapterCompletionPrompt(dialog.mangaId)"))

        val viewModel = File("src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderViewModel.kt").readText()
        val rate = viewModel.substringAfter("fun rateFromChapterCompletionPrompt(").substringBefore("private suspend fun ratingTargets(")
        val notInterested = viewModel.substringAfter("fun markNotInterestedFromChapterCompletionPrompt(")
            .substringBefore("fun dismissChapterCompletionPrompt(")
        for ((handler, selectedRating) in listOf(rate to "rating", notInterested to "MangaRating.NOT_INTERESTED")) {
            assertTrue(handler.contains("ChapterCompletionRatingPolicy.decide("), "policy for $selectedRating")
            assertTrue(handler.contains("selectedRating = $selectedRating,"))
            assertTrue(handler.contains("followUpEnabled = sourcePreferencesForRatingPrompt.chapterCompletionRatingOtherVersionsPromptEnabled().get()"))
            assertTrue(handler.contains("ChapterCompletionRatingPolicy.Decision.NO_OP_ALREADY_RATED"))
            val write = handler.indexOf("setMangaTasteBatch.awaitWithUndo(")
            val followUp = handler.indexOf("ChapterCompletionRatingPolicy.Decision.APPLY_WITH_FOLLOW_UP")
            val offer = handler.indexOf("Dialog.ChapterCompletionRatingGroupOffer(")
            assertTrue(write >= 0 && followUp > write && offer > followUp, "write before the configured offer for $selectedRating")
            val offerArguments = handler.substring(offer).substringBefore(')')
            assertTrue(offerArguments.contains("$selectedRating.value"), "forward the selected rating $selectedRating")
        }
    }

    @Test
    fun `main activity preserves the selected rating and uses the alternate-version route`() {
        val source = File("src/main/java/eu/kanade/tachiyomi/ui/main/MainActivity.kt").readText()
        val handler = source.substringAfter("Constants.OPEN_CROSS_EXTENSION_MATCH_FOR_RATING ->")
            .substringBefore("Constants.OPEN_OCR_SEARCH")

        assertTrue(handler.contains("CROSS_EXTENSION_MATCH_MANGA_ID_EXTRA"))
        assertTrue(handler.contains("CROSS_EXTENSION_MATCH_RATING_EXTRA"))
        assertTrue(handler.contains("MangaRating.fromValue"))
        assertTrue(handler.contains("CrossExtensionMatchMode.Rating(rating)"))
        assertTrue(handler.contains("CrossExtensionMatchScreen.fromMode"))
    }

    @Test
    fun `alternate-version failure keeps the action recoverable`() {
        val source = File("src/main/java/exh/recs/matching/CrossExtensionMatchScreenModel.kt").readText()

        val apply = source.substringAfter("private fun apply(onComplete: () -> Unit) {")
            .substringBefore("if (completed && state.value.automaticSummary == null) onComplete()")
        assertTrue(apply.contains("var completed = false"))
        val failure = apply.substringAfter("catch (e: CancellationException)").substringBefore("} finally {")
        assertTrue(failure.contains("throw e"))
        assertTrue(failure.contains("CrossSourceIdentityMutationResult.FAILED"))
        assertFalse(failure.contains("onComplete()"))
        assertFalse(failure.contains("completed = true"))
        assertTrue(source.contains("if (completed && state.value.automaticSummary == null) onComplete()"))
    }

    @Test
    fun `successful alternate-version apply returns to the reader flow`() {
        val source = File("src/main/java/exh/recs/matching/CrossExtensionMatchScreen.kt").readText()

        // Apply closes any tracking summary, then returns through onComplete.
        assertTrue(source.contains("screenModel.applyRating(complete)"))
        assertTrue(source.contains("onComplete = { navigator.pop() }"))
    }
}
