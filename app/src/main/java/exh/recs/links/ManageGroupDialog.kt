package exh.recs.links

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.manga.components.MangaCoverHide
import eu.kanade.tachiyomi.R
import exh.debug.DebugToggles
import exh.util.rememberEvaluationModeEnabled
import kotlinx.coroutines.flow.collectLatest
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import androidx.compose.ui.res.pluralStringResource as androidPluralStringResource
import androidx.compose.ui.res.stringResource as androidStringResource
import tachiyomi.domain.manga.model.MangaCover as DomainMangaCover

internal sealed interface GroupDialog {
    data object Create : GroupDialog
    data class Add(val groupId: String) : GroupDialog
    data class Merge(val group: LinkGroup) : GroupDialog
    data class Move(val member: LinkGroupMember) : GroupDialog
    data class ConfirmUngroup(val group: LinkGroup) : GroupDialog
    data class ConfirmRemove(val member: LinkGroupMember) : GroupDialog
}

/**
 * Whether Move and Merge show their search box. Robolectric cannot settle a real dialog window that holds a text field, so the
 * dialog tests turn it off; the app always shows it.
 */
internal val LocalGroupPickerSearch = androidx.compose.runtime.staticCompositionLocalOf { true }

private val LEADING_ARTICLES = setOf("the", "a", "an")

/**
 * KMK v0.9.0: the first meaningful word of [title], used to pre-fill the Move and Merge search. Leading articles ("The", "A",
 * "An") and punctuation are skipped, so "The Kidnapped Dragons" starts the search at "Kidnapped".
 */
internal fun defaultGroupSearchTerm(title: String?): String {
    // Apostrophes split words too, so "Returner's" and "Returner’s" both start the search at "Returner"
    val words = title.orEmpty().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    return words.firstOrNull { it.lowercase(java.util.Locale.ROOT) !in LEADING_ARTICLES } ?: words.firstOrNull().orEmpty()
}

@Composable
internal fun ManageGroupDialog(
    dialog: GroupDialog,
    model: LinkGroupManagementScreenModel,
    state: LinkGroupManagementScreenModel.State.Success,
    catalogue: CatalogueDirectory,
    contextGroup: LinkGroup?,
    contextName: CatalogueName?,
    onDismiss: () -> Unit,
    onResult: (LinkGroupMutationResult, () -> Unit) -> Unit,
    // KMK v0.9.0: Add a source can also search other sources, for manga that are not in the library
    onSearchOtherSources: (() -> Unit)? = null,
) {
    val sourceId = when (dialog) {
        is GroupDialog.Move -> dialog.member.link.groupId
        is GroupDialog.Merge -> dialog.group.groupId
        else -> contextGroup?.groupId
    }
    // KMK v0.9.0: Move and Merge can be searched, starting from the first word of this title so the likely group is near the top
    val pickerSearch = LocalGroupPickerSearch.current
    var destinationQuery by remember(dialog) {
        mutableStateOf(
            if (!pickerSearch) {
                ""
            } else {
                defaultGroupSearchTerm(
                    when (dialog) {
                        is GroupDialog.Move -> dialog.member.manga?.title ?: dialog.member.link.title
                        is GroupDialog.Merge -> dialog.group.primaryTitle
                        else -> null
                    },
                )
            },
        )
    }
    val destinations = if (dialog is GroupDialog.Merge || dialog is GroupDialog.Move) {
        rememberCatalogueWindow(model, catalogue, term = destinationQuery.trim(), exclude = sourceId)
    } else {
        null
    }
    val candidateRead = if (dialog is GroupDialog.Create || dialog is GroupDialog.Add) {
        catalogueRead(state, dialog) { model.candidates() }
    } else {
        null
    }
    val candidates = (candidateRead as? CatalogueRead.Loaded)?.value.orEmpty()

    @Composable
    fun reference(group: LinkGroup): String {
        val name = requireNotNull(contextName).also { check(it.groupId == group.groupId) }
        return managedGroupReference(catalogueCaption(name), managedPrimaryCue(group))
    }
    var selected by remember(dialog) { mutableStateOf(emptySet<CrossSourceRecordKey>()) }
    var chosenGroupId by remember(dialog) { mutableStateOf<String?>(null) }
    var reviewingAdd by remember(dialog) { mutableStateOf(false) }

    val editionLabels = managedEditionLabels(remember(candidates) { candidates.map { it.managedEdition() } })
    val reviewRead = chosenGroupId?.let { id ->
        catalogueRead(dialog, id) { model.reviewDestination(catalogue, id) }
    }
    val review = (reviewRead as? CatalogueRead.Loaded)?.value
    val target = review?.name
    val selectedManga = remember(candidates, selected) {
        selectedManagedManga(candidates, selected)
    }
    val toggleCandidate: (CrossSourceRecordKey) -> Unit = { key ->
        selected = if (key in selected) selected - key else selected + key
    }
    val hasBack = reviewingAdd || chosenGroupId != null
    val back = {
        chosenGroupId = null
        reviewingAdd = false
    }
    val cancel = stringResource(KMR.strings.link_group_management_cancel)
    val title = when (dialog) {
        is GroupDialog.Create -> stringResource(KMR.strings.link_group_management_create_group)
        is GroupDialog.Add -> androidStringResource(
            when {
                !reviewingAdd -> R.string.manage_group_add_versions
                selectedManga.size == 1 -> R.string.manage_group_add_version_question
                else -> R.string.manage_group_add_versions_question
            },
        )
        is GroupDialog.Move -> androidStringResource(
            if (chosenGroupId == null) R.string.manage_group_move_picker else R.string.manage_group_move_question,
        )
        is GroupDialog.Merge -> androidStringResource(
            if (chosenGroupId == null) R.string.manage_group_merge else R.string.manage_group_merge_question,
        )
        is GroupDialog.ConfirmRemove -> androidStringResource(R.string.manage_group_remove_question)
        is GroupDialog.ConfirmUngroup -> androidStringResource(R.string.manage_group_ungroup_question)
    }

    // Capture the reviewed candidates and destination in the repeat action, even after the dialog closes.
    fun apply() {
        val result: (LinkGroupMutationResult) -> Unit = { onResult(it, ::apply) }
        when (dialog) {
            is GroupDialog.Create -> model.createGroup(selectedManga, result)
            is GroupDialog.Add -> model.addMangaToGroup(dialog.groupId, selectedManga, result)
            is GroupDialog.Move -> review?.let { model.moveMember(dialog.member.link.source, dialog.member.link.url, it, result) }
            is GroupDialog.Merge -> review?.let { model.mergeGroups(dialog.group.groupId, it, result) }
            is GroupDialog.ConfirmRemove -> {
                val link = dialog.member.link
                model.ungroupMember(link.source, link.url, expectedGroupId = link.groupId, onResult = result)
            }
            is GroupDialog.ConfirmUngroup -> model.ungroupGroup(dialog.group.groupId, result)
        }
    }

    AlertDialog(
        onDismissRequest = if (hasBack) back else onDismiss,
        properties = DialogProperties(dismissOnClickOutside = !hasBack),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hasBack) {
                    IconButton(onClick = back) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(MR.strings.action_webview_back),
                        )
                    }
                }
                Text(title, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        },
        text = {
            if (reviewRead != null && target == null) {
                if (reviewRead is CatalogueRead.Loaded) {
                    Text(androidStringResource(R.string.kmk_manage_gone))
                } else {
                    CatalogueReadNotice(reviewRead)
                }
                return@AlertDialog
            }
            if (candidateRead != null && candidateRead !is CatalogueRead.Loaded) {
                CatalogueReadNotice(candidateRead)
                return@AlertDialog
            }
            when (dialog) {
                is GroupDialog.Create -> ManageGroupCandidateList(candidates, editionLabels, selected, model.editionRecovery, toggleCandidate)
                is GroupDialog.Add -> if (reviewingAdd) {
                    if (contextGroup == null) {
                        Text(androidStringResource(R.string.kmk_manage_gone))
                        return@AlertDialog
                    }
                    val label = reference(contextGroup)
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    ) {
                        item { Text(androidStringResource(R.string.manage_group_add_to, label)) }
                        items(selectedManga) { manga ->
                            Text(editionLabels.getValue(CrossSourceRecordKey(manga.source, manga.url)))
                        }
                        item { Text(androidStringResource(R.string.manage_group_sharing)) }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                        ManageGroupCandidateList(candidates, editionLabels, selected, model.editionRecovery, toggleCandidate)
                        // KMK v0.9.0 -->
                        if (onSearchOtherSources != null) {
                            Text(
                                androidStringResource(R.string.manage_group_search_other_sources_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(onClick = onSearchOtherSources, modifier = Modifier.fillMaxWidth()) {
                                Text(androidStringResource(R.string.manage_group_search_other_sources))
                            }
                        }
                        // KMK <--
                    }
                }
                is GroupDialog.Move -> {
                    val source = contextGroup
                    val edition = memberLabel(dialog.member, source)
                    if (target == null) {
                        ManageGroupDestinationList(
                            androidStringResource(R.string.manage_group_move_choose, edition),
                            model.editionRecovery,
                            requireNotNull(destinations),
                            query = destinationQuery,
                            onQueryChange = { destinationQuery = it },
                        ) { chosenGroupId = it.groupId }
                    } else {
                        ManageGroupSummary {
                            if (source == null) {
                                Text(androidStringResource(R.string.kmk_manage_gone))
                                return@ManageGroupSummary
                            }
                            Text(
                                androidStringResource(
                                    R.string.manage_group_move_summary,
                                    edition,
                                    reference(source),
                                    managedGroupReference(catalogueCaption(target), catalogueCue(target, target.preview)),
                                ),
                            )
                            Text(androidStringResource(R.string.manage_group_sharing))
                            MemberDepartureEffect(source, dialog.member)
                        }
                    }
                }
                is GroupDialog.Merge -> if (target == null) {
                    ManageGroupDestinationList(
                        androidStringResource(R.string.manage_group_merge_choose),
                        model.editionRecovery,
                        requireNotNull(destinations),
                        query = destinationQuery,
                        onQueryChange = { destinationQuery = it },
                    ) { chosenGroupId = it.groupId }
                } else {
                    ManageGroupSummary {
                        val from = dialog.group.links.distinctBy { it.source }.size
                        val merged = listOf(dialog.group.groupId, target.groupId)
                        val total = (catalogueRead(merged, model) { model.sourceCount(merged) } as? CatalogueRead.Loaded)?.value
                        Text(androidStringResource(R.string.manage_group_merge_from, reference(dialog.group)))
                        Text(androidStringResource(R.string.manage_group_merge_into, managedGroupReference(catalogueCaption(target), catalogueCue(target, target.preview))))
                        Text(androidPluralStringResource(R.plurals.manage_group_merge_moving, from, from))
                        Text(total?.let { androidPluralStringResource(R.plurals.manage_group_merge_total, it, it) }.orEmpty())
                        Text(androidStringResource(R.string.manage_group_sharing))
                    }
                }
                is GroupDialog.ConfirmRemove -> ManageGroupSummary {
                    val source = contextGroup
                    val edition = memberLabel(dialog.member, source)
                    Text(
                        if (source == null) {
                            androidStringResource(R.string.manage_group_remove_version, edition)
                        } else {
                            androidStringResource(R.string.manage_group_remove_from, edition, reference(source))
                        },
                    )
                    Text(androidStringResource(R.string.manage_group_remove_effect))
                    MemberDepartureEffect(source, dialog.member)
                }
                is GroupDialog.ConfirmUngroup -> ManageGroupSummary {
                    val count = dialog.group.links.size
                    Text(androidPluralStringResource(R.plurals.manage_group_ungroup_count, count, count, reference(dialog.group)))
                    Text(androidStringResource(R.string.manage_group_ungroup_effect))
                }
            }
        },
        confirmButton = {
            val action = when (dialog) {
                is GroupDialog.Create -> stringResource(KMR.strings.link_group_management_create_group)
                is GroupDialog.Add -> androidStringResource(
                    when {
                        !reviewingAdd -> R.string.manage_group_review_selection
                        selectedManga.size == 1 -> R.string.manage_group_add_version
                        else -> R.string.manage_group_add_versions
                    },
                )
                is GroupDialog.Move -> target?.let { androidStringResource(R.string.manage_group_move_version) }
                is GroupDialog.Merge -> target?.let { androidStringResource(R.string.manage_group_merge) }
                is GroupDialog.ConfirmRemove -> androidStringResource(R.string.manage_group_remove)
                is GroupDialog.ConfirmUngroup -> stringResource(KMR.strings.link_group_management_ungroup)
            }
            if (action != null) {
                val destructive = dialog is GroupDialog.ConfirmRemove || dialog is GroupDialog.ConfirmUngroup
                Button(
                    onClick = {
                        if (dialog is GroupDialog.Add && !reviewingAdd) {
                            reviewingAdd = true
                        } else if (model.pendingEdits.value == 0) {
                            apply()
                        }
                    },
                    enabled = when (dialog) {
                        is GroupDialog.Create -> selectedManga.size >= 2
                        is GroupDialog.Add -> selectedManga.isNotEmpty() && (!reviewingAdd || contextGroup != null)
                        is GroupDialog.Move -> contextGroup != null
                        else -> true
                    },
                    colors = if (destructive) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                ) { Text(action) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(cancel) } },
    )
}

internal fun selectedManagedManga(
    candidates: List<LinkGroupCandidate>,
    selected: Set<CrossSourceRecordKey>,
): List<Manga> = candidates.map { it.manga }
    .filter { CrossSourceRecordKey(it.source, it.url) in selected }

@Composable
private fun ManageGroupCandidateList(
    candidates: List<LinkGroupCandidate>,
    labels: Map<CrossSourceRecordKey, String>,
    selected: Set<CrossSourceRecordKey>,
    recovery: GroupEditionRecovery,
    onToggle: (CrossSourceRecordKey) -> Unit,
) {
    if (candidates.isEmpty()) {
        Text(androidStringResource(R.string.manage_group_no_versions))
        return
    }
    val masked = rememberEvaluationModeEnabled() || DebugToggles.HIDE_COVER_IMAGE_ONLY_SHOW_COLOR.enabled
    val list = rememberLazyListState()
    LazyColumn(Modifier.heightIn(max = 320.dp), state = list) {
        items(candidates, key = { "${it.manga.source}|${it.manga.url}" }) { candidate ->
            val key = CrossSourceRecordKey(candidate.manga.source, candidate.manga.url)
            val checked = key in selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .toggleable(value = checked, role = Role.Checkbox) { onToggle(key) }
                    .padding(vertical = MaterialTheme.padding.extraSmall),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked, onCheckedChange = null)
                VisibleEditionThumbnail(
                    list,
                    "${key.source}|${key.url}",
                    candidate.managedEdition(),
                    candidate.manga.asMangaCover(),
                    masked,
                    recovery,
                )
                Text(labels.getValue(key), modifier = Modifier.padding(start = MaterialTheme.padding.small))
            }
        }
    }
}

@Composable
private fun ManageGroupDestinationList(
    instruction: String,
    recovery: GroupEditionRecovery,
    window: CatalogueWindow,
    query: String,
    onQueryChange: (String) -> Unit,
    onChoose: (CatalogueName) -> Unit,
) {
    val destinations = window.groups
    val masked = rememberEvaluationModeEnabled() || DebugToggles.HIDE_COVER_IMAGE_ONLY_SHOW_COLOR.enabled
    val list = rememberLazyListState()
    val showSearch = LocalGroupPickerSearch.current
    LazyColumn(Modifier.heightIn(max = 320.dp), state = list) {
        item { Text(instruction, modifier = Modifier.padding(bottom = MaterialTheme.padding.small)) }
        if (showSearch) {
            item(key = "search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    label = { Text(androidStringResource(R.string.kmk_manage_search)) },
                    singleLine = true,
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Outlined.Close, contentDescription = stringResource(MR.strings.action_reset))
                            }
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth().padding(bottom = MaterialTheme.padding.small),
                )
            }
        }
        if (destinations.isEmpty() && !window.hasMore) {
            item {
                Text(
                    if (query.isBlank()) {
                        androidStringResource(R.string.manage_group_no_destinations)
                    } else {
                        stringResource(KMR.strings.manage_group_no_search_match, query.trim())
                    },
                )
            }
        }
        items(destinations, key = { it.groupId }) { group ->
            val preview = group.preview
            val caption = catalogueCaption(group)
            Row(
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .clickable(role = Role.Button) { onChoose(group) }
                    .padding(vertical = MaterialTheme.padding.extraSmall),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                VisibleEditionThumbnail(
                    list,
                    group.groupId,
                    group.primary,
                    preview.cover,
                    masked,
                    recovery,
                    fallbacks = preview.fallbackCovers,
                    coverSources = preview.coverSources,
                )
                Column(Modifier.weight(1f)) {
                    Text(managedGroupLabel(caption))
                    Text(
                        catalogueSubtitle(group, preview),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (window.hasMore) item { CatalogueNextPage(window) }
    }
}

@Composable
internal fun VisibleEditionThumbnail(
    list: LazyListState,
    rowKey: String,
    edition: ManagedEdition,
    savedCover: DomainMangaCover?,
    masked: Boolean,
    recovery: GroupEditionRecovery,
    hydrate: Boolean = true,
    fallbacks: List<DomainMangaCover> = emptyList(),
    modifier: Modifier = Modifier.size(width = 32.dp, height = 46.dp),
    coverSources: List<CrossSourceRecordKey>? = null,
) {
    val candidates = remember(savedCover, fallbacks, coverSources) {
        // An exact edition can have uploaded artwork even when its thumbnail URL is empty.
        val primary = savedCover?.takeUnless { coverSources != null && it.url.isNullOrBlank() }
        (listOfNotNull(primary) + fallbacks)
            .filter { it == primary || !it.url.isNullOrBlank() }
            .distinctBy { it.mangaId }
    }
    var attempt by remember(candidates) { mutableStateOf(0) }
    val current = candidates.getOrNull(attempt)
    val recoveryKeys = coverSources ?: listOf(edition.key)
    var recovered by remember(recoveryKeys, candidates) { mutableStateOf<DomainMangaCover?>(null) }
    var nextRecovery by remember(recoveryKeys, candidates) { mutableStateOf(0) }
    LaunchedEffect(list, rowKey, masked, hydrate, recoveryKeys, candidates, current, recovered) {
        if (!hydrate || masked || current != null || recovered != null) return@LaunchedEffect
        // Looking a cover up can ask the source, so only rows on screen do it. Rows kept ready off screen wait here.
        snapshotFlow { list.layoutInfo.visibleItemsInfo.any { it.key == rowKey } }.collectLatest { visible ->
            if (!visible) return@collectLatest
            for (index in nextRecovery until recoveryKeys.size) {
                val key = recoveryKeys[index]
                val cover = recovery.hydrateCover(key, edition.title.takeIf { key == edition.key }, masked = masked)?.asMangaCover()
                if (cover != null && !cover.url.isNullOrBlank() && candidates.none { it.mangaId == cover.mangaId && it.url == cover.url }) {
                    nextRecovery = index + 1
                    recovered = cover
                    break
                }
            }
        }
    }
    val cover = current ?: recovered
    ManageGroupThumbnail(
        // A known cover is drawn as soon as its row is built, so it does not pop in after the row has arrived.
        masked,
        onCoverError = {
            if (current != null && candidates.getOrNull(attempt) == current) attempt++
            if (recovered == cover) recovered = null
        },
        modifier = modifier,
        allowNetwork = masked || cover == null || recovery.sourceAvailable(cover.sourceId),
    ) { cover }
}

@Composable
internal fun ManageGroupThumbnail(
    masked: Boolean,
    onCoverError: (() -> Unit)? = null,
    modifier: Modifier = Modifier.size(width = 32.dp, height = 46.dp),
    allowNetwork: Boolean = true,
    cover: () -> DomainMangaCover?,
) {
    val size = modifier
    val image = if (masked) null else cover()
    if (image == null) {
        MangaCoverHide.Book(modifier = size.clearAndSetSemantics { testTag = "manage-group-neutral-cover" })
    } else {
        val context = LocalContext.current
        val model = remember(context, image, allowNetwork) {
            if (allowNetwork) {
                image
            } else {
                ImageRequest.Builder(context)
                    .data(image)
                    .networkCachePolicy(CachePolicy.DISABLED)
                    .build()
            }
        }
        MangaCover.Book(data = model, modifier = size, onCoverError = onCoverError)
    }
}

@Composable
private fun ManageGroupSummary(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
    ) {
        content()
    }
}

@Composable
private fun memberLabel(member: LinkGroupMember, group: LinkGroup?): String {
    if (group != null) return managedGroupMemberLabel(member, group)
    val edition = member.managedEdition()
    return managedEditionLabels(listOf(edition)).getValue(edition.key)
}

@Composable
private fun MemberDepartureEffect(source: LinkGroup?, member: LinkGroupMember) {
    val message = when {
        source?.links?.size == 1 -> R.string.manage_group_closes
        source?.primary?.link == member.link -> R.string.manage_group_primary_changes
        else -> return
    }
    Text(androidStringResource(message))
}
