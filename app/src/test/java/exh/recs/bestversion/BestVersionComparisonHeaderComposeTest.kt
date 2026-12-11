package exh.recs.bestversion

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], fontScale = 2f)
class BestVersionComparisonHeaderComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-mdpi", fontScale = 2f)
    fun compactActionsWrapAndRemainTouchableInBothDirections() = checkHeader(split = false)

    @Test
    @Config(qualifiers = "en-rUS-w1024dp-h1280dp-mdpi", fontScale = 2f)
    fun wideActionsMirrorAndRemainTouchableInBothDirections() = checkHeader(split = true)

    private fun checkHeader(split: Boolean) {
        val direction = mutableStateOf(LayoutDirection.Ltr)
        val calls = mutableListOf<String>()
        val labels = listOf("Back to versions", "Versions", "Next version")
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction.value) {
                MaterialTheme {
                    check(LocalDensity.current.fontScale == 2f)
                    Box(
                        Modifier.fillMaxWidth()
                            .testTag(BEST_VERSION_FIXTURE)
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(12.dp),
                    ) {
                        BestVersionComparisonHeader(
                            alternativeCount = 2,
                            split = split,
                            showingPartner = false,
                            onDismiss = { calls += "back" },
                            onChooseVersion = { calls += "choose" },
                            onNextVersion = { calls += "next" },
                        )
                    }
                }
            }
        }

        for (layout in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            compose.runOnIdle {
                direction.value = layout
                calls.clear()
            }
            val buttons = labels.map { compose.onNodeWithText(it) }
            val bounds = buttons.map { it.getUnclippedBoundsInRoot() }
            val device = if (split) "tablet" else "phone"
            val readingOrder = if (layout == LayoutDirection.Ltr) "ltr" else "rtl"
            compose.exportBestVersionFixture("best-version-controls-$device-$readingOrder")
            for ((index, button) in buttons.withIndex()) {
                val label = labels[index]
                button.assertIsDisplayed().assertIsEnabled().assertHasClickAction()
                val rect = bounds[index]
                assertTrue(label, rect.right - rect.left >= 48.dp && rect.bottom - rect.top >= 48.dp)
                val text = mutableListOf<TextLayoutResult>()
                compose.onNodeWithText(label, useUnmergedTree = true)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(text) }
                val layout = text.single()
                // Compose rounds measured sizes to physical pixels. Check actual line extents.
                val last = layout.lineCount - 1
                assertEquals(label, label.length, layout.getLineEnd(last))
                assertTrue(label, layout.getLineBottom(last) <= layout.size.height + 1f)
                for (line in 0..last) {
                    assertFalse(label, layout.isLineEllipsized(line))
                    val right = layout.getLineRight(line)
                    assertTrue("$label ($right of ${layout.size.width})", right <= layout.size.width + 1f)
                    assertTrue(label, layout.getLineLeft(line) >= -1f)
                }
                // Probe both axes just inside a centered 48 dp target, including the wrapped button.
                button.performTouchInput {
                    val edge = 23.dp.toPx()
                    click(center + Offset(0f, -edge))
                    click(center + Offset(0f, edge))
                    click(center + Offset(-edge, 0f))
                    click(center + Offset(edge, 0f))
                }
            }
            for ((first, second) in bounds.zipWithNext()) {
                if (!split) {
                    assertTrue("Compact rows must wrap with a gap", second.top >= first.bottom + 8.dp)
                } else if (layout == LayoutDirection.Rtl) {
                    assertTrue("RTL order", second.right + 8.dp <= first.left)
                } else {
                    assertTrue("LTR order", first.right + 8.dp <= second.left)
                }
            }
            compose.runOnIdle {
                assertEquals(listOf("back", "choose", "next").flatMap { action -> List(4) { action } }, calls)
            }
        }
    }
}
