package exh.recs.matching

// KMK -->
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastFilter
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.browse.components.GlobalSearchCardRow
import eu.kanade.presentation.browse.components.GlobalSearchErrorResultItem
import eu.kanade.presentation.browse.components.GlobalSearchLoadingResultItem
import eu.kanade.presentation.browse.components.GlobalSearchResultItem
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.formattedMessage
import exh.recs.links.GroupAddedNotice
import exh.recs.links.GroupJoinResult
import exh.recs.links.GroupUndoNotice
import exh.recs.links.LinkGroup
import exh.recs.links.LinkGroupDestinationList
import exh.recs.links.LinkGroupManagementScreenModel
import exh.recs.links.LinkGroupMutationResult
import exh.recs.links.LinkGroupSharing
import exh.recs.links.ManageGroupThumbnail
import exh.recs.links.toGroupUndoNotice
import exh.recs.settings.RecommendationDiagnosticsSettingsScreen
import exh.util.EvaluationModeFormatter
import exh.util.rememberEvaluationModeEnabled
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import java.util.Locale

// v0.7.1: constructor stores only serializable primitives to prevent BadParcelableException
class CrossExtensionMatchScreen(
    private val originMangaId: Long,
    private val modeKey: String,
    private val ratingValue: Int? = null,
    private val localStatus: Int? = null,
) : Screen() {

    companion object {
        fun fromMode(originMangaId: Long, mode: CrossExtensionMatchMode): CrossExtensionMatchScreen {
            val args = CrossExtensionMatchRouteMode.fromMode(mode)
            return CrossExtensionMatchScreen(originMangaId, args.modeKey, args.ratingValue, args.localStatus)
        }
    }

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        MatchContent(onBack = { navigator.pop() }, onComplete = { navigator.pop() })
    }

    @Composable
    internal fun MatchContent(
        onBack: () -> Unit,
        onComplete: () -> Unit,
        forComparison: Boolean = false,
        initialSearchHits: List<Long> = emptyList(),
        modelTag: String? = null,
        modelOwner: cafe.adriel.voyager.core.screen.Screen = this,
    ) {
        val navigator = LocalNavigator.currentOrThrow
        val mode = remember(modeKey, ratingValue, localStatus) {
            CrossExtensionMatchRouteMode.toMode(modeKey, ratingValue, localStatus)
        }

        if (mode == null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(KMR.strings.rec_match_mode_invalid))
            }
            return
        }

        val screenModel = modelOwner.rememberScreenModel(tag = modelTag) {
            CrossExtensionMatchScreenModel(
                originMangaId,
                mode,
                showAutomaticSummary = true,
                initialSearchHits = initialSearchHits,
                preserveTrackedStatus = forComparison,
            )
        }
        val state by screenModel.state.collectAsState()
        val complete = {
            screenModel.dismissAutomaticSummary()
            onComplete()
        }
        state.automaticSummary?.let { summary ->
            val lines = AutomaticTrackSummaryText.lines(LocalContext.current, summary)
            AlertDialog(
                onDismissRequest = complete,
                title = { Text(androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.kmk_bulk_tracking_results)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                        lines.forEach { Text(it) }
                    }
                },
                confirmButton = {
                    TextButton(onClick = complete) { Text(stringResource(KMR.strings.link_group_management_done)) }
                },
            )
        }
        val rating = (mode as? CrossExtensionMatchMode.Rating)?.rating
        var manualGroupTargets by remember { mutableStateOf<List<Manga>?>(null) }
        manualGroupTargets?.let { targets ->
            val manager = rememberScreenModel(tag = "match_manual_grouping") { LinkGroupManagementScreenModel() }
            ManualMatchGroupingDialog(
                manager = manager,
                targets = targets,
                sourceName = screenModel::manualGroupingSourceName,
                onGroupingChanged = screenModel::manualGroupingChanged,
                onDismiss = { manualGroupTargets = null },
            )
        }

        val screenTitle = when (mode) {
            // KMK --> v0.7.0: Favorite title
            CrossExtensionMatchMode.Favorite -> stringResource(KMR.strings.rec_match_title_favorite)
            CrossExtensionMatchMode.Group -> stringResource(KMR.strings.rec_match_title_group)
            is CrossExtensionMatchMode.LocalTracking -> stringResource(KMR.strings.local_tracking_other_versions)
            // KMK <--
            is CrossExtensionMatchMode.Rating -> when (rating) {
                MangaRating.LOVE -> stringResource(KMR.strings.rec_match_title_love)
                MangaRating.LIKE -> stringResource(KMR.strings.rec_match_title_like)
                MangaRating.DISLIKE -> stringResource(KMR.strings.rec_match_title_dislike)
                // KMK v0.8.21-fix3: R1 correction -- Not Interested is Rating(NOT_INTERESTED) now,
                // reached through this branch like every other value, not a separate MarkSeen mode.
                MangaRating.NOT_INTERESTED -> stringResource(KMR.strings.rec_match_title_seen)
                null -> stringResource(KMR.strings.rec_match_title_love)
            }
        }

        val confirmLabel = when {
            forComparison && state.isApplying -> stringResource(KMR.strings.rec_match_applying)
            forComparison -> androidx.compose.ui.res.stringResource(eu.kanade.tachiyomi.R.string.kmk_group_and_compare)
            // KMK --> v0.7.0: Favorite confirm label
            state.isApplying && mode == CrossExtensionMatchMode.Favorite -> stringResource(KMR.strings.rec_match_applying_favorite)
            mode == CrossExtensionMatchMode.Favorite -> pluralStringResource(KMR.plurals.rec_match_apply_favorite, count = state.selectedKeys.size, state.selectedKeys.size)
            mode is CrossExtensionMatchMode.LocalTracking -> pluralStringResource(KMR.plurals.local_tracking_apply_other_versions, count = state.selectedKeys.size, state.selectedKeys.size)
            // KMK <--
            state.isApplying -> stringResource(KMR.strings.rec_match_applying)
            mode == CrossExtensionMatchMode.Group -> stringResource(KMR.strings.rec_match_apply_group)
            else -> when (rating) {
                MangaRating.LOVE -> pluralStringResource(KMR.plurals.rec_match_apply_love, count = state.selectedKeys.size, state.selectedKeys.size)
                MangaRating.LIKE -> pluralStringResource(KMR.plurals.rec_match_apply_like, count = state.selectedKeys.size, state.selectedKeys.size)
                MangaRating.DISLIKE -> pluralStringResource(KMR.plurals.rec_match_apply_dislike, count = state.selectedKeys.size, state.selectedKeys.size)
                MangaRating.NOT_INTERESTED -> pluralStringResource(KMR.plurals.rec_match_apply_seen, count = state.selectedKeys.size, state.selectedKeys.size)
                null -> pluralStringResource(KMR.plurals.rec_match_apply_love, count = state.selectedKeys.size, state.selectedKeys.size)
            }
        }

        val selectionSubtitle = stringResource(
            KMR.strings.rec_match_selection_count,
            state.selectedKeys.size,
            state.totalCandidates,
        )

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = screenTitle,
                    subtitle = selectionSubtitle,
                    navigateUp = onBack,
                    actions = {
                        AppBarActions(
                            persistentListOf(
                                AppBar.Action(
                                    title = stringResource(KMR.strings.best_version_settings_action),
                                    icon = Icons.Outlined.Settings,
                                    onClick = {
                                        navigator.push(
                                            RecommendationDiagnosticsSettingsScreen(
                                                anchor = "same_manga_preselect",
                                            ),
                                        )
                                    },
                                ),
                            ),
                        )
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(MaterialTheme.padding.medium),
                ) {
                    if (mode is CrossExtensionMatchMode.LocalTracking) {
                        val groupRatingLabel = when {
                            !state.isGroupRatingLoaded -> stringResource(KMR.strings.local_tracking_group_rating_loading)
                            state.groupRating == null -> stringResource(KMR.strings.local_tracking_group_rating_not_rated)
                            else -> stringResource(
                                when (state.groupRating) {
                                    MangaRating.LOVE -> KMR.strings.rated_manga_rating_love
                                    MangaRating.LIKE -> KMR.strings.rated_manga_rating_like
                                    MangaRating.DISLIKE -> KMR.strings.rated_manga_rating_dislike
                                    MangaRating.NOT_INTERESTED -> KMR.strings.rated_manga_rating_not_interested
                                    null -> KMR.strings.local_tracking_group_rating_not_rated
                                },
                            )
                        }
                        ConfirmedGroupRatingControl(
                            loading = !state.isGroupRatingLoaded,
                            updating = state.isGroupRatingUpdating,
                            buttonLabel = stringResource(KMR.strings.local_tracking_group_rating_button, groupRatingLabel),
                            notRatedLabel = stringResource(KMR.strings.local_tracking_group_rating_not_rated),
                            ratingOptions = listOf(
                                MangaRating.LOVE to stringResource(KMR.strings.rated_manga_rating_love),
                                MangaRating.LIKE to stringResource(KMR.strings.rated_manga_rating_like),
                                MangaRating.DISLIKE to stringResource(KMR.strings.rated_manga_rating_dislike),
                                MangaRating.NOT_INTERESTED to stringResource(KMR.strings.rated_manga_rating_not_interested),
                            ),
                            onSetRating = screenModel::setGroupRating,
                        )
                        if (state.groupRatingUpdateFailed) {
                            Text(
                                text = stringResource(KMR.strings.local_tracking_group_rating_failed),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(bottom = MaterialTheme.padding.small),
                            )
                        }
                    }
                    state.groupFeedback?.let { message ->
                        Text(
                            text = stringResource(
                                when (message) {
                                    MatchGroupFeedback.MERGE_REQUIRED -> KMR.strings.rec_match_merge_required
                                    MatchGroupFeedback.REVIEW_REQUIRED -> KMR.strings.rec_match_legacy_review
                                    MatchGroupFeedback.KEPT_APART -> KMR.strings.rec_match_group_kept_apart
                                    MatchGroupFeedback.REJECTED -> KMR.strings.rec_match_group_conflict
                                    MatchGroupFeedback.STALE -> KMR.strings.rec_match_group_changed
                                    MatchGroupFeedback.PARTIAL -> KMR.strings.rec_match_group_partial
                                    MatchGroupFeedback.SETUP_INCOMPLETE -> KMR.strings.track_locally_setup_incomplete
                                },
                            ),
                            color = if (state.canRetryGroupSetup) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(bottom = MaterialTheme.padding.small),
                        )
                        if (state.canRetryGroupSetup) {
                            TextButton(
                                onClick = { screenModel.retryGroupSetup(complete) },
                                enabled = !state.isApplying,
                            ) {
                                Text(
                                    stringResource(
                                        if (message == MatchGroupFeedback.SETUP_INCOMPLETE) {
                                            KMR.strings.track_locally_retry_setup
                                        } else {
                                            MR.strings.action_retry
                                        },
                                    ),
                                )
                            }
                        }
                        if (state.needsGroupReview) {
                            val groupId = state.reviewGroupId.takeIf { message == MatchGroupFeedback.REVIEW_REQUIRED }
                            TextButton(
                                onClick = { navigator.push(exh.recs.links.LinkGroupManagementScreen(focusedGroupId = groupId)) },
                                enabled = !state.isApplying,
                            ) {
                                Text(
                                    stringResource(
                                        if (groupId == null) KMR.strings.rec_match_review_groups else KMR.strings.rec_match_review_group,
                                    ),
                                )
                            }
                        }
                    }
                    state.identityFeedback?.let { feedback ->
                        Text(
                            text = stringResource(
                                when (feedback) {
                                    CrossSourceIdentityMutationResult.APPLIED -> KMR.strings.identity_review_applied
                                    CrossSourceIdentityMutationResult.UNCHANGED -> KMR.strings.identity_review_unchanged
                                    CrossSourceIdentityMutationResult.CONFLICT -> KMR.strings.identity_review_conflict
                                    CrossSourceIdentityMutationResult.FAILED -> KMR.strings.identity_review_failed
                                },
                            ),
                            color = if (feedback == CrossSourceIdentityMutationResult.FAILED || feedback == CrossSourceIdentityMutationResult.CONFLICT) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(bottom = MaterialTheme.padding.small),
                        )
                    }
                    if (state.originLoaded && !state.needsGroupReview &&
                        (mode is CrossExtensionMatchMode.LocalTracking || mode == CrossExtensionMatchMode.Group)
                    ) {
                        TextButton(
                            onClick = {
                                manualGroupTargets = screenModel.manualGroupingTargets().takeIf { it.isNotEmpty() }
                            },
                            enabled = !state.isApplying,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val action = when {
                                state.selectedKeys.isNotEmpty() -> KMR.strings.rec_match_group_selected
                                state.manualOriginGrouped -> KMR.strings.rec_match_manage_group
                                else -> KMR.strings.rec_match_group_manga
                            }
                            Text(stringResource(action))
                        }
                    }
                    if (mode != CrossExtensionMatchMode.Favorite && state.selectedKeys.isNotEmpty() &&
                        !state.canRetryGroupSetup && !state.needsGroupReview
                    ) {
                        Text(
                            text = stringResource(KMR.strings.rec_match_apply_group_explanation),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Button(
                        onClick = { screenModel.applyRating(complete) },
                        enabled = !state.isApplying &&
                            state.selectedKeys.isNotEmpty() && !state.canRetryGroupSetup,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(confirmLabel)
                    }
                }
            },
        ) { contentPadding ->
            CrossExtensionMatchContent(
                state = state,
                onJoin = { group -> screenModel.joinExistingGroup(group, complete.takeIf { forComparison }) },
                modifier = Modifier.padding(contentPadding),
                search = {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = screenModel::updateSearchQuery,
                        label = { Text(stringResource(KMR.strings.rec_match_search_hint)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { screenModel.searchCurrentQuery() }),
                        trailingIcon = {
                            IconButton(onClick = screenModel::searchCurrentQuery) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = stringResource(KMR.strings.rec_match_search_action),
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MaterialTheme.padding.medium),
                    )
                    if (state.progress < state.total) {
                        LinearProgressIndicator(
                            progress = { state.progress.toFloat() / state.total },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
            ) {
                val allManga = state.items.values
                    .filterIsInstance<MatchItemResult.Success>()
                    .flatMap { it.result }
                val selectedMangaList = allManga.fastFilter {
                    MangaIdentityKey(it.source, it.url) in state.selectedKeys
                }
                items(
                    items = state.items.entries.toList(),
                    key = { (source, _) -> source.id },
                ) { (source, result) ->
                    GlobalSearchResultItem(
                        // KMK -->
                        title = if (rememberEvaluationModeEnabled()) {
                            EvaluationModeFormatter.sourceLabel(source.id)
                        } else {
                            source.name
                        },
                        // KMK <--
                        subtitle = source.lang.uppercase(Locale.ROOT),
                        onClick = { screenModel.searchSource(source) },
                    ) {
                        when (result) {
                            MatchItemResult.Loading -> GlobalSearchLoadingResultItem()
                            // KMK v0.8.12: routed through the shared formattedMessage
                            // classifier (same one For You rows use) instead of a raw
                            // localizedMessage/javaClass.simpleName fallback, which leaked
                            // developer-facing wrapper class names (e.g.
                            // "RecoverableSourceRuntimeException: ...") into this row.
                            is MatchItemResult.Error -> GlobalSearchErrorResultItem(
                                message = with(LocalContext.current) {
                                    result.throwable.formattedMessage
                                },
                            )
                            is MatchItemResult.Success -> GlobalSearchCardRow(
                                titles = result.result,
                                getManga = screenModel::getManga,
                                onClick = { manga ->
                                    screenModel.toggleSelection(MangaIdentityKey(manga.source, manga.url))
                                },
                                onLongClick = { manga ->
                                    screenModel.toggleSelection(MangaIdentityKey(manga.source, manga.url))
                                },
                                selection = selectedMangaList,
                                isSelected = { manga ->
                                    MangaIdentityKey(manga.source, manga.url) in state.selectedKeys
                                },
                                // Matching/version discovery is not a library surface. A
                                // previously favorited candidate must not make this search
                                // card look like an alternate-source marker.
                                showLibraryState = false,
                            )
                        }
                    }
                }
            }
        }
    }
}
// KMK <--

@Composable
internal fun CrossExtensionMatchContent(
    state: CrossExtensionMatchScreenModel.State,
    onJoin: (CrossExtensionMatchScreenModel.ExistingGroup) -> Unit,
    modifier: Modifier = Modifier,
    search: @Composable () -> Unit,
    sourceResults: LazyListScope.() -> Unit,
) {
    val hasSearchSources = state.total > 0
    val showExistingGroups = !state.manualOriginGrouped &&
        (state.existingGroups.isNotEmpty() || state.joinedGroupLabel != null)
    if (!hasSearchSources && !showExistingGroups) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            if (state.originLoaded) {
                Text(stringResource(KMR.strings.rec_settings_summary_source_priority_none))
            } else {
                CircularProgressIndicator()
            }
        }
        return
    }

    LazyColumn(modifier = modifier) {
        if (hasSearchSources) {
            // Anchor the initial viewport above suggestions that can arrive after the source rows.
            stickyHeader(key = "match_search") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    search()
                }
            }
        }
        if (showExistingGroups) {
            item(key = "existing_groups") {
                ExistingGroupsSection(
                    groups = state.existingGroups,
                    joinedLabel = state.joinedGroupLabel,
                    hasSearchSources = hasSearchSources,
                    enabled = !state.isApplying && !state.canRetryGroupSetup,
                    onJoin = onJoin,
                )
            }
        }
        if (hasSearchSources) sourceResults()
    }
}

@Composable
private fun ManualMatchGroupingDialog(
    manager: LinkGroupManagementScreenModel,
    targets: List<Manga>,
    sourceName: (Manga) -> String,
    onGroupingChanged: (Manga, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val state by manager.state.collectAsState()
    var title by remember(targets) { mutableStateOf(targets.singleOrNull()) }
    var destination by remember(title) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<ManualMatchGroupError?>(null) }
    var saved by remember { mutableStateOf<ManualMatchGroupEdit?>(null) }
    val loaded = state as? LinkGroupManagementScreenModel.State.Success
    val owner = title
    val currentGroup = remember(loaded, owner) {
        loaded?.allGroups?.firstOrNull { group ->
            owner != null && group.links.any { it.source == owner.source && it.url == owner.url }
        }
    }
    val available = remember(loaded, currentGroup) {
        loaded?.allGroups.orEmpty().filter { it.groupId != currentGroup?.groupId }
    }
    val chosen = available.firstOrNull { it.groupId == destination }
    val edit = saved
    val move = currentGroup != null
    val evaluation = rememberEvaluationModeEnabled()

    fun targetLabel(target: Manga): String {
        val label = if (evaluation) EvaluationModeFormatter.sourceLabel(target.source) else sourceName(target)
        return listOf(target.title, label).filter { it.isNotBlank() }.joinToString(" · ")
    }

    fun handle(result: LinkGroupMutationResult, target: Manga, group: LinkGroup) {
        busy = false
        val undoId = result.undoEntryId
        val setup = result.memberSetup
        if (result.succeeded && undoId != null && setup != null) {
            saved = ManualMatchGroupEdit(
                target = target,
                wasGrouped = move,
                groupLabel = group.primaryTitle,
                undoId = undoId,
                setup = setup,
                sharingIncomplete = result.sharing == LinkGroupSharing.INCOMPLETE && !result.stale,
                membershipChanged = result.stale,
            )
            onGroupingChanged(target, true)
        } else {
            error = when {
                result.stale -> {
                    destination = null
                    ManualMatchGroupError.STALE
                }
                result.conflicts.isNotEmpty() -> ManualMatchGroupError.DENIED
                else -> ManualMatchGroupError.FAILED
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(KMR.strings.link_group_management_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                when {
                    edit != null -> GroupAddedNotice(
                        groupLabel = edit.groupLabel,
                        undoResult = edit.undoNotice,
                        enabled = !busy,
                        onUndo = {
                            if (!busy) {
                                busy = true
                                manager.undo(edit.undoId) { outcome ->
                                    val notice = outcome.result.toGroupUndoNotice(edit.undoNotice == GroupUndoNotice.PENDING)
                                    saved = edit.copy(undoNotice = notice, sharingIncomplete = false)
                                    error = null
                                    if (notice.membershipRestored) onGroupingChanged(edit.target, edit.wasGrouped)
                                    busy = false
                                }
                            }
                        },
                        setupIncomplete = edit.sharingIncomplete,
                        membershipChanged = edit.membershipChanged,
                        onRetrySetup = {
                            if (!busy) {
                                busy = true
                                manager.retryMemberSetup(edit.setup) { result ->
                                    saved = edit.copy(
                                        sharingIncomplete = !result.stale && (!result.succeeded || result.sharing == LinkGroupSharing.INCOMPLETE),
                                        membershipChanged = result.stale,
                                    )
                                    busy = false
                                }
                            }
                        },
                    )
                    loaded == null && state is LinkGroupManagementScreenModel.State.Error -> {
                        Text(stringResource(KMR.strings.link_group_management_error))
                        TextButton(onClick = manager::reload) { Text(stringResource(MR.strings.action_retry)) }
                    }
                    loaded == null -> CircularProgressIndicator()
                    owner == null -> {
                        LazyColumn(Modifier.heightIn(max = 320.dp)) {
                            items(targets, key = { "${it.source}:${it.url}" }) { target ->
                                TextButton(onClick = { title = target }, modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        ManageGroupThumbnail(masked = evaluation) { target.asMangaCover() }
                                        Text(targetLabel(target), modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ManageGroupThumbnail(masked = evaluation) { owner.asMangaCover() }
                            Text(targetLabel(owner), modifier = Modifier.weight(1f))
                        }
                        if (available.isEmpty()) {
                            Text(
                                stringResource(
                                    if (move) KMR.strings.link_group_management_no_other_destinations else KMR.strings.link_group_management_empty,
                                ),
                            )
                        } else {
                            LinkGroupDestinationList(
                                destinations = available,
                                chosen = destination,
                                editionLabel = { member ->
                                    if (evaluation) EvaluationModeFormatter.sourceLabel(member.link.source) else member.sourceName
                                },
                            ) { if (!busy) destination = it }
                        }
                    }
                }
                error?.let {
                    Text(
                        stringResource(
                            when (it) {
                                ManualMatchGroupError.DENIED -> KMR.strings.rec_match_group_conflict
                                ManualMatchGroupError.STALE -> KMR.strings.rec_match_group_changed
                                ManualMatchGroupError.FAILED -> KMR.strings.link_group_management_operation_failed
                            },
                        ),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            if (edit == null && owner != null) {
                TextButton(
                    enabled = !busy && chosen != null,
                    onClick = {
                        val group = chosen ?: return@TextButton
                        if (busy) return@TextButton
                        busy = true
                        error = null
                        manager.placeManualMember(owner, currentGroup, group) { handle(it, owner, group) }
                    },
                ) {
                    Text(
                        stringResource(
                            if (move) KMR.strings.link_group_management_move_member else KMR.strings.group_picker_add,
                        ),
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(stringResource(if (edit != null) MR.strings.action_close else MR.strings.action_cancel))
            }
        },
    )
}

private enum class ManualMatchGroupError { DENIED, STALE, FAILED }

private data class ManualMatchGroupEdit(
    val target: Manga,
    val wasGrouped: Boolean,
    val groupLabel: String,
    val undoId: String,
    val setup: GroupJoinResult.Saved,
    val sharingIncomplete: Boolean,
    val membershipChanged: Boolean,
    val undoNotice: GroupUndoNotice? = null,
)

// KMK v0.8.25 -->
@Composable
private fun ExistingGroupsSection(
    groups: List<CrossExtensionMatchScreenModel.ExistingGroup>,
    joinedLabel: String?,
    hasSearchSources: Boolean,
    enabled: Boolean,
    onJoin: (CrossExtensionMatchScreenModel.ExistingGroup) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small)) {
        when {
            joinedLabel != null -> Text(
                text = stringResource(
                    if (hasSearchSources) KMR.strings.rec_match_existing_group_joined else KMR.strings.group_picker_added,
                    joinedLabel,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            else -> {
                Text(
                    text = stringResource(KMR.strings.rec_match_existing_groups_header),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                groups.forEach { group ->
                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = MaterialTheme.padding.extraSmall),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = group.label, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = tachiyomi.presentation.core.i18n.pluralStringResource(
                                    KMR.plurals.link_group_management_source_count,
                                    group.versionCount,
                                    group.versionCount,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        androidx.compose.material3.TextButton(onClick = { onJoin(group) }, enabled = enabled) {
                            Text(stringResource(KMR.strings.rec_match_existing_group_add))
                        }
                    }
                }
            }
        }
    }
}
// KMK <--
