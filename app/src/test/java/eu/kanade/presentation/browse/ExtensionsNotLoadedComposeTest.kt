package eu.kanade.presentation.browse

import android.app.Application
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.browse.components.extensionsNotLoaded
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.ExtensionLoadProblem
import eu.kanade.tachiyomi.extension.model.ExtensionNotLoaded
import exh.util.FakePreferenceStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import java.lang.reflect.InvocationTargetException

@RunWith(AndroidJUnit4::class)
@Config(sdk = [30], application = Application::class)
class ExtensionsNotLoadedComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var previousInjekt: InjektScope

    @Before
    fun setUp() {
        previousInjekt = Injekt
        Injekt = InjektScope(DefaultRegistrar()).apply { addSingleton(SourcePreferences(FakePreferenceStore())) }
    }

    @After
    fun tearDown() {
        Injekt = previousInjekt
    }

    @Test
    fun saysWhyAndOffersToUninstall() {
        val extension = Extension.Untrusted("Fixture", "fixture.pkg", "1.3.1", 1, 0.0, "signature")
        var uninstalled: Extension? = null
        compose.setContent {
            LazyColumn {
                extensionsNotLoaded(listOf(ExtensionNotLoaded(extension, ExtensionLoadProblem.NEEDS_UPDATE))) { uninstalled = it }
            }
        }
        compose.onNodeWithText("Fixture").assertExists()
        compose.onNodeWithText("fit this version of the app", substring = true).assertExists()
        compose.onNodeWithText("Uninstall").performClick()
        compose.runOnIdle { assertEquals(extension, uninstalled) }
    }

    @Test
    fun theReasonFollowsWhatWentWrong() {
        val supported = listOf(1.4, 1.6)
        assertEquals(ExtensionLoadProblem.NEEDS_UPDATE, ExtensionLoadProblem.ofLibVersion(1.3, supported))
        assertEquals(ExtensionLoadProblem.NEEDS_NEWER_APP, ExtensionLoadProblem.ofLibVersion(1.7, supported))
        assertEquals(ExtensionLoadProblem.BROKEN, ExtensionLoadProblem.ofLibVersion(null, supported))
        val otherVersion = InvocationTargetException(NoSuchMethodError("fixture"))
        assertEquals(ExtensionLoadProblem.NEEDS_UPDATE, ExtensionLoadProblem.ofError(otherVersion))
        assertEquals(ExtensionLoadProblem.BROKEN, ExtensionLoadProblem.ofError(ClassNotFoundException("fixture")))
    }
}
