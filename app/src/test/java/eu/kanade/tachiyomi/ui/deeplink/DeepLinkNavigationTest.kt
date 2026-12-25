package eu.kanade.tachiyomi.ui.deeplink

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import cafe.adriel.voyager.navigator.Navigator
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

// KMK: Keep the outgoing effect composed as it would be during a screen transition.
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30])
class DeepLinkNavigationTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun resolvedLinkWaitsForItsOwnDestinationAndReplacesOnlyOnce() {
        val link = DeepLinkScreen("example")
        val other = DeepLinkScreen("other")
        val state = mutableStateOf<DeepLinkScreenModel.State>(DeepLinkScreenModel.State.Loading)
        lateinit var navigator: Navigator
        compose.setContent {
            Navigator(link) {
                navigator = it
                link.NavigationEffect(state.value)
            }
        }
        compose.runOnIdle {
            assertSame(link, navigator.lastItem)
            navigator.push(other)
            state.value = DeepLinkScreenModel.State.NoResults
        }
        compose.runOnIdle {
            assertSame(other, navigator.lastItem)
            navigator.pop()
        }
        val destination = compose.runOnIdle { navigator.lastItem as GlobalSearchScreen }
        assertEquals("example", destination.searchQuery)
        compose.runOnIdle {
            state.value = DeepLinkScreenModel.State.Loading
        }
        compose.runOnIdle { state.value = DeepLinkScreenModel.State.NoResults }
        compose.runOnIdle { assertSame(destination, navigator.lastItem) }
    }
}
