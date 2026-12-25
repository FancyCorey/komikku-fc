package exh.recs

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.taste.model.MangaRating
import java.io.File

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "w320dp-h680dp")
class ForYouBulkTrackingToolbarComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun trackingIsADirectActionOnPhone() = render("for-you-track-locally-phone")

    @Test
    @Config(qualifiers = "w800dp-h680dp")
    fun trackingIsADirectActionOnTablet() = render("for-you-track-locally-tablet")

    private fun render(screenshot: String) {
        var trackingTaps = 0
        var hideTaps = 0
        val ratings = mutableListOf<MangaRating>()
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                ForYouSelectionBottomBar(
                    selectedCount = 13,
                    onRate = { ratings += it },
                    onNotInterested = { ratings += MangaRating.NOT_INTERESTED },
                    onClearRating = {},
                    onFindBestVersion = {},
                    onOpen = {},
                    onTrackLocally = { trackingTaps++ },
                    onHide = { hideTaps++ },
                    isSingleSelection = false,
                )
            }
        }
        compose.onNodeWithText("Track locally").assertIsDisplayed().performClick()
        assertEquals(1, trackingTaps)
        // Passing on manga is one tap at every width, and it is not a rating.
        compose.onNodeWithText("Hide").assertIsDisplayed().performClick()
        assertEquals(1, hideTaps)
        assertEquals(emptyList<MangaRating>(), ratings)
        compose.runOnIdle {
            val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 && it.height > 0 }
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val directory = File("build/reports/roborazzi").apply { mkdirs() }
            File(directory, "$screenshot.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
        compose.onNodeWithText("Rate").performClick()
        compose.onNodeWithText("Like").assertIsDisplayed()
        compose.onNodeWithText("Dislike").assertIsDisplayed()
        compose.onNodeWithText("Love").assertIsDisplayed().performClick()
        compose.onNodeWithText("Rate").performClick()
        compose.onNode(hasText("Not interested") and hasAnyAncestor(isPopup())).assertIsDisplayed().performClick()
        assertEquals(listOf(MangaRating.LOVE, MangaRating.NOT_INTERESTED), ratings)
    }
}
