package exh.recs

import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// KMK -->
/**
 * Which For You cards were actually on screen.
 *
 * A loaded card is not an exposure: Top Picks and source rows scroll sideways, and later rows sit
 * below the fold. A card counts once at least half of it is inside the feed's viewport and inside its
 * row's viewport and has stayed there, with nothing scrolling, for [SETTLE_MILLIS]. Layout is read only inside a
 * snapshot flow, so scrolling never recomposes anything for this.
 */
internal object ForYouCardVisibility {
    const val MIN_VISIBLE_FRACTION = 0.5f
    const val SETTLE_MILLIS = 500L

    /** One laid-out item: its offset and size along the list's axis. */
    data class Span(val index: Int, val key: Any?, val offset: Int, val size: Int)

    /** A horizontal card row inside the feed: its layout and the cards it shows, in display order. */
    data class Row(
        val viewportStart: Int,
        val viewportEnd: Int,
        /** The row's own height; the cards occupy the bottom of the feed item. 0 before the row is measured. */
        val height: Int,
        val cards: List<Span>,
        val shown: List<PersonalRecommendation>,
    )

    fun visibleFraction(offset: Int, size: Int, viewportStart: Int, viewportEnd: Int): Float {
        if (size <= 0) return 0f
        val visible = minOf(offset + size, viewportEnd) - maxOf(offset, viewportStart)
        return (visible.coerceAtLeast(0).toFloat() / size).coerceAtMost(1f)
    }

    /**
     * The cards at least half visible in both directions, de-duplicated by source and address in
     * display order. [feedItems] are the feed's laid-out items; [rows] maps a feed item key to its row.
     */
    fun visibleCards(
        feedItems: List<Span>,
        feedViewportStart: Int,
        feedViewportEnd: Int,
        rows: Map<Any, Row>,
    ): List<PersonalRecommendation> = visibleEntries(feedItems, feedViewportStart, feedViewportEnd, rows).map { it.second }

    fun visibleEntries(
        feedItems: List<Span>,
        feedViewportStart: Int,
        feedViewportEnd: Int,
        rows: Map<Any, Row>,
    ): List<Pair<Any, PersonalRecommendation>> {
        val seen = HashSet<Pair<Long, String>>()
        return buildList {
            for (item in feedItems) {
                val key = item.key ?: continue
                val row = rows[key] ?: continue
                // The card band is the bottom of the item; the header above it is not a card.
                val bandSize = if (row.height in 1..item.size) row.height else item.size
                val bandOffset = item.offset + item.size - bandSize
                if (visibleFraction(bandOffset, bandSize, feedViewportStart, feedViewportEnd) < MIN_VISIBLE_FRACTION) continue
                for (card in row.cards) {
                    if (visibleFraction(card.offset, card.size, row.viewportStart, row.viewportEnd) < MIN_VISIBLE_FRACTION) continue
                    val shown = row.shown.getOrNull(card.index) ?: continue
                    if (seen.add(shown.manga.source to shown.manga.url)) add(key to shown)
                }
            }
        }
    }

    internal fun spans(info: LazyListLayoutInfo): List<Span> =
        info.visibleItemsInfo.map { Span(it.index, it.key, it.offset, it.size) }
}

/** Rows register their list state and shown cards here; the feed reads them only in a snapshot flow. */
internal class ForYouVisibleRows {
    class Entry(val state: LazyListState, val shown: List<PersonalRecommendation>)

    val rows = mutableStateMapOf<Any, Entry>()

    /**
     * The part of the feed inside the window, as a top and bottom in the feed's own pixels, or null
     * when the feed is not wholly across the window: before it is first placed, while a tab swipe
     * moves it, and while the pager keeps it composed off screen.
     */
    var feedInWindow by mutableStateOf<IntRange?>(null)

    fun visibleEntries(feed: LazyListState): List<Pair<Any, PersonalRecommendation>>? {
        val inWindow = feedInWindow ?: return null
        if (feed.isScrollInProgress || rows.values.any { it.state.isScrollInProgress }) return null
        val feedInfo = feed.layoutInfo
        val laidOut = rows.mapValues { (_, entry) ->
            val info = entry.state.layoutInfo
            ForYouCardVisibility.Row(
                viewportStart = info.viewportStartOffset,
                viewportEnd = info.viewportEndOffset,
                height = info.viewportSize.height,
                cards = ForYouCardVisibility.spans(info),
                shown = entry.shown,
            )
        }
        // Item offsets start after the top content padding, where viewportStartOffset is negative.
        val start = feedInfo.viewportStartOffset
        return ForYouCardVisibility.visibleEntries(
            ForYouCardVisibility.spans(feedInfo),
            maxOf(start, start + inWindow.first),
            minOf(feedInfo.viewportEndOffset, start + inWindow.last),
            laidOut,
        )
    }
}

internal class SavedPageCapture {
    var read: (() -> List<Pair<Any, PersonalRecommendation>>)? = null
}

/** Keep [ForYouVisibleRows.feedInWindow] current for the feed this modifier is on. */
internal fun Modifier.trackForYouFeedInWindow(rows: ForYouVisibleRows): Modifier = onGloballyPositioned { coordinates ->
    val bounds = coordinates.boundsInWindow()
    val top = coordinates.positionInWindow().y
    val inWindow = (bounds.top - top).roundToInt()..(bounds.bottom - top).roundToInt()
    val visible = inWindow.takeIf {
        coordinates.size.width > 0 && bounds.width >= coordinates.size.width - 1f && bounds.height > 0f
    }
    if (visible != rows.feedInWindow) rows.feedInWindow = visible
}

/** Register one card row for visibility tracking while it is composed. */
@Composable
internal fun TrackForYouRow(
    rows: ForYouVisibleRows,
    key: Any,
    state: LazyListState,
    shown: List<PersonalRecommendation>,
) {
    DisposableEffect(rows, key, state, shown) {
        val entry = ForYouVisibleRows.Entry(state, shown)
        rows.rows[key] = entry
        onDispose { if (rows.rows[key] === entry) rows.rows.remove(key) }
    }
}

/**
 * Report cards once each has stayed on screen for [ForYouCardVisibility.SETTLE_MILLIS] while nothing
 * scrolls, the screen is resumed and the feed is wholly across the window. Only the part of the feed
 * inside the window counts. Every card waits on its own, so a change elsewhere on screen never
 * restarts another card's wait; cards that come on screen together are reported together. A wait
 * reports a card only if it is still shown when the wait ends. Each card is reported once per
 * restart; the screen model also drops cards it already recorded.
 */
@Composable
internal fun ReportSettledVisibleCards(
    active: Boolean,
    restartKeys: Array<Any?>,
    feed: LazyListState,
    rows: ForYouVisibleRows,
    onVisible: (List<PersonalRecommendation>) -> Unit,
) {
    val report: State<(List<PersonalRecommendation>) -> Unit> = rememberUpdatedState(onVisible)
    val reported = remember(*restartKeys) { HashSet<Pair<Long, String>>() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(active, lifecycle, *restartKeys) {
        if (!active) return@LaunchedEffect
        val scope = this

        fun settledCards() = rows.visibleEntries(feed)?.map { it.second }

        fun resumed() = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        val visibleNow = snapshotFlow { settledCards() }
        // Counted as each pause happens, so a wait notices a pause the flow below never saw.
        var pauses = 0
        val pauseCounter = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) pauses++ }
        lifecycle.addObserver(pauseCounter)
        // The card keys waiting to be reported, each with the wait it belongs to.
        val pending = HashMap<Pair<Long, String>, Job>()
        try {
            combine(lifecycle.currentStateFlow, visibleNow) { state, visible ->
                visible.takeIf { state.isAtLeast(Lifecycle.State.RESUMED) }
            }
                .distinctUntilChanged()
                .collect { visible ->
                    val onScreen = visible.orEmpty().associateBy { it.manga.source to it.manga.url }
                    // A card that left the screen, or a scroll or pause, ends its wait.
                    pending.keys.filterNot { it in onScreen }.forEach { pending.remove(it) }
                    val arrived = onScreen.filterKeys { it !in pending && it !in reported }
                    if (arrived.isEmpty()) return@collect
                    lateinit var wait: Job
                    wait = scope.launch(start = CoroutineStart.LAZY) {
                        var waiting = arrived.keys
                        var pausesSeen = pauses
                        while (true) {
                            delay(ForYouCardVisibility.SETTLE_MILLIS)
                            // A pause during the wait, even one already over, starts the wait again.
                            if (pauses != pausesSeen) {
                                pausesSeen = pauses
                                continue
                            }
                            // Cards that left the screen were taken from this wait; the rest must still be shown.
                            waiting = waiting.filterTo(HashSet()) { pending[it] === wait }
                            if (waiting.isEmpty()) return@launch
                            val shownNow = (if (resumed()) settledCards() else null).orEmpty()
                                .mapTo(HashSet()) { it.manga.source to it.manga.url }
                            val due = waiting.filter { it in shownNow }
                            due.forEach { pending.remove(it) }
                            val fresh = due.filter { reported.add(it) }.mapNotNull { arrived[it] }
                            if (fresh.isNotEmpty()) report.value(fresh)
                            // A card hidden just as its wait ended waits again.
                            waiting = waiting.filterTo(HashSet()) { it !in shownNow }
                            if (waiting.isEmpty()) return@launch
                        }
                    }
                    arrived.keys.forEach { pending[it] = wait }
                    wait.start()
                }
        } finally {
            lifecycle.removeObserver(pauseCounter)
        }
    }
}
// KMK <--
