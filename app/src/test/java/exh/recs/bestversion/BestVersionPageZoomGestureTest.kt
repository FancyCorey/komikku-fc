package exh.recs.bestversion

import android.app.Application
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A preview page that is not zoomed must not keep a forward swipe from reaching the next page. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "w360dp-h640dp")
class BestVersionPageZoomGestureTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun pagedZoomKeepsTheFocusAndCarriesToAPageOfAnotherSize() {
        val page = IntSize(360, 1800)
        val focus = Offset(80f, 200f)
        val zoom = ComparisonZoom().transform(page, focus, 2f, Offset.Zero)
        assertEquals(Offset(100f, 700f), zoom.offset)
        val shorter = zoom.within(IntSize(360, 600))
        assertEquals(2f, shorter.scale)
        assertEquals(Offset(100f, 300f), shorter.offset)
        val bottom = zoom.transform(page, focus, 1f, Offset(500f, -3000f))
        assertEquals(Offset(180f, -900f), bottom.offset)
        assertTrue(!bottom.canPan(page, Offset(0f, -5f)))
        assertTrue(bottom.canPan(page, Offset(0f, 5f)))
        assertEquals(ComparisonZoom(), bottom.transform(page, focus, 0.5f, Offset.Zero))
    }

    @Test
    fun forwardSwipeTurnsAPagedPhonePreview() {
        lateinit var pager: PagerState
        compose.setContent {
            pager = rememberPagerState { 3 }
            HorizontalPager(pager, Modifier.fillMaxSize().testTag("pages")) {
                val zoom = rememberTransformableState { _, _, _, _ -> }
                BestVersionCompactPage {
                    Box(Modifier.fillMaxWidth().height(1_200.dp).bestVersionPageZoom(zoom) { false })
                }
            }
        }

        val pages = compose.onNodeWithTag("pages")
        pages.performTouchInput { swipeUp() }
        compose.runOnIdle { assertEquals(0, pager.currentPage) }
        pages.performTouchInput { swipeLeft() }
        compose.waitForIdle()

        assertEquals(1, pager.currentPage)
    }
}
