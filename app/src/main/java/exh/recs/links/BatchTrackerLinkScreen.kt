package exh.recs.links

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.ui.setting.SettingsScreen
import tachiyomi.presentation.core.components.material.padding

// KMK -->
/** One tag per tracker on a bulk tracking row: filled with ✓ when linked, outlined when not. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TrackerLinkTags(
    trackers: List<Tracker>,
    linked: Set<Long>,
    mangaId: Long,
    title: String,
    run: TrackerAutoLinker.Run?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onTrackerClick: ((Long) -> Unit)? = null,
) {
    if (trackers.isEmpty()) return
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall)) {
        trackers.forEach { tracker ->
            val key = TrackerAutoLinker.Key(mangaId, tracker.id)
            val isLinked = tracker.id in linked && run?.reviewKeys?.contains(key) != true
            val issue = when {
                isLinked || run == null -> null
                key in run.reviewKeys -> stringResource(R.string.kmk_tracker_links_tag_review, tracker.name)
                key in run.failures -> stringResource(R.string.kmk_tracker_links_tag_failed, tracker.name)
                key in run.choiceKeys -> stringResource(R.string.kmk_tracker_links_tag_choose, tracker.name)
                else -> null
            }
            val description = when {
                issue != null -> stringResource(R.string.kmk_tracker_links_row_status, title, issue)
                isLinked -> stringResource(R.string.kmk_tracker_links_tag_linked, tracker.name)
                else -> stringResource(R.string.kmk_tracker_links_tag_not_linked, tracker.name)
            }
            val tagModifier = if (onTrackerClick == null) {
                Modifier.clearAndSetSemantics { contentDescription = description }
            } else {
                val label = if (issue != null) description else stringResource(R.string.kmk_tracker_links_row_status, title, description)
                Modifier.heightIn(min = 48.dp)
                    .clickable(enabled = enabled, role = Role.Button) { onTrackerClick(tracker.id) }
                    .clearAndSetSemantics { contentDescription = label }
            }
            Surface(
                shape = MaterialTheme.shapes.small,
                color = if (isLinked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                border = if (isLinked) null else AssistChipDefaults.assistChipBorder(enabled = true),
                modifier = Modifier.padding(top = MaterialTheme.padding.extraSmall).then(tagModifier),
            ) {
                Row(
                    Modifier.padding(horizontal = MaterialTheme.padding.small, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isLinked) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.width(14.dp).height(14.dp))
                        Spacer(Modifier.width(MaterialTheme.padding.extraSmall))
                    }
                    Text(
                        issue ?: tracker.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            issue != null -> MaterialTheme.colorScheme.error
                            isLinked -> MaterialTheme.colorScheme.onSecondaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

/**
 * The bulk page's tracker card: links per tracker and one button that links the rest automatically. Titles a tracker has no
 * clear match for aren't offered again; the reader can link those from the manga's Trackers.
 */
@Composable
internal fun TrackerLinksCard(
    trackers: List<Tracker>,
    links: Map<Long, Set<Long>>,
    mangaIds: List<Long>,
    tried: Set<TrackerAutoLinker.Key>,
    run: TrackerAutoLinker.Run?,
    onLink: () -> Unit,
    onTryAgain: () -> Unit,
    onOpenSettings: () -> Unit,
    evaluationMode: Boolean = false,
) {
    if (mangaIds.isEmpty()) return
    val current = run?.takeIf { it.matches(mangaIds, trackers) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
    ) {
        Column(
            Modifier.padding(
                start = MaterialTheme.padding.medium,
                end = MaterialTheme.padding.small,
                top = MaterialTheme.padding.medium,
                bottom = MaterialTheme.padding.small,
            ),
        ) {
            Text(
                stringResource(R.string.kmk_tracker_links_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() },
            )
            if (trackers.isEmpty()) {
                Text(stringResource(R.string.kmk_tracker_links_sign_in), style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onOpenSettings) { Text(stringResource(R.string.kmk_tracker_links_open_settings)) }
                }
                return@Column
            }
            trackers.forEach { tracker ->
                val count = mangaIds.count { tracker.id in links[it].orEmpty() }
                Text(
                    stringResource(R.string.kmk_tracker_links_count, tracker.name, count, mangaIds.size),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (run?.finished == false && current == null) {
                Text(stringResource(R.string.kmk_tracker_links_busy), style = MaterialTheme.typography.bodySmall)
                return@Column
            }
            if (current != null) {
                if (!current.finished) {
                    Text(
                        stringResource(R.string.kmk_tracker_links_running, current.done, current.total),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = MaterialTheme.padding.small).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    LinearProgressIndicator(
                        progress = { if (current.total == 0) 0f else current.done.toFloat() / current.total },
                        modifier = Modifier.fillMaxWidth().padding(vertical = MaterialTheme.padding.small),
                    )
                    return@Column
                }
                RunResult(current, onTryAgain)
                if (current.failed > 0 || current.needsReview > 0 || current.needsChoice > 0) return@Column
            }
            val untried = mangaIds.any { id ->
                trackers.any { it.id !in links[id].orEmpty() && TrackerAutoLinker.Key(id, it.id) !in tried }
            }
            if (untried) {
                Text(
                    stringResource(if (evaluationMode) R.string.kmk_tracker_links_evaluation else R.string.kmk_tracker_links_scope),
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(onClick = onLink) { Text(stringResource(R.string.kmk_tracker_links_action)) }
                }
            }
        }
    }
}

@Composable
private fun RunResult(run: TrackerAutoLinker.Run, onTryAgain: () -> Unit) {
    val parts = buildList {
        if (run.linked > 0) add(pluralStringResource(R.plurals.kmk_tracker_links_linked, run.linked, run.linked))
        if (run.notFound > 0) add(pluralStringResource(R.plurals.kmk_tracker_links_not_found_note, run.notFound, run.notFound))
        if (run.needsReview > 0) add(pluralStringResource(R.plurals.kmk_tracker_links_review, run.needsReview, run.needsReview))
        if (run.needsChoice > 0) add(pluralStringResource(R.plurals.kmk_tracker_links_choose, run.needsChoice, run.needsChoice))
    }
    Column(Modifier.padding(top = MaterialTheme.padding.small).semantics { liveRegion = LiveRegionMode.Polite }) {
        if (parts.isNotEmpty()) {
            Text(
                parts.joinToString(" "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (run.failed > 0) {
            Text(
                pluralStringResource(R.plurals.kmk_tracker_links_unreached, run.failed, run.failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            TextButton(onClick = onTryAgain, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.kmk_tracker_links_try_again))
            }
        }
    }
}

/** Opens tracker settings from the bulk page. */
internal fun trackerSettingsScreen() = SettingsScreen(SettingsScreen.Destination.Tracking)
// KMK <--
