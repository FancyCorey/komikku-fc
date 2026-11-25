package mihon.feature.upcoming.components.calendar

import android.app.Application
import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.collections.immutable.persistentMapOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "w360dp-h720dp")
class CalendarLocaleChangeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun changingFirstWeekdayMovesSundayAndKeepsTheDateAction() {
        val locale = mutableStateOf(Locale.US)
        var chosen: LocalDate? = null
        compose.setContent {
            val config = Configuration(LocalConfiguration.current).apply { setLocale(locale.value) }
            CompositionLocalProvider(LocalConfiguration provides config) {
                MaterialTheme {
                    Calendar(YearMonth.of(2026, 11), persistentMapOf(), {}, { chosen = it })
                }
            }
        }

        val sunday = compose.onNodeWithText("1")
        val sundayFirst = sunday.fetchSemanticsNode().boundsInRoot.center.x
        compose.runOnIdle { locale.value = Locale.UK }
        val mondayFirst = sunday.fetchSemanticsNode().boundsInRoot.center.x
        assertTrue("Sunday moves from the first column to the last", mondayFirst > sundayFirst)
        sunday.performClick()
        compose.runOnIdle { assertEquals(LocalDate.of(2026, 11, 1), chosen) }
    }
}
