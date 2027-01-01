package eu.kanade.presentation.track

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.kanade.domain.track.model.LocalTrackingActionPolicy
import eu.kanade.tachiyomi.ui.manga.track.EarlierTrackingValuePolicy
import eu.kanade.tachiyomi.ui.manga.track.TrackItem
import tachiyomi.domain.tracker.model.EarlierTrackingValue
import tachiyomi.domain.tracker.model.EarlierTrackingValue.Field
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource
import java.time.format.DateTimeFormatter

/** KMK: the tracking details that were replaced. Null [values] are still loading. */
@Composable
internal fun EarlierTrackingValuesDialog(
    values: List<EarlierTrackingValue>?,
    entries: List<TrackItem>,
    dateFormat: DateTimeFormatter,
    inProgress: Boolean,
    onRestore: (EarlierTrackingValue) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(KMR.strings.earlier_values)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(if (values?.isEmpty() == true) KMR.strings.earlier_values_empty else KMR.strings.earlier_values_summary))
                values.orEmpty().forEach { earlier ->
                    val item = entries.firstOrNull { it.tracker.id == earlier.trackerId }
                    val value = when (earlier.field) {
                        Field.START_DATE, Field.FINISH_DATE -> dateFormat.format(earlier.value.toLong().toLocalTrackingDate())
                        Field.CHAPTER -> formatTrackingNumber(earlier.value.toDouble(), locale)
                        Field.SCORE -> item?.track?.let {
                            formatTrackerScoreLabel(item.tracker.displayScore(it.copy(score = earlier.value.toDouble())), locale)
                        } ?: formatTrackingNumber(earlier.value.toDouble(), locale)
                        Field.STATUS -> if (item == null) {
                            stringResource(LocalTrackingActionPolicy.statusLabel(EarlierTrackingValuePolicy.localStatus(earlier.value)!!))
                        } else {
                            item.tracker.getStatus(earlier.value.toDouble().toLong())?.let { stringResource(it) }.orEmpty()
                        }
                    }
                    val title = stringResource(
                        KMR.strings.earlier_values_title,
                        stringResource(EarlierTrackingValuePolicy.writeField(earlier.field).label()),
                        item?.tracker?.name ?: stringResource(KMR.strings.tracking_sync_this_device),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(title, color = MaterialTheme.colorScheme.onSurface)
                            Text(
                                stringResource(
                                    KMR.strings.earlier_values_replaced,
                                    value,
                                    dateFormat.format(earlier.changedAt.toLocalTrackingDate()),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        val restore = stringResource(KMR.strings.earlier_values_restore_label, value)
                        TextButton(
                            onClick = { onRestore(earlier) },
                            enabled = !inProgress,
                            modifier = Modifier.semantics { onClick(label = restore, action = null) },
                        ) {
                            Text(stringResource(MR.strings.action_restore))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismissRequest) { Text(stringResource(MR.strings.action_close)) } },
    )
}
