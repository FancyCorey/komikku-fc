package eu.kanade.presentation.manga

import android.app.Application
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.tachiyomi.source.Source
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.domain.source.model.StubSource

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30])
class MangaSourceRegistrationComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun sameIdRegistrationRefreshesDescriptionEvenWhenAnonymousLabelIsUnchanged() {
        val stub = StubSource(17L, "", "")
        val registered = object : Source by stub {
            override val name = "Example Catalogue"
        }
        val source = mutableStateOf<Source>(stub)
        val description = "Available from Example Catalogue."
        lateinit var displayed: Pair<String, String?>

        compose.setContent {
            val text = rememberMangaSourceText(source.value, null, description, evaluationModeEnabled = true)
            SideEffect { displayed = text }
        }

        val label = compose.runOnIdle {
            org.junit.Assert.assertNull(displayed.second)
            source.value = registered
            displayed.first
        }
        compose.runOnIdle {
            assertEquals(label, displayed.first)
            assertEquals("Available from $label.", displayed.second)
        }
    }
}
