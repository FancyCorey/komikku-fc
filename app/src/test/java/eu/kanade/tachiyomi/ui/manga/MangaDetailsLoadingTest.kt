package eu.kanade.tachiyomi.ui.manga

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w360dp-h640dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MangaDetailsLoadingTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun savedTitleIsVisibleWhileDetailsLoad() {
        compose.setContent {
            MaterialTheme {
                MangaDetailsLoading("Saved library title", navigateUp = {})
            }
        }

        compose.onNodeWithText("Saved library title").assertIsDisplayed()
    }
}
