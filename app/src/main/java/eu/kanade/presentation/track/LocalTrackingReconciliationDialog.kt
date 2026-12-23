package eu.kanade.presentation.track

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.kanade.domain.track.model.LocalTrackingActionPolicy
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.manga.track.LocalTrackingReconciliationPolicy
import eu.kanade.tachiyomi.ui.manga.track.TrackItem
import exh.util.TrackWriteField
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.ui.res.stringResource as androidStringResource

@Composable
fun LocalTrackingReconciliationDialog(
    work: LocalTrackedWork,
    entries: List<TrackItem>,
    dateFormat: DateTimeFormatter,
    // KMK: Block duplicate tracker writes while sending.
    inProgress: Boolean = false,
    pendingExternalWrites: Map<Long, Set<TrackWriteField>> = emptyMap(),
    onImport: (TrackItem) -> Unit,
    onExport: (TrackItem) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(KMR.strings.local_tracking_reconcile_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = work.title,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(KMR.strings.local_tracking_reconcile_notice),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                Text(
                    text = stringResource(
                        KMR.strings.local_tracking_reconcile_local_value,
                        formatMetadata(
                            LocalTrackedWork.Metadata(
                                chapterNumber = work.lastChapterNumber,
                                score = work.score,
                                startDate = work.startDate,
                                finishDate = work.finishDate,
                            ),
                            formattedScore = work.score?.let { formatTrackingNumber(it, locale) },
                            locale = locale,
                            formatDate = { dateFormat.format(it.toLocalTrackingDate()) },
                        ),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                entries.forEach { item ->
                    val track = item.track ?: return@forEach
                    val tracker = item.tracker
                    val metadata = LocalTrackingReconciliationPolicy.externalSnapshot(track, tracker)
                    val displayedScore = track.takeIf { tracker.getScoreList().isNotEmpty() && it.score != 0.0 }
                        ?.let { formatTrackerScoreLabel(tracker.displayScore(it), locale) }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Text(item.tracker.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = stringResource(
                            KMR.strings.local_tracking_reconcile_external_value,
                            formatMetadata(metadata, displayedScore, locale) { dateFormat.format(it.toExternalTrackerComparisonDate()) },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    metadata.status?.let { status ->
                        Text(
                            text = stringResource(
                                KMR.strings.local_tracking_reconcile_status,
                                stringResource(LocalTrackingActionPolicy.statusLabel(status)),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    val retryFields = pendingExternalWrites[tracker.id]
                    val outboundChapter = LocalTrackingReconciliationPolicy.exportChapter(work.lastChapterNumber)
                    if (outboundChapter != null && outboundChapter.toDouble() != work.lastChapterNumber &&
                        (retryFields == null || TrackWriteField.CHAPTER_PROGRESS in retryFields)
                    ) {
                        Text(
                            androidStringResource(R.string.kmk_tracker_comparison_send_chapter, formatTrackingNumber(outboundChapter, locale)),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    val localScore = work.score
                    if (localScore != null && (retryFields == null || TrackWriteField.SCORE in retryFields)) {
                        val scoreOption = LocalTrackingReconciliationPolicy.exportScore(tracker, localScore, track.score)
                        if (scoreOption != null) {
                            val rawScore = tracker.indexToScore(tracker.getScoreList().indexOf(scoreOption))
                            val outboundLabel = formatTrackerScoreLabel(tracker.displayScore(track.copy(score = rawScore)), locale)
                            if (rawScore != localScore || outboundLabel != formatTrackingNumber(localScore, locale)) {
                                Text(
                                    androidStringResource(R.string.kmk_tracker_comparison_send_score, outboundLabel),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                    val useTrackerLabel = stringResource(KMR.strings.wording_tracking_use_account, item.tracker.name)
                    val sendToTrackerLabel = stringResource(KMR.strings.wording_tracking_send_account, item.tracker.name)
                    Row {
                        TextButton(
                            enabled = !inProgress,
                            onClick = { onImport(item) },
                            modifier = Modifier.semantics { onClick(label = useTrackerLabel, action = null) },
                        ) {
                            Text(stringResource(KMR.strings.local_tracking_import))
                        }
                        TextButton(
                            enabled = !inProgress,
                            onClick = { onExport(item) },
                            modifier = Modifier.semantics { onClick(label = sendToTrackerLabel, action = null) },
                        ) {
                            Text(stringResource(KMR.strings.local_tracking_export))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(MR.strings.action_ok))
            }
        },
    )
}

// KMK -->
@Composable
private fun formatMetadata(
    metadata: LocalTrackedWork.Metadata,
    formattedScore: String?,
    locale: Locale,
    formatDate: (Long) -> String,
): String = listOfNotNull(
    metadata.chapterNumber?.let { stringResource(KMR.strings.wording_tracking_chapter, formatTrackingNumber(it, locale)) },
    formattedScore?.let { stringResource(KMR.strings.wording_tracking_score, it) },
    metadata.startDate?.let { stringResource(KMR.strings.wording_tracking_start_date, formatDate(it)) },
    metadata.finishDate?.let { stringResource(KMR.strings.wording_tracking_finish_date, formatDate(it)) },
).joinToString(" • ").ifBlank { stringResource(KMR.strings.wording_tracking_no_data) }
// KMK <--
