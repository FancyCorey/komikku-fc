package exh.recs.bestversion

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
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
    fun shortLandscapeUsesCompactLayoutEvenWhenTwoVersionsFitAcross() {
        assertEquals(BestVersionComparisonLayout.Compact, bestVersionComparisonLayout(776.dp, 336.dp, canSplit = true))
        assertEquals(BestVersionComparisonLayout.Split, bestVersionComparisonLayout(776.dp, 560.dp, canSplit = true))
    }

    @Test
    @Config(qualifiers = "en-rUS-w1024dp-h1280dp-mdpi", fontScale = 2f)
    fun wideActionsMirrorAndRemainTouchableInBothDirections() = checkHeader(split = true)

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-mdpi", fontScale = 2f)
    fun phoneKeepsVersionControlsAndReaderActionsWithinReach() {
        val direction = mutableStateOf(LayoutDirection.Ltr)
        val source = mutableStateOf("First source")
        val calls = mutableListOf<String>()
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction.value) {
                MaterialTheme {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                        val otherSource = if (source.value == "First source") "Second source" else "First source"
                        BestVersionCompactComparisonHeader(
                            source = source.value,
                            chapter = "Chapter 42",
                            switchSource = otherSource,
                            onDismiss = { calls += "back" },
                            onSwitchVersion = { source.value = otherSource },
                            onChooseVersion = { calls += "versions" },
                        )
                        BestVersionCompactComparisonActions(
                            onFullPreview = { calls += "preview" },
                            onRead = { calls += "read" },
                            onMigrate = { calls += "migrate" },
                        )
                    }
                }
            }
        }
        for (layout in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
            compose.runOnIdle {
                direction.value = layout
                source.value = "First source"
                calls.clear()
            }
            val back = compose.onNodeWithContentDescription("Back to versions")
            val switch = compose.onNodeWithContentDescription("Switch to Second source")
            val versions = compose.onNodeWithContentDescription("Versions")
            val preview = compose.onNodeWithText("Full preview")
            val read = compose.onNodeWithText("Read")
            val more = compose.onNodeWithContentDescription("More")
            val minimumTouchSize = with(compose.density) { 48.dp.toPx() }
            for ((name, control) in listOf("Back" to back, "Switch" to switch, "Versions" to versions, "Full preview" to preview, "Read" to read, "More" to more)) {
                control.assertIsDisplayed().assertHasClickAction()
                val bounds = control.fetchSemanticsNode().touchBoundsInRoot
                assertTrue("$name touch width was ${bounds.width}", bounds.width >= minimumTouchSize)
                assertTrue("$name touch height was ${bounds.height}", bounds.height >= minimumTouchSize)
            }
            assertEquals(back.getUnclippedBoundsInRoot().top, switch.getUnclippedBoundsInRoot().top)
            assertEquals(back.getUnclippedBoundsInRoot().top, versions.getUnclippedBoundsInRoot().top)
            switch.performClick()
            compose.onNodeWithText("Second source").assertIsDisplayed()
            compose.onNodeWithContentDescription("Switch to First source").performClick()
            compose.onNodeWithText("First source").assertIsDisplayed()
            back.performClick()
            versions.performClick()
            preview.performClick()
            read.performClick()
            more.performClick()
            compose.onNodeWithText("Copy or migrate").performClick()
            compose.runOnIdle { assertEquals(listOf("back", "versions", "preview", "read", "migrate"), calls) }
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-mdpi")
    fun phoneCanScrollToTheBottomOfAWidthFittedPage() {
        compose.setContent {
            Box(Modifier.fillMaxWidth().height(240.dp).testTag(BEST_VERSION_FIXTURE)) {
                BestVersionCompactPage {
                    Column(Modifier.fillMaxWidth().testTag("artwork")) {
                        Spacer(Modifier.height(420.dp))
                        Text("Bottom of the page")
                    }
                }
            }
        }
        val viewport = compose.onNodeWithTag(BEST_VERSION_FIXTURE)
        val artwork = compose.onNodeWithTag("artwork").getUnclippedBoundsInRoot()
        val bounds = viewport.getUnclippedBoundsInRoot()
        assertEquals(bounds.right - bounds.left, artwork.right - artwork.left)
        val bottom = compose.onNodeWithText("Bottom of the page")
        bottom.assertIsNotDisplayed()
        repeat(2) { viewport.performTouchInput { swipeUp() } }
        bottom.assertIsDisplayed()
    }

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
