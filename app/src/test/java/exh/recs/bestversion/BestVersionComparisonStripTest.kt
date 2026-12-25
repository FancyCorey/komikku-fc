package exh.recs.bestversion

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** One zoom for the whole chapter in the comparison preview. One dp is one pixel here. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "w1280dp-h900dp-mdpi")
class BestVersionComparisonStripTest {
    @get:Rule
    val compose = createComposeRule()

    /** Manga pages, a wide spread, a short banner and a very tall strip. */
    private val ratios = listOf(1.4f, 0.7f, 1.5f, 0.3f, 6f, 2f, 1.4f, 1.4f, 5f, 1.4f)
    private val composed = mutableSetOf<Int>()

    @Composable
    private fun Strip(state: BestVersionStripState, tag: String, width: Dp) {
        BestVersionComparisonStrip(state, ratios.size, Modifier.width(width).fillMaxHeight().testTag(tag)) { index, pane ->
            // The image reports its shape after it is drawn, as a decoded page does.
            LaunchedEffect(index, pane) {
                composed += index
                if (pane > 0) state.onPageMeasured(index, ratios[index], pane)
            }
            Box(Modifier.stripImage(state, index))
            Box(Modifier.size(48.dp).testTag("$tag-control-$index"))
        }
    }

    private fun show(width: Dp): BestVersionStripState {
        val state = BestVersionStripState()
        compose.setContent { Strip(state, "strip", width) }
        compose.waitForIdle()
        return state
    }

    private fun touch(tag: String = "strip", block: TouchInjectionScope.() -> Unit) {
        compose.onNodeWithTag(tag).performTouchInput(block)
        compose.waitForIdle()
    }

    /** Position of the strip at a height in the pane, as page and share of that page. */
    private fun BestVersionStripState.pointAt(y: Float): Pair<Int, Float> = compose.runOnIdle {
        val item = list.layoutInfo.visibleItemsInfo.first { y >= it.offset && y < it.offset + it.size }
        item.index to (y - item.offset) / item.size
    }

    private fun BestVersionStripState.shareAt(x: Float, width: Float) = (x / width - left) / scale

    private fun TouchInjectionScope.spread(center: Offset, from: Float, to: Float) = pinch(
        start0 = center - Offset(from, 0f),
        end0 = center - Offset(to, 0f),
        start1 = center + Offset(from, 0f),
        end1 = center + Offset(to, 0f),
    )

    private fun TouchInjectionScope.drag(dy: Float) = swipe(center, center + Offset(0f, dy), durationMillis = 600)

    @Test
    fun phoneZoomCrossesPagesInBothDirections() = zoomCrossesPages(360.dp)

    @Test
    fun tabletZoomCrossesPagesInBothDirections() = zoomCrossesPages(1200.dp)

    private fun zoomCrossesPages(width: Dp) {
        val state = show(width)
        touch { spread(Offset(width.value * 0.7f, 300f), 40f, 100f) }
        val zoom = state.scale
        val left = state.left
        assertTrue("zoomed, was $zoom", zoom > 1.8f)
        assertTrue("moved sideways, was $left", left < 0f)

        val visited = mutableListOf<Int>()
        var steps = 0
        while (state.list.canScrollForward && steps++ < 400) {
            touch { drag(-700f) }
            visited += state.list.firstVisibleItemIndex
            assertEquals(zoom, state.scale)
            assertEquals(left, state.left)
        }
        assertFalse("the end of the chapter is reached", state.list.canScrollForward)
        assertEquals(ratios.lastIndex, state.page)
        assertTrue("several page boundaries, saw $visited", visited.distinct().size >= 5)

        steps = 0
        while (state.list.canScrollBackward && steps++ < 400) {
            touch { drag(700f) }
            assertEquals(zoom, state.scale)
            assertEquals(left, state.left)
        }
        assertEquals(0, state.page)
        assertEquals(0, state.list.firstVisibleItemScrollOffset)
    }

    @Test
    fun thePanelUnderTheFingersStaysThere() {
        val state = show(360.dp)
        touch { drag(-650f) }
        val focus = Offset(250f, 420f)
        val before = state.pointAt(focus.y)
        val across = state.shareAt(focus.x, 360f)
        touch { spread(focus, 40f, 110f) }
        val after = state.pointAt(focus.y)
        assertTrue(state.scale > 1.8f)
        assertEquals(before.first, after.first)
        val height = compose.runOnIdle { state.height(after.first, 360) }
        assertEquals("up and down", before.second * height, after.second * height, 6f)
        assertEquals("sideways", across * 360 * state.scale, state.shareAt(focus.x, 360f) * 360 * state.scale, 6f)
    }

    @Test
    fun aPinchThatStartsUpAndDownZoomsInsteadOfScrolling() {
        val state = show(360.dp)
        touch {
            pinch(Offset(180f, 250f), Offset(180f, 100f), Offset(180f, 350f), Offset(180f, 500f), durationMillis = 400)
        }
        assertTrue("was ${state.scale}", state.scale > 2f)
    }

    @Test
    fun recycledPagesKeepTheirHeightWhenScrollingBack() {
        val state = show(360.dp)
        touch { spread(Offset(180f, 300f), 40f, 80f) }
        compose.runOnIdle { state.list.requestScrollToItem(2, 40) }
        compose.waitForIdle()
        compose.runOnIdle { state.list.requestScrollToItem(8, 0) }
        compose.waitForIdle()
        assertTrue(state.list.layoutInfo.visibleItemsInfo.none { it.index == 2 })
        val expected = (360 * ratios[2] * state.scale).toInt()
        compose.runOnIdle { state.list.requestScrollToItem(2, 40) }
        compose.waitForIdle()
        val page = state.list.layoutInfo.visibleItemsInfo.first { it.index == 2 }
        assertEquals(expected.toFloat(), page.size.toFloat(), 1f)
        assertEquals(-40, page.offset)
    }

    @Test
    fun aPageThatLoadsAboveDoesNotPushTheOneBeingRead() {
        val state = show(360.dp)
        // Page 5 is jumped to, so the six-times-as-tall page 4 above it has never been measured.
        compose.runOnIdle { state.list.requestScrollToItem(5, 0) }
        compose.waitForIdle()
        assertFalse(4 in composed)
        touch { drag(200f) }
        val page = state.list.layoutInfo.visibleItemsInfo.first { it.index == 5 }
        assertTrue("page 4 was measured", 4 in composed)
        assertTrue("page 5 stays near the finger, was ${page.offset}", page.offset in 120..260)
    }

    @Test
    fun fitPageReturnsToTheNormalWidthOnTheSamePage() {
        val state = show(360.dp)
        compose.runOnIdle { state.list.requestScrollToItem(5, 0) }
        compose.waitForIdle()
        touch { spread(Offset(300f, 300f), 40f, 120f) }
        val middle = state.pointAt(450f).first
        assertTrue(state.zoomed)
        compose.runOnIdle { state.fit() }
        compose.waitForIdle()
        assertFalse(state.zoomed)
        assertEquals(1f, state.scale)
        assertEquals(0f, state.left)
        assertEquals(middle, state.pointAt(450f).first)
    }

    @Test
    fun sidewaysDragStopsAtTheEdgesAndControlsKeepTheirSize() {
        val state = show(360.dp)
        touch { spread(Offset(180f, 300f), 40f, 100f) }
        repeat(6) { touch { swipe(Offset(320f, 300f), Offset(30f, 300f), 400) } }
        assertEquals(1f - state.scale, state.left, 0.001f)
        repeat(6) { touch { swipe(Offset(30f, 300f), Offset(320f, 300f), 400) } }
        assertEquals(0f, state.left, 0.001f)
        val control = compose.onNodeWithTag("strip-control-0").getBoundsInRoot()
        assertEquals(48f, (control.right - control.left).value, 0.5f)
        assertEquals(180f, ((control.right + control.left) / 2).value, 1f)
    }

    @Test
    fun zoomDoesNotLoadTheWholeChapter() {
        val state = show(360.dp)
        touch { spread(Offset(180f, 300f), 40f, 120f) }
        assertTrue("only nearby pages, saw $composed", composed.max() <= 3)
        assertTrue(state.list.layoutInfo.visibleItemsInfo.size <= 3)
    }

    @Test
    fun eachPaneKeepsItsOwnZoom() {
        val first = BestVersionStripState()
        val second = BestVersionStripState()
        compose.setContent {
            Row {
                Strip(first, "first", 600.dp)
                Strip(second, "second", 600.dp)
            }
        }
        touch("first") { spread(Offset(200f, 300f), 40f, 90f) }
        assertTrue(first.scale > 1.6f)
        assertEquals(1f, second.scale)
        touch("second") { spread(Offset(400f, 300f), 40f, 130f) }
        val zooms = first.scale to second.scale
        repeat(4) {
            touch("first") { drag(-600f) }
            touch("second") { drag(-600f) }
        }
        assertEquals(zooms, first.scale to second.scale)
        assertTrue(first.page > 0 && second.page > 0)
    }
}
