package exh.recs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import tachiyomi.domain.manga.model.Manga

@Composable
internal fun forYouCardState(
    manga: Manga,
    generation: Long,
    onShown: (Manga, Long) -> Unit,
    subscribe: (String, Long) -> Flow<Manga?>,
): State<Manga> = key(manga.source, manga.url, manga.id) {
    LaunchedEffect(generation) { onShown(manga, generation) }
    produceState(initialValue = manga) {
        subscribe(manga.url, manga.source).filterNotNull().collect { value = it }
    }
}
