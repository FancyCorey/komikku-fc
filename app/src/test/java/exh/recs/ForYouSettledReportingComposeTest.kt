package exh.recs

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.domain.manga.model.Manga

/** When the settled-card reporter counts a card: each card waits on its own, on a resumed, placed feed. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "w360dp-h800dp-xxhdpi")
class ForYouSettledReportingComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private class TestOwner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private fun card(url: String) = PersonalRecommendation(
        Manga.create().copy(id = url.hashCode().toLong(), source = 7L, url = url, ogTitle = url),
        1.0,
        emptyList(),
    )

    private val a = card("/a")
    private val b = card("/b")

    private val reported = mutableListOf<List<String>>()

    /** One 200 dp row of 100 dp cards, so three whole cards fit across the 360 dp screen. */
    @Composable
    private fun Feed(cards: List<PersonalRecommendation>, owner: LifecycleOwner, feedOffset: Dp, feedOffsetY: Dp = 0.dp) {
        val feed = rememberLazyListState()
        val rows = remember { ForYouVisibleRows() }
        CompositionLocalProvider(LocalLifecycleOwner provides owner) {
            ReportSettledVisibleCards(
                active = true,
                restartKeys = arrayOf(1L),
                feed = feed,
                rows = rows,
                onVisible = { shown -> reported += shown.map { it.manga.url } },
            )
            Box(Modifier.fillMaxSize().offset(x = feedOffset, y = feedOffsetY)) {
                LazyColumn(state = feed, modifier = Modifier.fillMaxSize().trackForYouFeedInWindow(rows)) {
                    item(key = "row") {
                        val rowState = rememberLazyListState()
                        TrackForYouRow(rows, "row", rowState, cards)
                        LazyRow(state = rowState, modifier = Modifier.fillMaxWidth().height(200.dp)) {
                            items(cards.size) { Box(Modifier.size(100.dp, 200.dp)) }
                        }
                    }
                }
            }
        }
    }

    private fun resumedOwner() = TestOwner().apply { registry.currentState = Lifecycle.State.RESUMED }

    private fun advance(millis: Long) {
        compose.mainClock.advanceTimeBy(millis)
        compose.waitForIdle()
    }

    @Test
    fun aCardThatArrivesLaterDoesNotRestartTheWaitOfACardAlreadyShown() {
        compose.mainClock.autoAdvance = false
        var cards by mutableStateOf(listOf(a))
        val owner = resumedOwner()
        compose.setContent { Feed(cards, owner, 0.dp) }
        compose.waitForIdle()

        advance(300)
        // A second card appears beside the first without any scrolling.
        cards = listOf(a, b)
        compose.waitForIdle()
        advance(300)
        assertEquals(listOf(listOf("/a")), reported)

        advance(400)
        assertEquals(listOf(listOf("/a"), listOf("/b")), reported)
    }

    @Test
    fun nothingCountsWhileTheScreenIsNotResumed() {
        compose.mainClock.autoAdvance = false
        val owner = TestOwner().apply { registry.currentState = Lifecycle.State.STARTED }
        compose.setContent { Feed(listOf(a), owner, 0.dp) }
        compose.waitForIdle()

        advance(ForYouCardVisibility.SETTLE_MILLIS * 3)
        assertEquals(emptyList<List<String>>(), reported)

        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
        advance(ForYouCardVisibility.SETTLE_MILLIS + 100)
        assertEquals(listOf(listOf("/a")), reported)
    }

    @Test
    fun nothingCountsWhileTheFeedIsPartlyOutsideTheWindow() {
        compose.mainClock.autoAdvance = false
        var offset by mutableStateOf(200.dp)
        val owner = resumedOwner()
        compose.setContent { Feed(listOf(a), owner, offset) }
        compose.waitForIdle()

        // As during a tab swipe: the feed is half off screen.
        advance(ForYouCardVisibility.SETTLE_MILLIS * 3)
        assertEquals(emptyList<List<String>>(), reported)

        offset = 0.dp
        compose.waitForIdle()
        advance(ForYouCardVisibility.SETTLE_MILLIS + 100)
        assertEquals(listOf(listOf("/a")), reported)
    }

    @Test
    fun aRowAboveTheTopOfTheWindowDoesNotCount() {
        compose.mainClock.autoAdvance = false
        var offsetY by mutableStateOf((-300).dp)
        val owner = resumedOwner()
        compose.setContent { Feed(listOf(a), owner, 0.dp, offsetY) }
        compose.waitForIdle()

        // The feed spans the window's width, but its only row sits above the window's top edge.
        advance(ForYouCardVisibility.SETTLE_MILLIS * 3)
        assertEquals(emptyList<List<String>>(), reported)

        offsetY = 0.dp
        compose.waitForIdle()
        advance(ForYouCardVisibility.SETTLE_MILLIS + 100)
        assertEquals(listOf(listOf("/a")), reported)
    }

    @Test
    fun aPauseJustBeforeTheWaitEndsKeepsTheCardUncounted() {
        compose.mainClock.autoAdvance = false
        val owner = resumedOwner()
        compose.setContent { Feed(listOf(a), owner, 0.dp) }
        compose.waitForIdle()

        // The test clock moves in whole 16 ms frames: 480 ms is the last frame before the wait ends.
        advance(ForYouCardVisibility.SETTLE_MILLIS - 20)
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.STARTED }
        advance(ForYouCardVisibility.SETTLE_MILLIS * 3)
        assertEquals(emptyList<List<String>>(), reported)

        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
        advance(ForYouCardVisibility.SETTLE_MILLIS + 100)
        assertEquals(listOf(listOf("/a")), reported)
    }

    @Test
    fun aPauseAndResumeWithinTheWaitStartsTheWaitAgain() {
        compose.mainClock.autoAdvance = false
        val owner = resumedOwner()
        compose.setContent { Feed(listOf(a), owner, 0.dp) }
        compose.waitForIdle()

        advance(ForYouCardVisibility.SETTLE_MILLIS - 20)
        // Paused and resumed in one step, before anything else runs.
        compose.runOnIdle {
            owner.registry.currentState = Lifecycle.State.STARTED
            owner.registry.currentState = Lifecycle.State.RESUMED
        }
        advance(32)
        assertEquals(emptyList<List<String>>(), reported)

        advance(ForYouCardVisibility.SETTLE_MILLIS)
        assertEquals(listOf(listOf("/a")), reported)
    }
}
