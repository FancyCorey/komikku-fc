package exh.recs.matching

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w320dp-h640dp-xhdpi", fontScale = 2f)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IdentityReviewPaginationComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun showsTheTotalAndCanJumpBetweenTheFirstAndLastPageAtLargeTextSize() {
        val index = mutableIntStateOf(0)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(320.dp)) {
                    IdentityReviewPagination(index.intValue, pageCount = 125, enabled = true) {
                        index.intValue = it
                    }
                }
            }
        }
        compose.onNodeWithText("Page 1 of 125").assertIsDisplayed()
        compose.onNodeWithContentDescription("First page").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Last page").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Page 125 of 125").assertIsDisplayed()
        compose.onNodeWithContentDescription("Next page").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Previous page").performClick()
        compose.onNodeWithText("Page 124 of 125").assertIsDisplayed()
        compose.onNodeWithContentDescription("First page").performClick()
        compose.onNodeWithText("Page 1 of 125").assertIsDisplayed()
    }
}
