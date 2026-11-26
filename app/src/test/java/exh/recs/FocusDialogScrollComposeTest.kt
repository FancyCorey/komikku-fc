package exh.recs

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = Application::class,
    sdk = [30],
    qualifiers = "en-rUS-w360dp-h640dp-xhdpi",
    fontScale = 2f,
)
class FocusDialogScrollComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun largeTextKeepsDraftActionsVisibleThroughManyTagsAndAnEmptySearch() {
        val labels = FocusDraftTestLabels(ApplicationProvider.getApplicationContext())
        val events = FocusDraftTestEvents()
        assertEquals("Save as…", labels.save)
        compose.setContent {
            MaterialTheme {
                assertEquals(2f, LocalView.current.resources.configuration.fontScale, 0f)
                assertEquals(2f, LocalDensity.current.fontScale, 0f)
                FocusDraftTestContent(labels, events) { picker, actions ->
                    // A bounded pane leaves the picker scrollable while the footer stays a sibling.
                    Column(Modifier.width(320.dp).height(500.dp).padding(12.dp)) {
                        Text(labels.title)
                        picker(Modifier.weight(1f).fillMaxWidth())
                        actions()
                    }
                }
            }
        }

        compose.exerciseFocusDraft(labels, events)
    }
}
