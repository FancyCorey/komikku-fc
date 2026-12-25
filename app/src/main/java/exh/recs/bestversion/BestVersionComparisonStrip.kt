package exh.recs.bestversion

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Constraints
import kotlin.math.abs
import kotlin.math.roundToInt

// KMK -->
/**
 * One version's place in the chapter comparison: its scroll position and one zoom for the whole chapter.
 *
 * Zooming makes every page really taller instead of enlarging a finished screen, so the list keeps scrolling, stopping at
 * the ends and loading only the pages in view by itself. The sideways position belongs to the strip and not to a page,
 * which is why it stays put across page boundaries. As in the Long strip reader, the point under the fingers is kept.
 */
@Stable
internal class BestVersionStripState {
    val list = LazyListState()

    var scale by mutableFloatStateOf(1f)
        private set

    /** Left edge of the strip, in pane widths, so it means the same after the pane changes size. */
    var left by mutableFloatStateOf(0f)
        private set

    /** Empty space on each side of a page, as a share of the pane width. It grows with the zoom, as in the reader. */
    var sidePadding by mutableFloatStateOf(0f)

    /** Paged reading modes turn pages instead of scrolling, and keep one zoom for all of them. */
    var pagedZoom by mutableStateOf(ComparisonZoom())
    var pagedPosition by mutableIntStateOf(0)

    val zoomed get() = scale > 1f || pagedZoom.scale > 1f

    private val ratios = mutableStateMapOf<Int, Float>()
    private var jump by mutableStateOf<Jump?>(null)

    private data class Jump(val page: Int, val index: Int, val offset: Int)

    /** The list only knows whole pixels. A pinch has many small steps, so the lost fractions would add up to a visible drift. */
    private var exact: Exact? = null

    private class Exact(val index: Int, val offset: Int, val value: Float)

    /** The page being read. A page chosen by number counts even when the end of the chapter keeps it from the top. */
    val page: Int by derivedStateOf {
        val chosen = jump?.takeIf { it.index == list.firstVisibleItemIndex && it.offset == list.firstVisibleItemScrollOffset }
        val atEnd = !list.canScrollForward && list.canScrollBackward
        when {
            chosen != null -> chosen.page
            atEnd -> list.layoutInfo.totalItemsCount - 1
            else -> list.firstVisibleItemIndex
        }
    }

    suspend fun jumpTo(page: Int) {
        list.scrollToItem(page)
        jump = Jump(page, list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
    }

    /** Height of a page before zoom, in pixels. Pages keep their measured shape after they leave the screen. */
    fun baseHeight(index: Int, width: Int): Float = width * (1f - 2 * sidePadding) * (ratios[index] ?: UNKNOWN_RATIO)

    fun height(index: Int, width: Int): Int = (baseHeight(index, width) * scale).roundToInt()

    /** Records a page's shape once its image is known, without moving what is on screen below it. */
    fun onPageMeasured(index: Int, ratio: Float, width: Int) {
        val known = ratios[index]
        if (ratio <= 0f || !ratio.isFinite() || (known != null && abs(known - ratio) <= known * 0.01f)) return
        val before = height(index, width)
        // Applied at once, so the list measures the new height together with the scroll correction.
        Snapshot.withMutableSnapshot { ratios[index] = ratio }
        val growth = height(index, width) - before
        val offset = list.firstVisibleItemScrollOffset
        if (index != list.firstVisibleItemIndex || offset <= 0 || growth == 0) return
        if (list.isScrollInProgress) {
            list.dispatchRawDelta(growth.toFloat())
        } else {
            val jumped = jump?.takeIf { it.index == index && it.offset == offset }
            val corrected = (offset + growth).coerceAtLeast(0)
            list.requestScrollToItem(index, corrected)
            jump = jumped?.copy(offset = corrected)
        }
    }

    /** Applies a pinch: the strip point under [centroid] stays under the fingers, which moved by [pan]. */
    fun transform(width: Int, centroid: Offset, factor: Float, pan: Offset) {
        if (width <= 0) return
        val next = (scale * factor).coerceIn(1f, MAX_SCALE)
        val change = next / scale
        val x = centroid.x / width
        left = (x - (x - left) * change + pan.x / width).coerceIn(1f - next, 0f)
        if (change == 1f) {
            if (pan.y != 0f) list.dispatchRawDelta(-pan.y)
            return
        }
        scale = next
        val index = list.firstVisibleItemIndex
        val rounded = list.firstVisibleItemScrollOffset
        val current = exact?.takeIf { it.index == index && it.offset == rounded }?.value ?: rounded.toFloat()
        val offset = (current + centroid.y) * change - centroid.y - pan.y
        // The list finds the right page itself when this lands before or after the first visible one.
        list.requestScrollToItem(index, offset.roundToInt())
        exact = Exact(index, offset.roundToInt(), offset)
    }

    /** Moves the strip sideways and returns how far it could go. */
    fun panSideways(width: Int, delta: Float): Float {
        if (width <= 0) return 0f
        val before = left
        left = (left + delta / width).coerceIn(1f - scale, 0f)
        return (left - before) * width
    }

    fun fit() {
        pagedZoom = ComparisonZoom()
        val view = list.layoutInfo.viewportSize
        if (scale > 1f) transform(view.width, Offset(view.width / 2f, view.height / 2f), 1f / scale, Offset.Zero)
    }

    companion object {
        const val MAX_SCALE = 5f

        /** An ordinary manga page. Used until the image says otherwise, so pages off screen do not all load at once. */
        const val UNKNOWN_RATIO = 1.4f
    }
}

/** The chapter as one continuous strip. [page] draws inside the pane's width, so its controls keep their normal size. */
@Composable
internal fun BestVersionComparisonStrip(
    state: BestVersionStripState,
    pageCount: Int,
    modifier: Modifier = Modifier,
    page: @Composable BoxScope.(index: Int, width: Int) -> Unit,
) {
    var width by remember { mutableIntStateOf(0) }
    val sideways = rememberScrollableState { delta -> state.panSideways(width, delta) }
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { width = it.width }
            .clipToBounds()
            .stripPinch(state)
            .scrollable(sideways, Orientation.Horizontal, enabled = state.scale > 1f),
        state = state.list,
    ) {
        items(pageCount, key = { it }, contentType = { "page" }) { index ->
            Box(
                modifier = Modifier.layout { measurable, constraints ->
                    val height = state.height(index, constraints.maxWidth)
                    val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, height.coerceAtMost(MAX_MEASURED)))
                    layout(constraints.maxWidth, height) { placeable.place(0, 0) }
                },
                contentAlignment = Alignment.Center,
            ) { page(index, width) }
        }
    }
}

/** Draws a page image at the strip's zoom and sideways position. Panning only redraws; it does not measure again. */
internal fun Modifier.stripImage(state: BestVersionStripState, index: Int): Modifier = layout { measurable, constraints ->
    val pane = constraints.maxWidth
    val width = (pane * (1f - 2 * state.sidePadding)).roundToInt()
    val height = state.baseHeight(index, pane).roundToInt().coerceAtMost(MAX_MEASURED)
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(pane, constraints.maxHeight) {
        placeable.placeWithLayer(0, 0) {
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = state.scale
            scaleY = state.scale
            translationX = pane * (state.left + state.sidePadding * state.scale)
        }
    }
}

/**
 * Two fingers zoom and move the strip. It looks at touches before the list does, otherwise a pinch that starts by moving
 * up or down would scroll. One finger is left to the list, unless it is what remains of a pinch.
 */
private fun Modifier.stripPinch(state: BestVersionStripState): Modifier = pointerInput(state) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var pinching = false
        var zoom = 1f
        var travel = Offset.Zero
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (pinching || event.changes.count { it.pressed } > 1) {
                val factor = event.calculateZoom()
                val pan = event.calculatePan()
                if (!pinching) {
                    zoom *= factor
                    travel += pan
                    val spread = abs(1f - zoom) * event.calculateCentroidSize(useCurrent = false)
                    pinching = spread > viewConfiguration.touchSlop || travel.getDistance() > viewConfiguration.touchSlop
                }
                if (pinching) {
                    val centroid = event.calculateCentroid(useCurrent = false)
                    if (centroid != Offset.Unspecified) state.transform(size.width, centroid, factor, pan)
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            }
        } while (event.changes.any { it.pressed })
    }
}

/** Compose cannot measure an item as wide as a tablet that is much taller than this. */
private const val MAX_MEASURED = 200_000
// KMK <--
