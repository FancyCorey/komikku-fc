package eu.kanade.presentation.more.settings.screen

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.presentation.core.components.LabeledCheckbox

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30])
class ExportColumnAccessibilityTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theLabeledRowExposesItsCheckedAndDisabledState() {
        val checked = mutableStateOf(false)
        val enabled = mutableStateOf(true)
        compose.setContent {
            LabeledCheckbox("Artist", checked.value, { checked.value = it }, enabled = enabled.value)
        }
        val row = compose.onNodeWithText("Artist")
        row.assertIsOff().performClick().assertIsOn()
        compose.runOnIdle { enabled.value = false }
        row.assertIsOn().assertIsNotEnabled()
    }
}
