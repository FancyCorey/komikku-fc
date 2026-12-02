package exh.recs

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.manga.model.Manga

// KMK v0.9.0: Why this? names what raised and what lowered a For You pick
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "w360dp-h800dp-xxhdpi")
class WhyThisDialogComposeTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun explainsMatchesLoweredTagsAndTheLovedTitle() {
        val tags = listOf("action", "martial arts", "murim", "school", "revenge", "comedy", "drama", "shounen", "academy", "magic")
        val score = ForYouScoreSnapshot(
            score = 9.0,
            matchedGroups = listOf("action", "murim", "martial arts"),
            canonicalTagCount = tags.size,
            tagCountFactor = 0.7,
            closeToLoved = "Nano Machine",
            loweredBy = listOf("martial arts"),
            blocked = false,
        )
        val card = PersonalRecommendation(
            manga = Manga.create().copy(ogTitle = "Murim Academy ", ogGenre = tags),
            score = score.score,
            matchedGroups = score.matchedGroups,
            scoreSnapshot = score,
            sourcePlacement = ForYouSourcePlacement(score, scorePosition = 4, exposurePosition = 1, rowPosition = 1),
            topPicksPlacement = ForYouTopPicksPlacement(occurrenceBonus = 0.3, boostedSourceBonus = 0.2),
        )
        compose.setContent { MaterialTheme { WhyThisDialog(card, onDismiss = {}) } }

        compose.onNodeWithText("Why this?").assertIsDisplayed()
        compose.onNodeWithText("Murim Academy").assertIsDisplayed()
        compose.onNodeWithText("Very close to Nano Machine, which you loved.").assertIsDisplayed()
        compose.onNodeWithText("Matches your taste: Action, Murim").assertIsDisplayed()
        compose.onNodeWithText("Lowered by: Martial arts").assertIsDisplayed()
        compose.onNodeWithText("It lists 10 tags, so each one counts a little less.").assertIsDisplayed()
        compose.onNodeWithText("Appeared in results from more than one source.").assertIsDisplayed()
        compose.onNodeWithText("Moved up in the source row based on what For You has shown before.").assertDoesNotExist()
    }
}
