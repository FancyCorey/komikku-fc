package eu.kanade.presentation.browse.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAny
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.library.components.CommonMangaItemDefaults
import eu.kanade.presentation.library.components.MangaComfortableGridItem
import eu.kanade.presentation.manga.components.RatioSwitchToPanorama
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK: keep the cards just scrolled past, so sliding back does not build them again. Nothing extra is built while idle.
private val CardRowCacheWindow = LazyLayoutCacheWindow(
    aheadFraction = 1f,
    behindFraction = 1f,
    isNonScrollCachingEnabled = false,
)

@Composable
fun GlobalSearchCardRow(
    titles: List<Manga>,
    getManga: @Composable (Manga) -> State<Manga>,
    onClick: (Manga) -> Unit,
    onLongClick: (Manga) -> Unit,
    // KMK -->
    selection: List<Manga>,
    isSelected: ((Manga) -> Boolean)? = null,
    showLibraryState: Boolean = true,
    // For You reads which cards are on screen from this state.
    state: LazyListState = rememberLazyListState(),
    // KMK <--
) {
    if (titles.isEmpty()) {
        EmptyResultItem()
        return
    }

    // The row shares one observer instead of subscribing for each visible cover.
    val panoramaCover = remember { Injekt.get<UiPreferences>() }.usePanoramaCoverFlow.collectAsState().value
    LazyRow(
        // KMK -->
        state = state,
        // KMK <--
        contentPadding = PaddingValues(MaterialTheme.padding.small),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
        // KMK
        cacheWindow = CardRowCacheWindow,
    ) {
        items(titles) {
            // KMK: only the subscription belongs to one manga. Keying the whole card kept its layout from being reused.
            val title by key(it.source, it.url, it.id) { getManga(it) }
            MangaItem(
                title = title.title,
                cover = title.asMangaCover(),
                usePanoramaCover = panoramaCover,
                isFavorite = title.favorite,
                onClick = { onClick(title) },
                onLongClick = { onLongClick(title) },
                // KMK -->
                isSelected = isSelected?.invoke(title) ?: selection.fastAny { selected -> selected.id == title.id },
                showLibraryState = showLibraryState,
                // KMK <--
            )
        }
    }
}

@Composable
internal fun MangaItem(
    title: String,
    cover: MangaCover,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    // KMK -->
    isSelected: Boolean = false,
    usePanoramaCover: Boolean? = null,
    showLibraryState: Boolean = true,
    onCoverError: (() -> Unit)? = null,
    // KMK <--
) {
    // KMK -->
    val panoramaCover = usePanoramaCover ?: Injekt.get<UiPreferences>().usePanoramaCoverFlow.collectAsState().value
    val coverRatio = remember(cover.mangaId, cover.url) { mutableFloatStateOf(1f) }
    // KMK <--
    Box(
        modifier = Modifier.width(
            // KMK -->
            if (panoramaCover && coverRatio.floatValue <= RatioSwitchToPanorama) 205.dp else 96.dp,
            // KMK <--
        ),
    ) {
        MangaComfortableGridItem(
            title = title,
            titleMaxLines = 3,
            coverData = cover,
            onCoverError = onCoverError,
            coverBadgeStart = {
                InLibraryBadge(enabled = showLibraryState && isFavorite)
            },
            // KMK -->
            isSelected = isSelected,
            coverRatio = coverRatio,
            usePanoramaCover = panoramaCover,
            fitToPanoramaCover = true,
            // KMK <--
            coverAlpha = if (showLibraryState && isFavorite) CommonMangaItemDefaults.BrowseFavoriteCoverAlpha else 1f,
            onClick = onClick,
            onLongClick = onLongClick,
        )
    }
}

@Composable
internal fun EmptyResultItem() {
    Text(
        text = stringResource(MR.strings.no_results_found),
        modifier = Modifier
            .padding(
                horizontal = MaterialTheme.padding.medium,
                vertical = MaterialTheme.padding.small,
            ),
    )
}
