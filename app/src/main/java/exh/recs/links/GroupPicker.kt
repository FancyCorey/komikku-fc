package exh.recs.links

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.tachiyomi.R
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import androidx.compose.ui.res.stringResource as androidStringResource

// KMK v0.9.0 -->
/**
 * Track locally with your groups: the group with this manga's name is already chosen, so one press adds it and brings the
 * group's tracking with it. Several groups with the name are listed without a choice made; close names come after and are never
 * chosen for you; a group holding a title marked "Not the same manga" cannot be chosen. Search finds a group by any of its names.
 */
@Composable
internal fun GroupPickerDialog(
    mangaTitle: String,
    sourceLabel: String?,
    matches: GroupMatches,
    onAddToGroup: (GroupChoice) -> Unit,
    onTrackOnItsOwn: () -> Unit,
    onFindOtherVersions: (() -> Unit)?,
    onDismiss: () -> Unit,
    visible: Boolean = true,
    onReviewGroups: (() -> Unit)? = null,
    chooseForBatch: Boolean = false,
    initiallyOnItsOwn: Boolean = false,
    // KMK v0.9.0: a manga already in a group moves to the chosen group, or leaves its group, straight away
    moving: Boolean = false,
    manga: Manga? = null,
    // KMK: gear to the settings for what a group shares
    onOpenSettings: (() -> Unit)? = null,
) {
    var query by remember { mutableStateOf("") }
    var selected by remember(matches) { mutableStateOf(matches.preselected) }
    var pickedStandalone by remember(matches, initiallyOnItsOwn) { mutableStateOf(initiallyOnItsOwn) }
    val standalone = selected == null && pickedStandalone
    val chosen = matches.all.firstOrNull { it.groupId == selected }
    val offerOtherVersions = chooseForBatch && onFindOtherVersions != null &&
        chosen == null && (matches.exact + matches.close).none { !it.rejected }
    // names used by more than one group: those rows say whether the group is on the rated lists, to tell them apart
    val repeatedNames = remember(matches) {
        matches.all.groupingBy { LibraryGroupSuggestionPlanner.normalize(it.label) }.eachCount().filterValues { it > 1 }.keys
    }
    fun repeated(choice: GroupChoice) = LibraryGroupSuggestionPlanner.normalize(choice.label) in repeatedNames

    if (!visible) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            val title = if (moving) androidStringResource(R.string.manage_group_move_picker) else stringResource(KMR.strings.track_locally)
            if (onOpenSettings != null && !moving) {
                eu.kanade.presentation.components.TitleWithSettings(
                    title = title,
                    settingsDescription = stringResource(KMR.strings.kmk_local_tracking_settings),
                    onSettingsClick = onOpenSettings,
                )
            } else {
                Text(title)
            }
        },
        text = {
            BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                // Leave room for the search field and multiple results after dialog chrome and IME insets.
                val pinSearch = maxHeight >= (180 + 40 * LocalDensity.current.fontScale).dp
                val search: @Composable () -> Unit = {
                    Surface(color = AlertDialogDefaults.containerColor) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = { Text(stringResource(KMR.strings.group_picker_search)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                    if (pinSearch) search()
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    ) {
                        if (!pinSearch) {
                            item(key = "search") { search() }
                        }
                        item(key = "manga") {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MangaCover.Book(
                                    data = manga?.asMangaCover(),
                                    modifier = Modifier.width(32.dp),
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(mangaTitle, style = MaterialTheme.typography.titleSmall)
                                    if (sourceLabel != null) {
                                        Text(
                                            sourceLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                        if (onFindOtherVersions != null && !offerOtherVersions) {
                            item(key = "other-versions") {
                                TextButton(onClick = onFindOtherVersions) {
                                    Text(stringResource(KMR.strings.local_tracking_other_versions))
                                }
                            }
                        }
                        if (offerOtherVersions && query.isBlank()) {
                            item(key = "no-matching-group") {
                                Text(
                                    androidStringResource(R.string.kmk_bulk_tracking_no_matching_group),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                        if (query.isBlank()) {
                            matches.selectionOutsideSuggestions(selected)?.let { selectedChoice ->
                                item(key = "selected") {
                                    GroupChoiceRow(selectedChoice, selected = true, showRated = repeated(selectedChoice)) { selected = selectedChoice.groupId }
                                }
                            }
                            if (matches.exact.isNotEmpty()) {
                                item(key = "h-exact") {
                                    SectionLabel(
                                        stringResource(
                                            if (matches.exact.size == 1) KMR.strings.group_picker_matches_one else KMR.strings.group_picker_matches_many,
                                        ),
                                    )
                                }
                                if (matches.exact.size > 1 && onReviewGroups != null) {
                                    item(key = "review-groups") {
                                        TextButton(onClick = onReviewGroups) {
                                            Text(stringResource(KMR.strings.group_picker_review_same_name))
                                        }
                                    }
                                }
                                items(matches.exact, key = { "e-${it.groupId}" }) {
                                    GroupChoiceRow(it, it.groupId == selected, showRated = repeated(it)) { selected = it.groupId }
                                }
                            }
                            if (matches.close.isNotEmpty()) {
                                item(key = "h-close") { SectionLabel(stringResource(KMR.strings.group_picker_close)) }
                                items(matches.close, key = { "c-${it.groupId}" }) {
                                    GroupChoiceRow(it, it.groupId == selected, showRated = repeated(it)) { selected = it.groupId }
                                }
                            }
                        } else {
                            // the chosen group stays on top while searching, so the button never acts on a group out of sight
                            val found = listOfNotNull(chosen) + matches.all.filter { it.groupId != selected && GroupMatchFinder.matchesQuery(it, query) }
                            item(key = "h-all") { SectionLabel(stringResource(KMR.strings.group_picker_results)) }
                            items(found, key = { "a-${it.groupId}" }) {
                                GroupChoiceRow(it, it.groupId == selected, showRated = repeated(it)) { selected = it.groupId }
                            }
                        }
                        if (!offerOtherVersions) {
                            item(key = "own") {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .selectable(selected = standalone, role = Role.RadioButton) {
                                            selected = null
                                            pickedStandalone = true
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = standalone, onClick = null)
                                    Text(
                                        stringResource(if (moving) KMR.strings.rated_manga_action_remove_from_group else KMR.strings.group_picker_on_its_own),
                                        Modifier.padding(start = MaterialTheme.padding.small),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (offerOtherVersions) {
                TextButton(onClick = requireNotNull(onFindOtherVersions)) {
                    Text(stringResource(KMR.strings.local_tracking_other_versions))
                }
            } else {
                TextButton(
                    enabled = standalone || (chosen != null && !chosen.rejected),
                    onClick = { if (chosen != null) onAddToGroup(chosen) else onTrackOnItsOwn() },
                ) {
                    Text(
                        when {
                            moving && standalone -> stringResource(KMR.strings.rated_manga_action_remove_from_group)
                            moving -> androidStringResource(R.string.manage_group_move_version)
                            else -> stringResource(
                                when {
                                    chooseForBatch -> MR.strings.action_apply
                                    standalone -> MR.strings.action_track
                                    else -> KMR.strings.group_picker_add
                                },
                            )
                        },
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(MR.strings.action_cancel)) }
        },
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = MaterialTheme.padding.small, bottom = 2.dp),
    )
}

@Composable
internal fun GroupChoiceRow(choice: GroupChoice, selected: Boolean, showRated: Boolean = false, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .selectable(selected = selected, enabled = !choice.rejected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = MaterialTheme.padding.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = !choice.rejected)
        MangaCover.Book(
            data = choice.cover?.asMangaCover(),
            contentDescription = choice.label,
            modifier = Modifier.padding(start = MaterialTheme.padding.small).width(32.dp).height(46.dp),
        )
        Column(Modifier.weight(1f).padding(start = MaterialTheme.padding.small)) {
            Text(choice.label, color = if (choice.rejected) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
            Text(
                text = listOfNotNull(
                    pluralStringResource(KMR.plurals.link_group_management_source_count, choice.versionCount, choice.versionCount),
                    // KMK v0.9.0: with several groups of one name, say which one the rated lists show
                    if (showRated) {
                        stringResource(if (choice.ratedVersions > 0) KMR.strings.same_name_groups_rated else KMR.strings.same_name_groups_not_rated)
                    } else {
                        null
                    },
                    choice.otherName?.let { stringResource(KMR.strings.group_picker_also_known, it) },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (choice.overlapMembers.isNotEmpty()) {
                Text(stringResource(KMR.strings.group_picker_combines_confirmed), style = MaterialTheme.typography.bodySmall)
            }
            choice.tracking?.let { work ->
                Text(
                    text = listOfNotNull(
                        stringResource(eu.kanade.domain.track.model.LocalTrackingActionPolicy.statusLabel(work.status)),
                        work.lastChapterNumber?.takeIf { it > 0.0 }?.let {
                            stringResource(MR.strings.display_mode_chapter, eu.kanade.presentation.util.formatChapterNumber(it))
                        },
                        work.score?.takeIf { it > 0.0 }?.let { "★ " + eu.kanade.presentation.util.formatChapterNumber(it) },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (choice.rejected) {
                Text(
                    text = stringResource(KMR.strings.group_picker_rejected),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/** The Trackers sheet result for a saved join, including setup and Undo recovery. */
@Composable
internal fun GroupAddedNotice(
    groupLabel: String,
    undoResult: GroupUndoNotice?,
    enabled: Boolean,
    onUndo: () -> Unit,
    setupIncomplete: Boolean,
    membershipChanged: Boolean,
    onRetrySetup: () -> Unit,
) {
    if (undoResult?.membershipRestored == true && undoResult != GroupUndoNotice.RESTORED) {
        Column(Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium)) {
            GroupUndoRecoveryNotice(undoResult, onRetry = onUndo, enabled = enabled)
        }
        return
    }
    if (undoResult == null && (setupIncomplete || membershipChanged)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium)) {
            Text(
                text = if (membershipChanged) {
                    androidStringResource(R.string.kmk_batch_tracking_group_changed)
                } else {
                    stringResource(KMR.strings.group_picker_setup_incomplete, groupLabel)
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            FlowRow {
                if (setupIncomplete) {
                    TextButton(onClick = onRetrySetup, enabled = enabled) {
                        Text(stringResource(KMR.strings.track_locally_retry_setup))
                    }
                }
                TextButton(onClick = onUndo, enabled = enabled) { Text(stringResource(MR.strings.action_undo)) }
            }
        }
        return
    }
    val message = when (undoResult) {
        null -> stringResource(KMR.strings.group_picker_added, groupLabel)
        GroupUndoNotice.CONFLICT -> stringResource(KMR.strings.rated_manga_group_undo_conflict)
        GroupUndoNotice.FAILED -> stringResource(KMR.strings.rated_manga_group_undo_failed)
        else -> stringResource(KMR.strings.rated_manga_group_undo_restored)
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        if (undoResult == null) TextButton(onClick = onUndo, enabled = enabled) { Text(stringResource(MR.strings.action_undo)) }
    }
}

@Composable
internal fun GroupUndoRecoveryNotice(
    result: GroupUndoNotice,
    onRetry: () -> Unit,
    enabled: Boolean = true,
    retryDescription: String? = null,
) {
    val detail = when (result) {
        GroupUndoNotice.PENDING -> KMR.strings.group_undo_recovery_pending
        GroupUndoNotice.RECOVERY_CONFLICT -> KMR.strings.group_undo_recovery_conflict
        GroupUndoNotice.RECOVERY_UNAVAILABLE -> KMR.strings.group_undo_recovery_unavailable
        else -> return
    }
    Column {
        Column(
            Modifier.semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
            },
        ) {
            Text(
                stringResource(KMR.strings.rated_manga_group_undo_restored),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                stringResource(detail),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (result == GroupUndoNotice.PENDING) {
            TextButton(
                onClick = onRetry,
                enabled = enabled,
                modifier = Modifier.semantics { retryDescription?.let { contentDescription = it } },
            ) {
                Text(stringResource(KMR.strings.group_undo_recovery_retry))
            }
        }
    }
}
// KMK <--
