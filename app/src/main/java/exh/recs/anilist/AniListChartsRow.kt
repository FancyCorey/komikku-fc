package exh.recs.anilist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.browse.components.EmptyResultItem
import eu.kanade.presentation.browse.components.GlobalSearchLoadingResultItem
import eu.kanade.presentation.browse.components.InLibraryBadge
import eu.kanade.presentation.library.components.CommonMangaItemDefaults
import eu.kanade.presentation.manga.components.MangaCover
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.BadgeGroup
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/** @param enabled false while manga are being selected: these titles come from no source, so they can't be. */
@Composable
internal fun AniListChartsRow(
    state: AniListChartsScreenModel.State,
    enabled: Boolean,
    onLoad: () -> Unit,
    onChoose: (AniListChart) -> Unit,
    onOpen: (AniListChartEntry) -> Unit,
) {
    LaunchedEffect(Unit) { onLoad() }
    Column(Modifier.fillMaxWidth().padding(top = MaterialTheme.padding.small)) {
        Text(
            text = stringResource(KMR.strings.for_you_anilist_title),
            modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
            style = MaterialTheme.typography.titleMedium,
        )
        FlowRow(
            modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            AniListChart.entries.forEach { chart ->
                FilterChip(
                    selected = chart == state.chart,
                    onClick = { onChoose(chart) },
                    label = { Text(stringResource(chart.label)) },
                )
            }
        }
        val entries = state.entries
        when {
            state.failed -> Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(KMR.strings.for_you_anilist_failed), Modifier.weight(1f))
                TextButton(onClick = onLoad) { Text(stringResource(MR.strings.action_retry)) }
            }
            entries == null -> GlobalSearchLoadingResultItem()
            entries.isEmpty() -> EmptyResultItem()
            // Another list starts at its first title
            else -> key(state.chart) {
                LazyRow(
                    state = rememberLazyListState(),
                    contentPadding = PaddingValues(MaterialTheme.padding.small),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
                ) {
                    items(entries, key = { it.id }) { entry ->
                        AniListTitleCard(entry, enabled) { onOpen(entry) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AniListTitleCard(entry: AniListChartEntry, enabled: Boolean, onClick: () -> Unit) {
    val inLibrary = entry.mangaId != null
    Column(
        modifier = Modifier
            .width(96.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(4.dp),
    ) {
        Box {
            MangaCover.Book(
                data = entry.coverUrl,
                modifier = Modifier.fillMaxWidth(),
                alpha = if (inLibrary) CommonMangaItemDefaults.BrowseFavoriteCoverAlpha else 1f,
            )
            if (inLibrary) {
                BadgeGroup(Modifier.padding(4.dp).align(Alignment.TopStart)) { InLibraryBadge(enabled = true) }
            }
        }
        Text(
            text = entry.title,
            modifier = Modifier.padding(4.dp),
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = MaterialTheme.typography.labelMedium.fontSize,
                lineHeight = MaterialTheme.typography.bodySmall.lineHeight,
            ),
            minLines = 2,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
