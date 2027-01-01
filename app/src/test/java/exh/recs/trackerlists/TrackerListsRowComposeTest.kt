package exh.recs.trackerlists

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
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

@RunWith(AndroidJUnit4::class)
@Config(sdk = [30], application = Application::class)
class TrackerListsRowComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private var state by mutableStateOf(
        TrackerListsScreenModel.State(entries = listOf(TrackerListEntry(1, "Fixture", null, null))),
    )
    private var enabled by mutableStateOf(true)
    private var loads = 0
    private var arranged = 0
    private val services = mutableListOf<TrackerListService>()
    private val sorts = mutableListOf<TrackerListSort>()
    private val places = mutableListOf<TrackerListsPlace>()
    private val opened = mutableListOf<Long>()

    private fun show() = compose.setContent {
        TrackerListsRow(state, enabled, { loads++ }, { services += it }, { sorts += it }, { places += it }, { arranged++ }, { opened += it.id })
    }

    @Test
    fun aTitleOpensUnlessMangaAreBeingSelected() {
        show()
        compose.onNodeWithText("Fixture").performClick()
        enabled = false
        compose.onNodeWithText("Fixture").performClick()
        compose.runOnIdle {
            assertEquals(listOf(1L), opened)
            assertEquals(1, loads)
        }
    }

    @Test
    fun withOnlyAniListOnItNamesAniListAndShowsNoTrackerChoice() {
        show()
        compose.onNodeWithText("On AniList").assertExists()
        compose.onNodeWithText("AniList").assertDoesNotExist()
        compose.onNodeWithText("Trending").performClick()
        compose.onNodeWithText("Top rated").performClick()
        compose.runOnIdle { assertEquals(listOf(TrackerListSort.TOP_RATED), sorts) }
    }

    @Test
    fun severalTrackersCanBeSwitchedBetween() {
        state = state.copy(enabled = setOf("ANILIST", "KITSU"))
        show()
        compose.onNodeWithText("Popular on trackers").assertExists()
        compose.onNodeWithText("AniList").assertIsSelected()
        compose.onNodeWithText("Shikimori").assertDoesNotExist()
        compose.onNodeWithText("Kitsu").performClick()
        compose.runOnIdle { assertEquals(listOf(TrackerListService.KITSU), services) }
    }

    @Test
    fun theMenuMovesHidesAndOpensTheChoice() {
        show()
        fun choose(label: String) {
            compose.onNodeWithContentDescription("Tracker list options").performClick()
            compose.onNodeWithText(label).performClick()
        }
        choose("Move to top")
        state = state.copy(place = TrackerListsPlace.TOP)
        choose("Move to bottom")
        state = state.copy(place = TrackerListsPlace.BETWEEN)
        choose("Move to top")
        choose("Hide from For You")
        choose("Choose trackers")
        compose.runOnIdle {
            assertEquals(listOf(TrackerListsPlace.TOP, TrackerListsPlace.BOTTOM, TrackerListsPlace.TOP, TrackerListsPlace.HIDDEN), places)
            assertEquals(1, arranged)
        }
    }

    @Test
    fun aFailureNamesTheTrackerAndCanBeTriedAgain() {
        state = TrackerListsScreenModel.State(enabled = setOf("KITSU"), failed = true)
        show()
        compose.onNodeWithText("Couldn't load titles from Kitsu.").assertExists()
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle { assertEquals(2, loads) }
    }
}
