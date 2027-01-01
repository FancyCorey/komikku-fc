package eu.kanade.presentation.more.settings.screen.data

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.kanade.tachiyomi.data.sync.SyncDataJob
import eu.kanade.tachiyomi.data.sync.optional.Pick
import eu.kanade.tachiyomi.data.sync.optional.SyncReview
import eu.kanade.tachiyomi.data.sync.optional.TrackingReview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.i18n.stringResource

@Composable
internal fun TrackingSyncReviewEntry(
    trackedMangaEnabled: Boolean,
    syncNow: (Context) -> Unit,
    scope: CoroutineScope,
) {
    val context = LocalContext.current.applicationContext
    val revision by SyncReview.changed.collectAsStateWithLifecycle()
    var refresh by remember { mutableIntStateOf(0) }
    var review by remember { mutableStateOf<TrackingReview?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var approvalFailed by remember { mutableStateOf(false) }
    var syncStartFailed by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }

    fun startSync() {
        syncStartFailed = try {
            if (SyncDataJob.isRunning(context)) {
                true
            } else {
                syncNow(context)
                false
            }
        } catch (_: Exception) {
            true
        }
    }

    LaunchedEffect(revision, refresh, trackedMangaEnabled) {
        try {
            review = SyncReview.current()
            loadFailed = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            loadFailed = true
        }
    }

    val message = when {
        applying -> stringResource(KMR.strings.sync_tracking_review_applying)
        syncStartFailed && review?.approved == true -> stringResource(KMR.strings.sync_tracking_review_start_failed)
        loadFailed -> stringResource(KMR.strings.sync_tracking_review_load_failed)
        approvalFailed -> stringResource(KMR.strings.sync_tracking_review_approval_failed)
        else -> null
    }
    if (message != null) {
        Text(
            text = message,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (loadFailed) {
        TextButton(onClick = { refresh++ }) { Text(stringResource(MR.strings.action_retry)) }
    }

    val pending = review?.takeUnless { loadFailed } ?: return
    key(pending.token) {
        if (pending.approved) {
            TrackingSyncApproved(
                enabled = trackedMangaEnabled && !applying,
                onSyncNow = ::startSync,
            )
        } else {
            TrackingSyncReviewPrompt(
                review = pending,
                trackedMangaEnabled = trackedMangaEnabled,
                applying = applying,
                onConfirm = { picks ->
                    if (!applying) {
                        applying = true
                        approvalFailed = false
                        syncStartFailed = false
                        scope.launch {
                            try {
                                SyncReview.approve(pending.token, picks)
                                review = pending.copy(approved = true)
                                startSync()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                approvalFailed = true
                            } finally {
                                applying = false
                                refresh++
                            }
                        }
                    }
                },
            )
        }
    }
}

@Composable
internal fun TrackingSyncApproved(enabled: Boolean, onSyncNow: () -> Unit) {
    Text(
        text = stringResource(KMR.strings.sync_tracking_review_approved),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall,
    )
    TextButton(onClick = onSyncNow, enabled = enabled) {
        Text(stringResource(SYMR.strings.pref_sync_now))
    }
}

@Composable
internal fun TrackingSyncReviewPrompt(
    review: TrackingReview,
    trackedMangaEnabled: Boolean,
    applying: Boolean,
    onConfirm: (Map<String, Pick>) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var picks by remember { mutableStateOf(emptyMap<String, Pick>()) }

    TextButton(
        onClick = { open = true },
        enabled = !applying,
    ) {
        Text(stringResource(KMR.strings.sync_tracking_review_open))
    }

    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = {
                Text(
                    text = stringResource(
                        if (review.first) {
                            KMR.strings.sync_tracking_review_first
                        } else {
                            KMR.strings.sync_tracking_review_title
                        },
                    ),
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(KMR.strings.sync_tracking_review_local_count, review.localCount))
                    Text(stringResource(KMR.strings.sync_tracking_review_remote_count, review.remoteCount))
                    if (review.conflicts.isEmpty()) {
                        Text(stringResource(KMR.strings.sync_tracking_review_result_count, review.resultCount))
                    }
                    if (review.preview.isNotEmpty()) {
                        Text(
                            text = stringResource(KMR.strings.sync_tracking_review_preview_changes),
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleSmall,
                        )
                        review.preview.forEach { change -> Text(change) }
                    }
                    if (review.conflicts.isNotEmpty()) {
                        Text(stringResource(KMR.strings.sync_tracking_review_pick_each))
                    }
                    if (!trackedMangaEnabled) {
                        Text(stringResource(KMR.strings.sync_tracking_review_enable))
                    }
                    review.conflicts.forEach { conflict ->
                        Text(
                            text = conflict.title,
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Column(Modifier.selectableGroup()) {
                            TrackingReviewOption(
                                label = stringResource(KMR.strings.sync_tracking_review_local),
                                summary = conflict.local,
                                selected = picks[conflict.id] == Pick.LOCAL,
                                onSelect = { picks = picks + (conflict.id to Pick.LOCAL) },
                            )
                            TrackingReviewOption(
                                label = stringResource(KMR.strings.sync_tracking_review_remote),
                                summary = conflict.remote,
                                selected = picks[conflict.id] == Pick.REMOTE,
                                onSelect = { picks = picks + (conflict.id to Pick.REMOTE) },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = trackedMangaEnabled && !applying && review.conflicts.all { it.id in picks },
                    onClick = {
                        open = false
                        onConfirm(picks)
                    },
                ) {
                    Text(stringResource(KMR.strings.sync_tracking_review_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { open = false }) {
                    Text(stringResource(KMR.strings.sync_tracking_review_later))
                }
            },
        )
    }
}

@Composable
private fun TrackingReviewOption(
    label: String,
    summary: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(summary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
