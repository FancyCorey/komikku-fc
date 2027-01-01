package eu.kanade.presentation.track

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.icerock.moko.resources.StringResource
import eu.kanade.domain.track.model.LocalTrackingActionPolicy
import eu.kanade.presentation.components.DropdownMenu
import eu.kanade.presentation.manga.components.LocalTrackDetailsFocus
import eu.kanade.presentation.theme.TachiyomiPreviewTheme
import eu.kanade.presentation.track.components.TrackLogoIcon
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.ui.manga.track.TrackItem
import eu.kanade.tachiyomi.ui.manga.track.TrackerEntry
import eu.kanade.tachiyomi.util.lang.toLocalDate
import eu.kanade.tachiyomi.util.system.copyToClipboard
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource
import java.time.format.DateTimeFormatter

@Composable
fun TrackInfoDialogHome(
    entries: List<TrackerEntry>,
    dateFormat: DateTimeFormatter,
    onStatusClick: (TrackItem) -> Unit,
    onChapterClick: (TrackItem) -> Unit,
    onScoreClick: (TrackItem) -> Unit,
    onStartDateEdit: (TrackItem) -> Unit,
    onEndDateEdit: (TrackItem) -> Unit,
    onNewSearch: (TrackItem) -> Unit,
    onOpenInBrowser: (TrackItem) -> Unit,
    onRemoved: (TrackItem) -> Unit,
    onCopyLink: (TrackItem) -> Unit,
    onTogglePrivate: (TrackItem) -> Unit,
    // KMK v0.8.21-fix2: Local is a peer entry in this same list, opened by a single click that
    // always shows the local status/list workflow -- never an automatic write. See TrackerEntry's
    // doc for why Local isn't just another TrackItem.
    onLocalClick: () -> Unit,
    onLocalTitleClick: () -> Unit = {},
    onLocalDetailsClick: (LocalTrackDetailsFocus) -> Unit = {},
    onLocalChapterClick: () -> Unit = {},
    onLocalReconcileClick: () -> Unit = {},
    onLocalOtherVersionsClick: () -> Unit = {},
    showLocalOtherVersions: Boolean = true,
    onLocalSettingsClick: () -> Unit = {},
    localDateFormat: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE,
    localTitle: String? = null,
    onMangaGroupClick: (() -> Unit)? = null,
    onLocalRemoveClick: (() -> Unit)? = null,
    firstTrackerId: Long = 0L,
    onShowFirstChange: ((TrackItem, Boolean) -> Unit)? = null,
    onEarlierValuesClick: (() -> Unit)? = null,
) {
    // KMK -->
    val external = entries.filterIsInstance<TrackerEntry.External>().map { it.item }
    val (linked, notLinked) = external.partition { it.track != null }
    val hasLocal = entries.any { it is TrackerEntry.Local && it.work != null }
    // The page stays visible behind the sheet, except on screens too low to spare the room
    val screenHeight = LocalConfiguration.current.screenHeightDp
    val maxHeight = if (screenHeight >= 600) (screenHeight * 0.76f).dp else Dp.Unspecified
    // KMK <--
    Column(
        modifier = Modifier
            .animateContentSize()
            .heightIn(max = maxHeight)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .windowInsetsPadding(WindowInsets.systemBars),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        entries.forEach { entry ->
            when (entry) {
                is TrackerEntry.Local -> LocalTrackerInfoItem(
                    work = entry.work,
                    title = localTitle,
                    dateFormat = localDateFormat,
                    onClick = onLocalClick,
                    onTitleClick = onLocalTitleClick,
                    onDetailsClick = onLocalDetailsClick,
                    onChapterClick = onLocalChapterClick,
                    onReconcileClick = onLocalReconcileClick,
                    onSettingsClick = onLocalSettingsClick,
                    hasExternalTrackers = linked.isNotEmpty(),
                    onEarlierValuesClick = onEarlierValuesClick,
                    onRemoveClick = onLocalRemoveClick,
                )
                is TrackerEntry.External -> if (entry.item.track != null) {
                    // Keeps an open menu and the screen reader's place with its tracker when the order changes
                    key(entry.item.tracker.id) {
                        ExternalTrackerRow(
                            item = entry.item,
                            dateFormat = dateFormat,
                            onStatusClick = onStatusClick,
                            onChapterClick = onChapterClick,
                            onScoreClick = onScoreClick,
                            onStartDateEdit = onStartDateEdit,
                            onEndDateEdit = onEndDateEdit,
                            onNewSearch = onNewSearch,
                            onOpenInBrowser = onOpenInBrowser,
                            onRemoved = onRemoved,
                            onCopyLink = onCopyLink,
                            onTogglePrivate = onTogglePrivate,
                            showsFirst = entry.item.tracker.id == firstTrackerId,
                            // Reached from Your progress when that is being tracked
                            onEarlierValuesClick = onEarlierValuesClick.takeIf { !hasLocal },
                            onShowFirstChange = onShowFirstChange.takeIf { linked.size > 1 || entry.item.tracker.id == firstTrackerId },
                        )
                    }
                }
            }
        }
        if (notLinked.isNotEmpty()) AddTrackers(notLinked, onNewSearch)
        val local = entries.filterIsInstance<TrackerEntry.Local>().firstOrNull()?.work
        if (local != null && (onMangaGroupClick != null || showLocalOtherVersions)) {
            // KMK v0.9.0: the group and other sources are part of this manga's progress, so they sit with it as rows
            Column {
                if (onMangaGroupClick != null) {
                    LocalTrackingLinkRow(
                        icon = Icons.Outlined.CollectionsBookmark,
                        title = androidx.compose.ui.res.stringResource(R.string.tracking_manga_groups_heading),
                        summary = stringResource(KMR.strings.local_tracking_group_summary),
                        onClick = onMangaGroupClick,
                    )
                }
                if (showLocalOtherVersions) {
                    LocalTrackingLinkRow(
                        icon = Icons.Outlined.Search,
                        title = stringResource(KMR.strings.local_tracking_other_versions),
                        summary = stringResource(KMR.strings.local_tracking_other_versions_summary),
                        onClick = onLocalOtherVersionsClick,
                    )
                }
            }
        }
    }
}

/** KMK: the services this manga isn't on yet, as buttons that take one line together instead of one each. */
@Composable
private fun AddTrackers(items: List<TrackItem>, onNewSearch: (TrackItem) -> Unit) {
    val label = stringResource(MR.strings.add_tracking)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items.forEach { item ->
                key(item.tracker.id) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                            .clickable(onClickLabel = label, role = Role.Button) { onNewSearch(item) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(
                            painter = painterResource(item.tracker.getLogo()),
                            contentDescription = null,
                            modifier = Modifier.size(28.dp).clip(MaterialTheme.shapes.small),
                        )
                        Text(item.tracker.name, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExternalTrackerRow(
    item: TrackItem,
    dateFormat: DateTimeFormatter,
    onStatusClick: (TrackItem) -> Unit,
    onChapterClick: (TrackItem) -> Unit,
    onScoreClick: (TrackItem) -> Unit,
    onStartDateEdit: (TrackItem) -> Unit,
    onEndDateEdit: (TrackItem) -> Unit,
    onNewSearch: (TrackItem) -> Unit,
    onOpenInBrowser: (TrackItem) -> Unit,
    onRemoved: (TrackItem) -> Unit,
    onCopyLink: (TrackItem) -> Unit,
    onTogglePrivate: (TrackItem) -> Unit,
    showsFirst: Boolean,
    onShowFirstChange: ((TrackItem, Boolean) -> Unit)?,
    onEarlierValuesClick: (() -> Unit)?,
) {
    if (item.track != null) {
        val locale = LocalConfiguration.current.locales[0]
        val supportsScoring = item.tracker.getScoreList().isNotEmpty()
        val supportsReadingDates = item.tracker.supportsReadingDates
        val supportsPrivate = item.tracker.supportsPrivateTracking
        TrackInfoItem(
            title = item.track.title,
            tracker = item.tracker,
            status = item.tracker.getStatus(item.track.status),
            onStatusClick = { onStatusClick(item) },
            chapters = formatTrackingNumber(item.track.lastChapterRead, locale).let {
                val totalChapters = item.track.totalChapters
                if (totalChapters > 0) {
                    // Add known total chapter count
                    "$it / ${formatTrackingNumber(totalChapters, locale)}"
                } else {
                    it
                }
            },
            onChaptersClick = { onChapterClick(item) },
            score = item.track.takeIf { supportsScoring && it.score != 0.0 }
                ?.let { formatTrackerScoreLabel(item.tracker.displayScore(it), locale) },
            onScoreClick = { onScoreClick(item) }
                .takeIf { supportsScoring },
            startDate = remember(item.track.startDate) { dateFormat.format(item.track.startDate.toLocalDate()) }
                .takeIf { supportsReadingDates && item.track.startDate != 0L },
            onStartDateClick = { onStartDateEdit(item) } // TODO
                .takeIf { supportsReadingDates },
            endDate = dateFormat.format(item.track.finishDate.toLocalDate())
                .takeIf { supportsReadingDates && item.track.finishDate != 0L },
            onEndDateClick = { onEndDateEdit(item) }
                .takeIf { supportsReadingDates },
            onNewSearch = { onNewSearch(item) },
            onOpenInBrowser = { onOpenInBrowser(item) },
            onRemoved = { onRemoved(item) },
            onCopyLink = { onCopyLink(item) },
            private = item.track.private,
            onTogglePrivate = { onTogglePrivate(item) }
                .takeIf { supportsPrivate },
            showsFirst = showsFirst,
            onShowFirstChange = onShowFirstChange?.let { change -> { first -> change(item, first) } },
            onEarlierValuesClick = onEarlierValuesClick,
        )
    }
}

// KMK v0.8.21-fix2 -->
/**
 * The Local tracker's row in [TrackInfoDialogHome], rendered as a peer to every external tracker
 * row below them. A single tap always opens the local status/list workflow via [onClick] --
 * whether or not a [LocalTrackedWork] already exists -- so Local behaves like tapping any other
 * unconfigured/configured tracker instead of writing a status automatically.
 */
@Composable
private fun LocalTrackerInfoItem(
    work: LocalTrackedWork?,
    title: String?,
    dateFormat: DateTimeFormatter,
    onClick: () -> Unit,
    onTitleClick: () -> Unit,
    onDetailsClick: (LocalTrackDetailsFocus) -> Unit,
    onChapterClick: () -> Unit,
    onReconcileClick: () -> Unit,
    onSettingsClick: () -> Unit,
    // KMK v0.9.0: reconciling only means something when an external tracker is connected
    hasExternalTrackers: Boolean = true,
    onEarlierValuesClick: (() -> Unit)?,
    onRemoveClick: (() -> Unit)? = null,
) {
    if (work == null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.Schedule,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
            )
            // KMK v0.9.0: say what local tracking is before the reader starts it
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
                    .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    stringResource(KMR.strings.track_locally),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    stringResource(KMR.strings.local_tracking_start_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LocalTrackerSettingsButton(onSettingsClick)
        }
        return
    }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.Schedule,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clickable(
                        onClickLabel = stringResource(KMR.strings.local_tracking_view_versions),
                        onClick = onTitleClick,
                    )
                    .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = stringResource(KMR.strings.local_tracking_header),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            LocalTrackerMenu(
                onReconcileClick = onReconcileClick.takeIf { hasExternalTrackers },
                onEarlierValuesClick = onEarlierValuesClick,
                onSettingsClick = onSettingsClick,
                onRemoveClick = onRemoveClick,
            )
        }
        val locale = LocalConfiguration.current.locales[0]
        TrackDetailsPanel(
            status = stringResource(LocalTrackingActionPolicy.statusLabel(work.status)),
            onStatusClick = onClick,
            chapters = formatTrackingNumber(work.lastChapterNumber ?: 0.0, locale),
            onChaptersClick = onChapterClick,
            score = work.score?.let { formatTrackingNumber(it, locale) },
            onScoreClick = { onDetailsClick(LocalTrackDetailsFocus.SCORE) },
            startDate = work.startDate?.let { dateFormat.format(it.toLocalTrackingDate()) },
            onStartDateClick = { onDetailsClick(LocalTrackDetailsFocus.START_DATE) },
            endDate = work.finishDate?.let { dateFormat.format(it.toLocalTrackingDate()) },
            onEndDateClick = { onDetailsClick(LocalTrackDetailsFocus.FINISH_DATE) },
            showScore = true,
            showDates = true,
        )
    }
}

/** KMK: what is used less often than the values themselves. */
@Composable
private fun LocalTrackerMenu(
    onReconcileClick: (() -> Unit)?,
    onEarlierValuesClick: (() -> Unit)?,
    onSettingsClick: () -> Unit,
    onRemoveClick: (() -> Unit)?,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = stringResource(KMR.strings.wording_tracker_more, stringResource(KMR.strings.local_tracking_header)),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOfNotNull(
                onReconcileClick?.let { KMR.strings.local_tracking_reconcile to it },
                onEarlierValuesClick?.let { KMR.strings.earlier_values to it },
                KMR.strings.kmk_local_tracking_settings to onSettingsClick,
                onRemoveClick?.let { KMR.strings.remove_local_tracking to it },
            ).forEach { (label, onClick) ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = {
                        expanded = false
                        onClick()
                    },
                )
            }
        }
    }
}

@Composable
private fun LocalTrackingLinkRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    summary: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.padding(horizontal = 8.dp))
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
    }
}

@Composable
private fun LocalTrackerSettingsButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = Icons.Outlined.Settings,
            contentDescription = stringResource(MR.strings.action_settings),
        )
    }
}

@Composable
private fun TrackDetailsPanel(
    status: String,
    onStatusClick: () -> Unit,
    chapters: String?,
    onChaptersClick: (() -> Unit)?,
    score: String?,
    onScoreClick: () -> Unit,
    startDate: String?,
    onStartDateClick: (() -> Unit)?,
    endDate: String?,
    onEndDateClick: (() -> Unit)?,
    showScore: Boolean,
    showDates: Boolean,
) {
    Box(
        modifier = Modifier
            .padding(top = 12.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(8.dp)
            .clip(RoundedCornerShape(6.dp)),
    ) {
        Column {
            // KMK v0.9.0: every value says what it is; an empty one invites the reader to add it
            val add = stringResource(KMR.strings.track_detail_add)
            val values = buildList {
                add(TrackerDetail(status, onStatusClick, label = stringResource(KMR.strings.track_detail_status)))
                add(TrackerDetail(chapters, onChaptersClick, "-", label = stringResource(KMR.strings.track_detail_chapter)))
                if (showScore) add(TrackerDetail(score, onScoreClick, add, label = stringResource(MR.strings.score)))
            }
            TrackDetailsLine(values)
            if (showDates) {
                HorizontalDivider()
                TrackDetailsLine(
                    listOf(
                        TrackerDetail(startDate, onStartDateClick, add, label = stringResource(MR.strings.track_started_reading_date)),
                        TrackerDetail(endDate, onEndDateClick, add, label = stringResource(MR.strings.track_finished_reading_date)),
                    ),
                )
            }
        }
    }
}

private data class TrackerDetail(
    val value: String?,
    val onClick: (() -> Unit)?,
    val placeholder: String = "",
    val label: String? = null,
)

@Composable
private fun TrackDetailsLine(details: List<TrackerDetail>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val fontSize = MaterialTheme.typography.bodyMedium.fontSize
        val minimumCellWidth = with(LocalDensity.current) { fontSize.toDp() * 4.5f } + 24.dp
        if (maxWidth / details.size < minimumCellWidth) {
            Column {
                details.forEachIndexed { index, detail ->
                    if (index > 0) HorizontalDivider()
                    TrackDetailsItem(detail, Modifier.fillMaxWidth())
                }
            }
        } else {
            Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                details.forEachIndexed { index, detail ->
                    if (index > 0) VerticalDivider()
                    TrackDetailsItem(detail, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}
// KMK <--

@Composable
private fun TrackInfoItem(
    title: String,
    tracker: Tracker,
    status: StringResource?,
    onStatusClick: () -> Unit,
    chapters: String,
    onChaptersClick: () -> Unit,
    score: String?,
    onScoreClick: (() -> Unit)?,
    startDate: String?,
    onStartDateClick: (() -> Unit)?,
    endDate: String?,
    onEndDateClick: (() -> Unit)?,
    onNewSearch: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onRemoved: () -> Unit,
    onCopyLink: () -> Unit,
    private: Boolean,
    onTogglePrivate: (() -> Unit)?,
    showsFirst: Boolean,
    onShowFirstChange: ((Boolean) -> Unit)?,
    onEarlierValuesClick: (() -> Unit)?,
) {
    val context = LocalContext.current
    val changeMatchLabel = stringResource(MR.strings.track_find_different_match)
    val copyTitleLabel = stringResource(MR.strings.action_copy_tracking_title)
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BadgedBox(
                badge = {
                    if (private) {
                        Badge(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.absoluteOffset(x = (-5).dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.VisibilityOff,
                                contentDescription = stringResource(MR.strings.tracked_privately),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                },
            ) {
                TrackLogoIcon(
                    tracker = tracker,
                    onClick = onOpenInBrowser,
                    onLongClick = onCopyLink,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .combinedClickable(
                        onClick = onNewSearch,
                        onClickLabel = changeMatchLabel,
                        onLongClick = {
                            context.copyToClipboard(title, title)
                        },
                        onLongClickLabel = copyTitleLabel,
                        role = Role.Button,
                    )
                    .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = title,
                    maxLines = if (LocalDensity.current.fontScale > 1.3f) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = changeMatchLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            VerticalDivider()
            TrackInfoItemMenu(
                trackerName = tracker.name,
                onOpenInBrowser = onOpenInBrowser,
                onRemoved = onRemoved,
                onCopyLink = onCopyLink,
                private = private,
                onTogglePrivate = onTogglePrivate,
                showsFirst = showsFirst,
                onShowFirstChange = onShowFirstChange,
                onEarlierValuesClick = onEarlierValuesClick,
            )
        }

        TrackDetailsPanel(
            status = status?.let { stringResource(it) } ?: "",
            onStatusClick = onStatusClick,
            chapters = chapters,
            onChaptersClick = onChaptersClick,
            score = score,
            onScoreClick = onScoreClick ?: {},
            startDate = startDate,
            onStartDateClick = onStartDateClick,
            endDate = endDate,
            onEndDateClick = onEndDateClick,
            showScore = onScoreClick != null,
            showDates = onStartDateClick != null && onEndDateClick != null,
        )
    }
}

private const val UNSET_TEXT_ALPHA = 0.5F

@Composable
private fun TrackDetailsItem(
    detail: TrackerDetail,
    modifier: Modifier,
) {
    Box(
        modifier = modifier
            .then(if (detail.onClick != null) Modifier.clickable(onClick = detail.onClick) else Modifier)
            .padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            detail.label?.let { label ->
                Text(
                    text = label,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = detail.value ?: detail.placeholder,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (detail.value == null) UNSET_TEXT_ALPHA else 1f),
            )
        }
    }
}

@Composable
private fun TrackInfoItemMenu(
    trackerName: String,
    onOpenInBrowser: () -> Unit,
    onRemoved: () -> Unit,
    onCopyLink: () -> Unit,
    private: Boolean,
    onTogglePrivate: (() -> Unit)?,
    showsFirst: Boolean,
    onShowFirstChange: ((Boolean) -> Unit)?,
    onEarlierValuesClick: (() -> Unit)?,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.wrapContentSize(Alignment.TopStart)) {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = stringResource(KMR.strings.wording_tracker_more, trackerName),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            if (onShowFirstChange != null) {
                DropdownMenuItem(
                    text = {
                        Text(stringResource(if (showsFirst) KMR.strings.tracker_show_first_off else KMR.strings.tracker_show_first))
                    },
                    onClick = {
                        onShowFirstChange(!showsFirst)
                        expanded = false
                    },
                )
            }
            if (onEarlierValuesClick != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(KMR.strings.earlier_values)) },
                    onClick = {
                        onEarlierValuesClick()
                        expanded = false
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(MR.strings.action_open_in_browser)) },
                onClick = {
                    onOpenInBrowser()
                    expanded = false
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(MR.strings.action_copy_link)) },
                onClick = {
                    onCopyLink()
                    expanded = false
                },
            )
            if (onTogglePrivate != null) {
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                if (private) {
                                    MR.strings.action_toggle_private_off
                                } else {
                                    MR.strings.action_toggle_private_on
                                },
                            ),
                        )
                    },
                    onClick = {
                        onTogglePrivate()
                        expanded = false
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(MR.strings.action_remove)) },
                onClick = {
                    onRemoved()
                    expanded = false
                },
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun TrackInfoDialogHomePreviews(
    @PreviewParameter(TrackInfoDialogHomePreviewProvider::class)
    content: @Composable () -> Unit,
) {
    TachiyomiPreviewTheme {
        Surface {
            content()
        }
    }
}
