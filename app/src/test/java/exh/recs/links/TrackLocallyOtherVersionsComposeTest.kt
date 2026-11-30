package exh.recs.links

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.manga.model.Manga
import tachiyomi.source.local.LocalSource

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = Application::class,
    sdk = [30],
    qualifiers = "en-rUS-w320dp-h640dp-xhdpi",
    fontScale = 2f,
)
class TrackLocallyOtherVersionsComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun standaloneActionIsReachableBeforeAndAfterTrackingAndUnavailableForLocalOrBusyRows() {
        val standalone = TrackLocallyRow(Manga.create().copy(id = 1, source = 50), "Source", matching = false)
        val row = mutableStateOf(standalone)
        val busy = mutableStateOf(false)
        val opened = mutableListOf<Long>()
        compose.setContent {
            MaterialTheme {
                Column(Modifier.fillMaxSize()) {
                    BatchOtherVersionsAction(row.value, busy.value) { opened += row.value.manga.id }
                }
            }
        }

        val action = compose.onNodeWithText("Track it on other sources")
        action.assertIsDisplayed().assertIsEnabled().performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf(1L), opened)
            row.value = standalone.copy(result = TrackLocallyResult.TRACKED)
        }
        action.assertIsDisplayed().assertIsEnabled().performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf(1L, 1L), opened)
            busy.value = true
        }
        action.assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf(1L, 1L), opened)
            busy.value = false
            row.value = standalone.copy(manga = standalone.manga.copy(source = LocalSource.ID))
        }
        action.assertDoesNotExist()

        compose.runOnIdle { row.value = standalone.copy(target = TrackLocallyTarget.Skip) }
        action.assertDoesNotExist()
    }
}
