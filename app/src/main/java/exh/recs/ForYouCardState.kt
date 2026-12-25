package exh.recs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import tachiyomi.domain.manga.model.Manga

/**
 * Whether the feed row around a card is on screen. The feed builds rows a little ahead and keeps them a little
 * after, so a built card is not yet a shown card. A flow, because every card waits on it: snapshot state would wake
 * each of them on every frame of a scroll.
 */
internal val LocalForYouRowOnScreen = staticCompositionLocalOf<StateFlow<Boolean>> { MutableStateFlow(true) }

@Composable
internal fun forYouCardState(
    manga: Manga,
    generation: Long,
    onShown: (Manga, Long) -> Unit,
    subscribe: (String, Long) -> Flow<Manga?>,
): State<Manga> = key(manga.source, manga.url, manga.id) {
    val rowOnScreen = LocalForYouRowOnScreen.current
    LaunchedEffect(generation, rowOnScreen) {
        // Showing a card can start an online chapter check, so a row built ahead waits.
        rowOnScreen.first { it }
        onShown(manga, generation)
    }
    produceState(initialValue = manga, rowOnScreen) {
        // A row kept out of view holds its last state and asks the database nothing until it returns.
        rowOnScreen.collectLatest { onScreen ->
            if (onScreen) subscribe(manga.url, manga.source).filterNotNull().collect { value = it }
        }
    }
}
