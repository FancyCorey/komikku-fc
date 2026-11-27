package eu.kanade.presentation.more.settings.screen.browse.components

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.more.settings.screen.browse.ExtensionStoreScreenState
import exh.util.FakePreferenceStore
import mihon.domain.extension.model.ExtensionStore
import mihon.domain.extension.model.KOMIKKU_SIGNATURE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w360dp-h640dp-xxhdpi")
class ExtensionStoresAddAccessibilityComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun addStoreHasOneActionLabelOnEmptyExpandedAndCollapsedLayouts() {
        val originalInjekt = Injekt
        Injekt = InjektScope(DefaultRegistrar()).apply {
            addSingleton(SourcePreferences(FakePreferenceStore()))
        }
        try {
            val state = mutableStateOf(ExtensionStoreScreenState.Success(emptyList()))
            var addCalls = 0
            compose.setContent {
                MaterialTheme {
                    ExtensionStoresScreen(
                        state = state.value,
                        onClickCreate = { addCalls++ },
                        onCopy = {},
                        onOpenWebsite = {},
                        onOpenDiscord = {},
                        onClickDelete = {},
                        onClickEnable = {},
                        onClickDisable = {},
                        onClickRefresh = {},
                        navigateUp = {},
                    )
                }
            }

            val label = "Add extension store"
            val action = hasContentDescription(label) and hasClickAction()
            val button = compose.onNode(action)
            fun assertOneLabel() {
                compose.onAllNodes(hasContentDescription(label), useUnmergedTree = true).assertCountEquals(1)
                button.assertIsDisplayed()
                    .assertContentDescriptionEquals(label)
                    .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Text))
            }

            assertOneLabel()
            button.performClick()

            compose.runOnIdle {
                state.value = ExtensionStoreScreenState.Success(
                    List(30) { index ->
                        ExtensionStore(
                            "https://store-$index.invalid",
                            "Fixture store $index",
                            "",
                            KOMIKKU_SIGNATURE,
                            ExtensionStore.Contact("", ""),
                            false,
                            null,
                        )
                    },
                )
            }
            assertOneLabel()
            val expandedWidth = button.getUnclippedBoundsInRoot().let { it.right - it.left }
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(12)

            assertOneLabel()
            val collapsedWidth = button.getUnclippedBoundsInRoot().let { it.right - it.left }
            assertTrue("The list scroll must actually collapse the FAB", collapsedWidth < expandedWidth)
            button.performClick()
            compose.runOnIdle { assertEquals(2, addCalls) }
        } finally {
            Injekt = originalInjekt
        }
    }
}
