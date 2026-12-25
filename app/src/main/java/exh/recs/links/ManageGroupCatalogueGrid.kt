package exh.recs.links

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.domain.track.model.LocalTrackingActionPolicy
import eu.kanade.tachiyomi.R
import exh.util.rememberEvaluationModeEnabled
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import androidx.compose.ui.res.pluralStringResource as androidPluralString
import androidx.compose.ui.res.stringResource as androidString

// KMK v0.9.0 -->
/** Status and rating options for the tracked groups catalogue. */
internal enum class GroupListFilter {
    ALL,
    READING,
    PLANNED,
    COMPLETED,
    LOVE,
    // KMK v0.9.0: every rating can be filtered, not only Love
    LIKE,
    DISLIKE,
    NOT_INTERESTED,
    ;

    fun accepts(preview: CataloguePreview): Boolean = accepts(preview.status, preview.rating)

    fun accepts(status: LocalTrackedWorkStatus?, rating: Int?): Boolean = when (this) {
        ALL -> true
        READING -> status == LocalTrackedWorkStatus.READING
        PLANNED -> status == LocalTrackedWorkStatus.PLANNED
        COMPLETED -> status == LocalTrackedWorkStatus.COMPLETED
        LOVE -> rating == MangaRating.LOVE.value
        LIKE -> rating == MangaRating.LIKE.value
        DISLIKE -> rating == MangaRating.DISLIKE.value
        NOT_INTERESTED -> rating == MangaRating.NOT_INTERESTED.value
    }
}

@Composable
internal fun GroupListFilter.label(): String = when (this) {
    GroupListFilter.ALL -> stringResource(MR.strings.all)
    GroupListFilter.READING -> stringResource(LocalTrackingActionPolicy.statusLabel(LocalTrackedWorkStatus.READING))
    GroupListFilter.PLANNED -> stringResource(LocalTrackingActionPolicy.statusLabel(LocalTrackedWorkStatus.PLANNED))
    GroupListFilter.COMPLETED -> stringResource(LocalTrackingActionPolicy.statusLabel(LocalTrackedWorkStatus.COMPLETED))
    GroupListFilter.LOVE -> stringResource(KMR.strings.taste_love)
    GroupListFilter.LIKE -> stringResource(KMR.strings.rated_manga_rating_like)
    GroupListFilter.DISLIKE -> stringResource(KMR.strings.rated_manga_rating_dislike)
    GroupListFilter.NOT_INTERESTED -> stringResource(KMR.strings.rated_manga_rating_not_interested)
}

/** KMK 0.9.6: status and rating filters as chips across the top of the list (owner preferred them to a menu). */
@Composable
internal fun GroupFilterChips(current: GroupListFilter, onSelect: (GroupListFilter) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GroupListFilter.entries.forEach { filter ->
            FilterChip(
                selected = current == filter,
                onClick = { onSelect(filter) },
                label = { Text(filter.label()) },
            )
        }
    }
}

/** One row of the cover grid: [groups] side by side, [columns] wide, sharing one list item so covers load as it scrolls in. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GroupGridRow(
    groups: List<CatalogueName>,
    columns: Int,
    rowKey: String,
    list: LazyListState,
    picked: List<String>,
    masked: Boolean,
    openId: String? = null,
    recovery: GroupEditionRecovery,
    hydrate: Boolean,
    onOpen: (CatalogueName) -> Unit,
    onToggle: (CatalogueName) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        groups.forEach { group ->
            val isPicked = group.groupId in picked
            // On wide screens, the group open beside the grid is outlined like a selection
            val isOpen = group.groupId == openId
            val selecting = picked.isNotEmpty()
            Column(
                Modifier
                    .weight(1f)
                    .semantics { selected = isPicked || isOpen }
                    .combinedClickable(
                        role = Role.Button,
                        onClickLabel = androidString(R.string.kmk_manage_open_group),
                        onLongClickLabel = stringResource(KMR.strings.manga_groups_select),
                        onLongClick = { onToggle(group) },
                        onClick = { if (selecting) onToggle(group) else onOpen(group) },
                    ),
            ) {
                Box(
                    if (isPicked || isOpen) {
                        Modifier.border(3.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.extraSmall)
                    } else {
                        Modifier
                    },
                ) {
                    VisibleEditionThumbnail(
                        list,
                        rowKey,
                        group.primary,
                        group.preview.cover,
                        masked,
                        recovery,
                        hydrate = hydrate,
                        fallbacks = group.preview.fallbackCovers,
                        modifier = Modifier.fillMaxWidth(),
                        coverSources = group.preview.coverSources,
                    )
                    CoverBadge(
                        pluralStringResource(KMR.plurals.link_group_management_source_count, group.preview.count, group.preview.count),
                        Modifier.align(Alignment.TopStart).padding(4.dp),
                    )
                    group.preview.chapter?.takeIf { it > 0 }?.let { chapter ->
                        CoverBadge(
                            androidString(R.string.kmk_manage_grid_chapter, eu.kanade.presentation.track.formatLocalChapterNumber(chapter)),
                            Modifier.align(Alignment.BottomEnd).padding(4.dp),
                        )
                    }
                    if (isPicked) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = CircleShape,
                            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(2.dp),
                            )
                        }
                    }
                }
                Text(
                    managedGroupLabel(catalogueCaption(group)),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        // keep the last row's tiles the same width as the others
        repeat(columns - groups.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun CoverBadge(text: String, modifier: Modifier) {
    Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), shape = MaterialTheme.shapes.extraSmall, modifier = modifier) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
    }
}

/**
 * Asks which of the selected groups stays before merging the others into it. The group with the most sources is chosen first.
 */
@Composable
internal fun MergeSelectedGroupsDialog(
    groups: List<CatalogueName>,
    // counts a source once even when several of the groups have it; null until known
    total: Int?,
    onDismiss: () -> Unit,
    onMerge: (keep: CatalogueName, others: List<CatalogueName>) -> Unit,
) {
    var keepId by remember(groups) { mutableStateOf(groups.maxByOrNull { it.preview.count }?.groupId) }
    val masked = rememberEvaluationModeEnabled()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(androidString(R.string.manage_group_merge_question)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (groups.size > 2) {
                    Text(
                        androidPluralString(R.plurals.main_source_merge_count, groups.size, groups.size),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(stringResource(KMR.strings.manga_groups_merge_keep))
                LazyColumn(Modifier.heightIn(max = 260.dp)) {
                    items(groups, key = { it.groupId }) { group ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(selected = keepId == group.groupId, role = Role.RadioButton) { keepId = group.groupId }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = keepId == group.groupId, onClick = null)
                            ManageGroupThumbnail(masked = masked) { group.preview.cover }
                            Column(Modifier.padding(start = 8.dp)) {
                                Text(managedGroupLabel(catalogueCaption(group)))
                                Text(
                                    pluralStringResource(KMR.plurals.link_group_management_source_count, group.preview.count, group.preview.count),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                Text(total?.let { androidPluralString(R.plurals.manage_group_merge_total, it, it) }.orEmpty())
                Text(androidString(R.string.manage_group_sharing))
            }
        },
        confirmButton = {
            TextButton(
                enabled = keepId != null,
                onClick = {
                    val keep = groups.first { it.groupId == keepId }
                    onMerge(keep, groups.filter { it.groupId != keepId })
                },
            ) { Text(stringResource(KMR.strings.same_name_groups_bulk_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(MR.strings.action_cancel)) } },
    )
}
// KMK <--
