package mihon.feature.upcoming

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.Navigator
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w360dp-h800dp")
class UpcomingCalendarRestorationTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun calendarKeepsMonthAndListModeAfterStateRestoration() {
        val restoration = StateRestorationTester(compose)
        val month = YearMonth.now().plusMonths(1).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US))
        restoration.setContent { MaterialTheme { Navigator(CalendarPage) } }
        compose.onNodeWithContentDescription("Next Month").performClick()
        compose.onNodeWithContentDescription("To be updated").performClick()
        compose.onNodeWithText(month).assertIsDisplayed()
        compose.onNodeWithText("To be updated").assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(month).assertIsDisplayed()
        compose.onNodeWithText("To be updated").assertIsDisplayed()
    }

    private object CalendarPage : Screen {
        @Composable
        override fun Content() {
            UpcomingScreenContent(
                state = UpcomingScreenModel.State(isLoadingUpcoming = false, isLoadingUpdating = false),
                onClickUpcoming = {},
                isPredictReleaseDate = true,
            )
        }
    }
}
