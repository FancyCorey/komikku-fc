package exh.recs.loved

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30])
class RatedCardMenuButtonComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private var opened = 0
    private var menu = 0

    @Test
    fun aNearMissStillOpensTheMenu() {
        show { RatedCardMenuButton("More") { menu++ } }
        tapNearTheBadge()
        assertEquals(1 to 0, menu to opened)
    }

    @Test
    fun aSmallIconButtonLosesTheNearMissToTheCard() {
        show { Box(Modifier.padding(2.dp)) { IconButton({ menu++ }, Modifier.size(28.dp)) {} } }
        tapNearTheBadge()
        assertEquals(0 to 1, menu to opened)
    }

    private fun tapNearTheBadge() {
        compose.onNodeWithTag("cell").performTouchInput { click(Offset(40.dp.toPx(), 40.dp.toPx())) }
        compose.waitForIdle()
    }

    private fun show(button: @Composable () -> Unit) = compose.setContent {
        MaterialTheme {
            Box(Modifier.size(120.dp).testTag("cell")) {
                Box(Modifier.fillMaxSize().clickable { opened++ })
                button()
            }
        }
    }
}
