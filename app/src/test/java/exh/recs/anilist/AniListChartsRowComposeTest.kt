package exh.recs.anilist

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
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
class AniListChartsRowComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private var state by mutableStateOf(
        AniListChartsScreenModel.State(entries = listOf(AniListChartEntry(1, "Fixture", null, null))),
    )
    private var enabled by mutableStateOf(true)
    private var loads = 0
    private val chosen = mutableListOf<AniListChart>()
    private val opened = mutableListOf<Long>()

    private fun show() = compose.setContent {
        AniListChartsRow(state, enabled, { loads++ }, { chosen += it }, { opened += it.id })
    }

    @Test
    fun aTitleOpensUnlessMangaAreBeingSelected() {
        show()
        compose.onNodeWithText("Trending").assertIsSelected()
        compose.onNodeWithText("Fixture").performClick()
        enabled = false
        compose.onNodeWithText("Fixture").performClick()
        compose.onNodeWithText("Top rated").performClick()
        compose.runOnIdle {
            assertEquals(listOf(1L), opened)
            assertEquals(listOf(AniListChart.TOP_RATED), chosen)
            assertEquals(1, loads)
        }
    }

    @Test
    fun aFailureCanBeTriedAgain() {
        state = AniListChartsScreenModel.State(failed = true)
        show()
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle { assertEquals(2, loads) }
    }
}
