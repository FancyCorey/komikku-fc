package eu.kanade.presentation.more.settings.widget

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlinx.coroutines.delay

internal const val SOFT_FLASH_ALPHA = .16f

/** Time for the page to slide in and scroll before the flash starts. */
internal const val SOFT_FLASH_DELAY = 600L

/** One slow fade in and out. It never blinks, so it stays comfortable for people sensitive to flashing. */
internal suspend fun Animatable<Float, AnimationVector1D>.softFlash() {
    snapTo(0f)
    delay(SOFT_FLASH_DELAY)
    animateTo(1f, tween(700))
    delay(700)
    animateTo(0f, tween(1000))
}

/**
 * Softly flashes the row with [key] in the list this is applied to, once for each [request].
 * It waits until [ready], for rows that load after the page opens.
 */
@Composable
internal fun Modifier.flashRow(state: LazyListState, key: String?, ready: Boolean, request: Int): Modifier {
    val strength = remember { Animatable(0f) }
    var shownRequest by rememberSaveable { mutableIntStateOf(-1) }
    LaunchedEffect(ready, request) {
        if (!ready || shownRequest == request) return@LaunchedEffect
        shownRequest = request
        strength.softFlash()
    }
    val color = MaterialTheme.colorScheme.surfaceTint
    return clipToBounds().drawWithContent {
        drawContent()
        if (strength.value > 0f) {
            val layout = state.layoutInfo
            layout.visibleItemsInfo.firstOrNull { it.key == key }?.let { row ->
                drawRect(
                    color = color,
                    topLeft = Offset(0f, (row.offset - layout.viewportStartOffset).toFloat()),
                    size = Size(size.width, row.size.toFloat()),
                    alpha = SOFT_FLASH_ALPHA * strength.value,
                )
            }
        }
    }
}
