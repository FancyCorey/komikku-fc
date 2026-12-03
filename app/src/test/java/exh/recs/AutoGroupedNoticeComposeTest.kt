package exh.recs

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// KMK v0.9.0: the For You note names the group each manga joined, and tapping a name opens that group
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "w360dp-h800dp-xxhdpi")
class AutoGroupedNoticeComposeTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun groupNamesAreShownAndOpenTheirGroup() {
        val opened = mutableListOf<String>()
        val joined = listOf(
            BrowsePersonalRecommendationsScreenModel.AutoGrouped("Solo Max-Level Newbie", "e1", "group-1"),
            BrowsePersonalRecommendationsScreenModel.AutoGrouped("Nano Machine", "e2", "group-2"),
            BrowsePersonalRecommendationsScreenModel.AutoGrouped("Nano Machine", "e3", "group-2"),
            BrowsePersonalRecommendationsScreenModel.AutoGrouped("Overgeared", "e4", "group-3"),
            BrowsePersonalRecommendationsScreenModel.AutoGrouped("Omniscient Reader", "e5", "group-4"),
        )
        val visible = mutableStateOf(true)
        compose.setContent {
            MaterialTheme {
                if (visible.value) {
                    AutoGroupedNotice(
                        joined = joined,
                        modifier = Modifier,
                        onUndo = {},
                        onDismiss = { visible.value = false },
                        onOpenGroup = { opened += it },
                    )
                }
            }
        }

        compose.onNodeWithText("5 manga joined their groups").assertIsDisplayed()
        compose.onNodeWithText("Added to Solo Max-Level Newbie").assertIsDisplayed()
        compose.onNodeWithText("and 1 more").assertIsDisplayed()
        compose.onNode(hasText("Added to Nano Machine") and hasClickAction()).performClick()
        compose.runOnIdle { assertEquals(listOf("group-2"), opened) }
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithText("5 manga joined their groups").assertDoesNotExist()
        compose.onNodeWithText("Added to Solo Max-Level Newbie").assertDoesNotExist()
    }

    // KMK v0.9.0: See all opens every manga that joined on the bulk tracking page, where a wrong group can be changed
    @Test
    fun seeAllOpensEveryJoinedMangaOnTheBulkPage() {
        val joined = (1..10).map {
            BrowsePersonalRecommendationsScreenModel.AutoGrouped("Title $it", "e$it", "group-$it", mangaId = it.toLong())
        }
        var seeAll: List<Long>? = null
        compose.setContent {
            MaterialTheme {
                AutoGroupedNotice(
                    joined = joined,
                    modifier = Modifier,
                    onUndo = {},
                    onDismiss = {},
                    onOpenGroup = {},
                    onSeeAll = { seeAll = it },
                )
            }
        }
        compose.onNodeWithText("and 7 more").assertIsDisplayed()
        compose.onNodeWithText("See all").performClick()
        compose.runOnIdle { assertEquals((1L..10L).toList(), seeAll) }
    }

    @Test
    fun seeAllIsOfferedForAFewJoinsToo() {
        val joined = listOf(BrowsePersonalRecommendationsScreenModel.AutoGrouped("Nano Machine", "e1", "group-1", mangaId = 7L))
        var seeAll: List<Long>? = null
        compose.setContent {
            MaterialTheme {
                AutoGroupedNotice(joined = joined, modifier = Modifier, onUndo = {}, onDismiss = {}, onOpenGroup = {}, onSeeAll = { seeAll = it })
            }
        }
        compose.onNodeWithText("and", substring = true).assertDoesNotExist()
        compose.onNodeWithText("See all").performClick()
        compose.runOnIdle { assertEquals(listOf(7L), seeAll) }
    }
}
