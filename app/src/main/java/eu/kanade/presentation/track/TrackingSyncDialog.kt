package eu.kanade.presentation.track

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.kanade.domain.track.model.LocalTrackingActionPolicy
import eu.kanade.tachiyomi.ui.manga.track.LocalTrackingReconciliationPolicy
import eu.kanade.tachiyomi.ui.manga.track.TrackItem
import eu.kanade.tachiyomi.ui.manga.track.TrackingSyncPolicy
import eu.kanade.tachiyomi.ui.manga.track.TrackingSyncPolicy.Value
import exh.util.TrackWriteField
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** KMK: shows only what differs. Nothing that would replace a real value is chosen for the reader. */
@Composable
internal fun TrackingSyncDialog(
    work: LocalTrackedWork,
    entries: List<TrackItem>,
    dateFormat: DateTimeFormatter,
    choices: Map<TrackWriteField, Value>,
    onChoose: (TrackWriteField, Value?) -> Unit,
    onUpdate: () -> Unit,
    onDismissRequest: () -> Unit,
    skipped: Set<TrackWriteField> = emptySet(),
    onSkip: (TrackWriteField, Boolean) -> Unit = { _, _ -> },
    failed: Set<Long> = emptySet(),
    inProgress: Boolean = false,
) {
    val locale = LocalConfiguration.current.locales[0]
    val differences = remember(work, entries) { TrackingSyncPolicy.differences(work, entries) }
    val plan = remember(work, entries, choices, skipped) { TrackingSyncPolicy.plan(work, entries, differences, choices, skipped) }
    val device = stringResource(KMR.strings.tracking_sync_this_device)
    val names = entries.associate { it.tracker.id to it.tracker.name }

    @Composable
    fun name(place: Long?) = if (place == null) device else names[place].orEmpty()

    @Composable
    fun label(field: TrackWriteField, value: Value?, item: TrackItem?): String = when (value) {
        null -> stringResource(KMR.strings.tracking_sync_blank)
        is Value.Status -> stringResource(LocalTrackingActionPolicy.statusLabel(value.status))
        is Value.Day -> dateFormat.format(Instant.ofEpochMilli(value.millis).atOffset(ZoneOffset.UTC).toLocalDate())
        is Value.Number -> numberLabel(field, value.number, item, locale)
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                if (failed.isEmpty()) {
                    stringResource(KMR.strings.local_tracking_reconcile)
                } else {
                    stringResource(KMR.strings.tracking_sync_failed, failed.mapNotNull(names::get).joinToString())
                },
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when {
                    differences.isEmpty() -> Text(stringResource(KMR.strings.tracking_sync_nothing))
                    failed.isNotEmpty() -> Text(
                        stringResource(KMR.strings.tracking_sync_failed_summary),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    else -> Text(stringResource(KMR.strings.tracking_sync_summary))
                }
                differences.forEach { difference ->
                    Column(modifier = Modifier.selectableGroup()) {
                        val update = difference.field !in skipped
                        val toggle = Modifier.toggleable(update, enabled = !inProgress, role = Role.Checkbox) { onSkip(difference.field, !it) }
                        Row(
                            modifier = Modifier.fillMaxWidth().then(if (difference.needsChoice) Modifier else toggle.heightIn(min = 48.dp)),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(difference.field.label()),
                                modifier = Modifier.weight(1f).semantics { heading() },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            // Filling a detail can be left out
                            if (!difference.needsChoice) Checkbox(checked = update, onCheckedChange = null, enabled = !inProgress)
                        }
                        if (difference.needsChoice) {
                            Text(stringResource(KMR.strings.tracking_sync_choose), style = MaterialTheme.typography.bodySmall)
                            val chosen = choices[difference.field]?.takeIf { choice -> difference.options.any { it.value == choice } }
                            difference.options.forEach { option ->
                                // A tracker's value is written the way the tracker shows it
                                val item = if (null in option.places) null else entries.firstOrNull { it.tracker.id == option.places.first() }
                                Choice(
                                    title = label(difference.field, option.value, item),
                                    summary = option.places.map { name(it) }.joinToString(),
                                    selected = chosen == option.value,
                                    enabled = !inProgress,
                                    onClick = { onChoose(difference.field, option.value) },
                                )
                            }
                            Choice(
                                title = stringResource(KMR.strings.tracking_sync_leave),
                                summary = stringResource(KMR.strings.tracking_sync_leave_summary),
                                selected = chosen == null,
                                enabled = !inProgress,
                                onClick = { onChoose(difference.field, null) },
                            )
                        } else {
                            val value = difference.target(null)!!
                            difference.placesToChange(value).forEach { place ->
                                val item = entries.firstOrNull { it.tracker.id == place }
                                val current = if (item == null) {
                                    TrackingSyncPolicy.localValue(difference.field, work)
                                } else {
                                    TrackingSyncPolicy.trackerValue(difference.field, item)
                                }
                                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}) {
                                    Text(name(place), color = MaterialTheme.colorScheme.onSurface)
                                    Text(
                                        text = stringResource(
                                            KMR.strings.tracking_sync_change,
                                            label(difference.field, current, item),
                                            label(difference.field, value, item),
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
                if (plan.datesReversed) {
                    Text(stringResource(KMR.strings.local_tracking_date_order_error), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (differences.isEmpty()) {
                TextButton(onClick = onDismissRequest) { Text(stringResource(MR.strings.action_ok)) }
            } else {
                TextButton(onClick = onUpdate, enabled = !inProgress && !plan.isEmpty && !plan.datesReversed) {
                    Text(stringResource(if (failed.isEmpty()) KMR.strings.tracking_sync_update else KMR.strings.tracking_sync_retry))
                }
            }
        },
        dismissButton = if (differences.isEmpty()) {
            null
        } else {
            { TextButton(onClick = onDismissRequest) { Text(stringResource(MR.strings.action_cancel)) } }
        },
    )
}

@Composable
private fun Choice(title: String, summary: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column {
            Text(title, color = MaterialTheme.colorScheme.onSurface)
            Text(summary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal fun TrackWriteField.label() = when (this) {
    TrackWriteField.CHAPTER_PROGRESS -> KMR.strings.track_detail_chapter
    TrackWriteField.SCORE -> MR.strings.score
    TrackWriteField.START_DATE -> MR.strings.track_started_reading_date
    TrackWriteField.FINISH_DATE -> MR.strings.track_finished_reading_date
    else -> KMR.strings.track_detail_status
}

/** What [item]'s tracker would show after getting [number]. Trackers keep whole chapters and their own score steps. */
private fun numberLabel(field: TrackWriteField, number: Double, item: TrackItem?, locale: Locale): String {
    val track = item?.track ?: return formatTrackingNumber(number, locale)
    if (field == TrackWriteField.CHAPTER_PROGRESS) {
        return formatTrackingNumber(LocalTrackingReconciliationPolicy.exportChapter(number)!!, locale)
    }
    val option = LocalTrackingReconciliationPolicy.scoreString(item.tracker, number) ?: return formatTrackingNumber(number, locale)
    val raw = item.tracker.indexToScore(item.tracker.getScoreList().indexOf(option))
    return formatTrackerScoreLabel(item.tracker.displayScore(track.copy(score = raw)), locale)
}
