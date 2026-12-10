package exh.recs.loved

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.domain.taste.model.MangaRating

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30])
class RatedMangaChangeRatingComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun changingARatingOffersAllFourChoices() {
        var picked: MangaRating? = null
        compose.setContent {
            MaterialTheme {
                RatedMangaChangeRatingDialog(onSelect = { picked = it }, onDismiss = {})
            }
        }

        listOf("Love", "Like", "Dislike", "Not interested").forEach { label ->
            compose.onNodeWithText(label).assertIsDisplayed()
        }
        compose.onNodeWithText("Not interested").performClick()
        assertEquals(MangaRating.NOT_INTERESTED, picked)
    }
}
