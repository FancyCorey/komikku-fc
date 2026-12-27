package exh.recs.links

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.source.AndroidSourceManager
import eu.kanade.tachiyomi.ui.manga.track.StartLocalTracking
import exh.recs.links.SameNameGroupPlanner.SameNameSet
import exh.recs.matching.ConfirmedGroupJoinSynchronizer
import exh.recs.matching.GroupJoinConfirmations
import exh.util.GroupJournalActionType
import exh.util.GroupJournalEntry
import exh.util.GroupLinkSnapshot
import exh.util.GroupPrimarySnapshot
import exh.util.GroupUndoJournal
import exh.util.GroupUndoOutcome
import exh.util.GroupUndoService
import exh.util.RatedLinkKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.RestoreCrossSourceGroupState
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale
import java.util.UUID

@Immutable
data class LinkGroupMember(
    val link: CrossSourceMangaLink,
    val manga: Manga?,
    val sourceName: String,
    val savedChapters: Long = 0,
)

@Immutable
data class LinkGroupCandidate(val manga: Manga, val sourceName: String)

/** A link group is the set of rows sharing one [CrossSourceMangaLink.groupId]. */
@Immutable
data class LinkGroup(
    val groupId: String,
    val links: List<CrossSourceMangaLink>,
    val members: List<LinkGroupMember> = emptyList(),
    val primary: LinkGroupMember? = null,
    val storedPrimary: CrossSourceGroupPrimary? = null,
) {
    val primaryTitle: String
        // KMK v0.8.25: an empty title falls through too, so a group is never shown without a name (seen on the group list and in
        // Move and Merge)
        get() = listOfNotNull(primary?.manga?.title, primary?.link?.title, *links.map { it.title }.toTypedArray())
            .firstOrNull { it.isNotBlank() } ?: groupId
}

internal fun orderedLinkGroup(
    id: String,
    links: List<CrossSourceMangaLink>,
    members: List<LinkGroupMember>,
    stored: CrossSourceGroupPrimary?,
): LinkGroup {
    val primary = stored?.let { row -> members.find { it.link.source == row.source && it.link.url == row.url } } ?: members.firstOrNull()
    val ordered = members.sortedWith(compareBy({ it != primary }, { it.sourceName.lowercase(Locale.ROOT) }, { it.link.url }))
    return LinkGroup(id, links, ordered, primary, stored)
}

data class LinkGroupMutationResult(
    val succeeded: Boolean,
    val undoEntryId: String? = null,
    // KMK v0.8.25: the link and what was shared afterwards are reported separately
    val groupId: String? = null,
    val sharing: LinkGroupSharing = LinkGroupSharing.NOT_NEEDED,
    // pairs the user marked "Not the same manga"; when not empty nothing was linked (or, for sharing, nothing was shared with them)
    val conflicts: List<LinkGroupConflict> = emptyList(),
    val stale: Boolean = false,
    internal val memberSetup: GroupJoinResult.Saved? = null,
    val keptApart: Boolean = false,
    val changedGroups: Map<CrossSourceRecordKey, String> = emptyMap(),
    val trackingStarted: Set<CrossSourceRecordKey> = emptySet(),
    val trackingInherited: Set<CrossSourceRecordKey> = emptySet(),
    val trackingIncomplete: Set<CrossSourceRecordKey> = emptySet(),
)

internal data class NewGroupTrackingEdition(
    val workId: String?,
    val status: LocalTrackedWorkStatus?,
    val excluded: Boolean,
)

internal data class NewGroupTrackingPlan(
    val sharingEnabled: Boolean,
    val editions: Map<CrossSourceRecordKey, NewGroupTrackingEdition>,
) {
    private val sharedStatus = editions.values.filter { it.workId != null }
        .distinctBy { it.workId }.singleOrNull()?.status
    fun inherits(key: CrossSourceRecordKey): LocalTrackedWorkStatus? = editions.getValue(key).let { edition ->
        sharedStatus.takeIf { sharingEnabled && edition.workId == null && !edition.excluded }
    }

    val startable: Set<CrossSourceRecordKey> get() = editions.filter { (key, edition) ->
        edition.workId == null && !edition.excluded && inherits(key) == null
    }.keys
}

private const val MANY_LINKS = 10

internal data class ReviewedDestination(
    val name: CatalogueName,
    val members: Set<CrossSourceRecordKey>,
) {
    val groupId: String get() = name.groupId

    fun matches(links: List<CrossSourceMangaLink>, stored: CrossSourceGroupPrimary?): Boolean {
        val keys = links.map { CrossSourceRecordKey(it.source, it.url) }
        val storedKey = stored?.let { CrossSourceRecordKey(it.source, it.url) }
        val effectivePrimary = storedKey?.takeIf { it in keys } ?: keys.firstOrNull()
        return keys.toSet() == members && effectivePrimary == name.primary.key
    }
}

private data class ManualGroupPlacement(val current: LinkGroup?, val destination: LinkGroup) {
    fun matches(links: List<CrossSourceMangaLink>, primaries: List<CrossSourceGroupPrimary>): Boolean =
        listOfNotNull(current, destination).all { group ->
            links.filter { it.groupId == group.groupId }.toSet() == group.links.toSet() &&
                primaries.singleOrNull { it.groupId == group.groupId } == group.storedPrimary
        }
}

// KMK v0.8.25 -->
enum class LinkGroupSharing { NOT_NEEDED, COMPLETE, INCOMPLETE }

@Immutable
data class LinkGroupConflict(val pair: CrossSourceIdentityPair, val firstTitle: String, val secondTitle: String)

internal data class ManagedConflictContext(val groups: List<LinkGroup>, val sourceNames: Map<Long, String>)
// KMK <--

// KMK --> v0.8.0: optional focusedGroupId scopes visible results to a single group. The model still
// reads all groups so a member can be moved without changing or folding any other membership.
class LinkGroupManagementScreenModel(
    private val focusedGroupId: String? = null,
    private val getCrossSourceMangaLinks: GetCrossSourceMangaLinks = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val getCrossSourceGroupPrimary: GetCrossSourceGroupPrimary = Injekt.get(),
    private val restoreCrossSourceGroupState: RestoreCrossSourceGroupState = Injekt.get(),
    private val groupUndoService: GroupUndoService = GroupUndoService(),
    // KMK v0.8.25: confirms and syncs tracking, rating and tracker entries for titles that join a group
    private val joinSynchronizer: Lazy<ConfirmedGroupJoinSynchronizer> = lazy { ConfirmedGroupJoinSynchronizer() },
    // KMK v0.8.25: "Not the same manga" checks, and taking back the confirmations grouping made when the grouping is undone
    private val groupConfirmations: Lazy<GroupJoinConfirmations> = lazy { GroupJoinConfirmations() },
    // KMK v0.8.25: the same primary-version write the rated lists use
    private val setCrossSourceGroupPrimary: Lazy<tachiyomi.domain.taste.interactor.SetCrossSourceGroupPrimary> = lazy { Injekt.get() },
    private val sourcePreferences: Lazy<eu.kanade.domain.source.service.SourcePreferences> = lazy { Injekt.get() },
    private val trackingLifecycle: Lazy<exh.recs.matching.GroupTrackingLifecycle> = lazy {
        exh.recs.matching.GroupTrackingLifecycle(getCrossSourceMangaLinks, getCrossSourceGroupPrimary, joinSynchronizer)
    },
    private val catalogueMode: Boolean = false,
    private val sameNameMergeRunner: SameNameMergeRunner = SameNameMergeRunner.process,
    private val newGroupTrackingRepository: Lazy<LocalTrackerRepository> = lazy { Injekt.get() },
    private val startLocalTracking: Lazy<StartLocalTracking> = lazy { StartLocalTracking() },
) : StateScreenModel<LinkGroupManagementScreenModel.State>(State.Loading) {
    private val membershipWrites = LinkGroupMembershipWrites(
        getCrossSourceMangaLinks,
        getCrossSourceGroupPrimary,
        restoreCrossSourceGroupState,
        mangaRepository,
        joinSynchronizer,
        groupConfirmations,
        sourcePreferences,
        trackingLifecycle,
    )
    val mergeRun = sameNameMergeRunner.run

    internal fun startSameNameMerge(
        reviewed: List<SameNameSet>,
        allowNameVariants: Boolean = false,
        deferred: List<SameNameSet> = emptyList(),
    ): Boolean {
        val groups = (state.value as? State.Success)?.allGroups ?: return false
        return sameNameMergeRunner.start(reviewed, groups, membershipWrites, allowNameVariants, deferred)
    }

    internal fun mergeReviewedSameNameSet(set: SameNameSet, onResult: (LinkGroupMutationResult) -> Unit) {
        mutate(onResult) {
            val groups = (state.value as? State.Success)?.allGroups ?: return@mutate staleChoice()
            val ids = set.mergeIds
            val reviewed = groups.filter { it.groupId in ids }.associateBy { it.groupId }
            membershipWrites.mergeSameNameSet(set, reviewed, allowNameVariants = true)
        }
    }

    internal val editionRecovery by lazy { GroupEditionRecovery(repository = { mangaRepository }, sources = { sourceManager }) }
    private val reader by lazy {
        ManageGroupCatalogue(mangaRepository, sourceManager, customCoverPath = { id ->
            if (sourceManager is AndroidSourceManager) {
                Injekt.get<CoverCache>().getCustomCoverFile(id).takeIf { it.isFile }?.absolutePath
            } else {
                null
            }
        })
    }

    // KMK <--

    private val mutablePendingEdits = MutableStateFlow(0)
    val pendingEdits = mutablePendingEdits.asStateFlow()

    private var catalogueShown = false

    internal fun onCatalogueShown() {
        if (catalogueShown) reload()
        catalogueShown = true
    }

    private val failoverRevision = (sourceManager as? GroupPrimaryFailoverEvents)?.groupPrimaryFailoverRevision
    private val loadMutex = Mutex()
    private var loadedFailoverRevision: Long? = null

    init {
        screenModelScope.launch {
            val revision = failoverRevision
            if (catalogueMode && sourceManager is AndroidSourceManager) {
                val installedIds = sourceManager.sources.map { sources -> sources.map { it.id }.toSet() }.distinctUntilChanged()
                combine(revision ?: flowOf(0L), installedIds) { _, _ -> Unit }.collect { loadLatest() }
            } else if (revision == null) {
                loadLatest()
            } else {
                revision.collect { if (!savingMany) loadLatest(it) }
            }
        }
    }

    private suspend fun loadLatest(requestedRevision: Long? = null) = loadMutex.withLock {
        if (requestedRevision != null && (loadedFailoverRevision ?: -1) >= requestedRevision) return@withLock
        val revision = failoverRevision?.value
        load()
        loadedFailoverRevision = revision
    }

    private suspend fun load() {
        try {
            if (catalogueMode) {
                mutableState.value = State.Success(emptyList(), emptyList(), emptyList(), reader.directory(focusedGroupId))
                return
            }
            val links = getCrossSourceMangaLinks.awaitAll()
            val primaries = getCrossSourceGroupPrimary.awaitAll().associateBy { it.groupId }
            val names = readManagedSourceNames()
            fun displaySource(id: Long) = (names[id] ?: fallbackSourceName(id)).orEmpty()
            val read = readManyAtOnce(links)
            val members = links.map { link ->
                val manga = try {
                    val ofSource = read[link.source]
                    if (ofSource != null) ofSource[link.url] else mangaRepository.getMangaByUrlAndSourceId(link.url, link.source)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                val sourceName = displaySource(link.source)
                LinkGroupMember(link, manga, sourceName)
            }
            val membersByGroup = members.groupBy { it.link.groupId }
            val allGroups = links
                .groupBy { it.groupId }
                .map { (groupId, groupLinks) ->
                    val groupMembers = membersByGroup[groupId].orEmpty()
                    orderedLinkGroup(groupId, groupLinks, groupMembers, primaries[groupId])
                }
                .sortedBy { it.primaryTitle.lowercase(Locale.ROOT) }
            val favorites = mangaRepository.getFavorites()
            val groupedKeys = links.map { it.source to it.url }.toSet()
            val candidates = favorites
                .filterNot { (it.source to it.url) in groupedKeys }
                .sortedBy { it.title.lowercase(Locale.ROOT) }
                .map { manga -> LinkGroupCandidate(manga, displaySource(manga.source)) }
            val visibleGroups = focusedGroupId?.let { id -> allGroups.filter { it.groupId == id } } ?: allGroups
            mutableState.value = State.Success(visibleGroups, allGroups, candidates, sourceNames = names)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mutableState.value = State.Error(e)
        }
    }

    /** Sources with many linked manga are read in one go. Looking those up one by one took seconds before anything showed. */
    private suspend fun readManyAtOnce(links: List<CrossSourceMangaLink>): Map<Long, Map<String, Manga>> = buildMap {
        for ((source, sourceLinks) in links.groupBy { it.source }) {
            if (sourceLinks.size < MANY_LINKS) continue
            val urls = sourceLinks.mapTo(HashSet()) { it.url }
            try {
                put(source, mangaRepository.getMangaBySourceId(source).filter { it.url in urls }.associateBy { it.url })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // these are then looked up one by one
            }
        }
    }

    internal suspend fun detail(id: String) = reader.detail(id, getCrossSourceMangaLinks, getCrossSourceGroupPrimary)

    internal fun sameNameSets(groups: List<LinkGroup>, names: List<LibraryGroupSuggestionPlanner.GroupNames>): Int =
        countSameNameSets(groups.associate { it.groupId to it.links }, names.associateBy { it.groupId }, sourcePreferences.value)

    // KMK v0.9.0: what the Tidy up card offers, read with this screen's own repositories
    internal suspend fun tidyCounts(): ManageGroupTidyCounts =
        ManageGroupTidyCountsLoader(getCrossSourceMangaLinks, mangaRepository, sourcePreferences.value).load()
    internal suspend fun reviewDestination(directory: CatalogueDirectory, id: String) =
        reader.reviewDestination(directory.inputs, id, getCrossSourceMangaLinks)

    internal suspend fun candidates() = reader.candidates()

    internal suspend fun newGroupMemberships(): Map<CrossSourceRecordKey, String> =
        getCrossSourceMangaLinks.awaitAll().associate { CrossSourceRecordKey(it.source, it.url) to it.groupId }

    internal suspend fun newGroupTrackingPlan(manga: List<Manga>): NewGroupTrackingPlan {
        val repository = newGroupTrackingRepository.value
        return NewGroupTrackingPlan(
            sharingEnabled = sourcePreferences.value.confirmedTrackedVersionLocalTrackingPropagationEnabled().get(),
            editions = manga.associate { edition ->
                val workId = repository.getWorkIdBySourceUrl(edition.source, edition.url)
                edition.key() to NewGroupTrackingEdition(
                    workId,
                    workId?.let { repository.getWork(it)?.status },
                    repository.isLocalTrackingExcluded(edition.source, edition.url),
                )
            },
        )
    }

    internal fun startTrackingForGroup(
        groupId: String,
        manga: List<Manga>,
        status: LocalTrackedWorkStatus,
        onResult: (LinkGroupMutationResult) -> Unit,
    ) = mutate(onResult) {
        val started = startLocalTracking.value.startNewGroupMembers(groupId, manga, status)
        val missing = manga.map { it.key() }.toSet() - started
        LinkGroupMutationResult(started.isNotEmpty(), groupId = groupId, trackingStarted = started, trackingIncomplete = missing)
    }
    internal suspend fun window(directory: CatalogueDirectory, term: String = "", after: CatalogueName? = null, only: String? = null, exclude: String? = null) =
        reader.window(directory.inputs, term, after, only, exclude)

    internal suspend fun searchEntries(directory: CatalogueDirectory) = reader.searchEntries(directory.inputs)

    internal suspend fun orderedWindow(directory: CatalogueDirectory, order: TrackedGroupOrder, after: CatalogueName?) =
        reader.window(directory.inputs, after = after, ordered = order)

    internal suspend fun standalone() = reader.standalone()
    internal suspend fun groupedIds(ids: List<Long>) = reader.groupedIds(ids)

    private suspend fun readManagedSourceNames(): Map<Long, String> = try {
        sourceManager.managedSourceNames(Injekt.get())
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Names are optional metadata. Keep the group actions usable.
        emptyMap()
    }

    internal fun fallbackSourceName(id: Long): String? =
        sourceManager.get(id)?.name?.displaySourceName(id) ?: sourceManager.cachedManagedSourceName(id)

    internal suspend fun conflictGroups(conflicts: List<LinkGroupConflict>): ManagedConflictContext {
        val keys = conflicts.flatMap { listOf(it.pair.left, it.pair.right) }.distinct()
        val names = readManagedSourceNames().withCachedSourceNames(keys.map { it.source }.distinct(), ::fallbackSourceName)
        val owners = keys.mapNotNull { getCrossSourceMangaLinks.awaitBySourceUrl(it.source, it.url)?.groupId }.distinct()
        val groups = owners.mapNotNull { reader.detail(it, getCrossSourceMangaLinks, getCrossSourceGroupPrimary, names) }
        return ManagedConflictContext(groups, names)
    }

    fun reload() {
        mutableState.value = State.Loading
        screenModelScope.launch { loadLatest() }
    }

    /** Adds one currently ungrouped library title to an existing group. */
    fun addMangaToGroup(groupId: String, manga: Manga, onResult: (LinkGroupMutationResult) -> Unit = {}) =
        addMangaToGroup(groupId, listOf(manga), onResult)

    /** Adds every explicitly selected, currently ungrouped title to an existing group atomically. */
    fun addMangaToGroup(groupId: String, manga: List<Manga>, onResult: (LinkGroupMutationResult) -> Unit = {}) =
        addMangaToGroup(groupId, manga, manual = null, onResult = onResult)

    internal fun placeManualMember(
        manga: Manga,
        current: LinkGroup?,
        destination: LinkGroup,
        onResult: (LinkGroupMutationResult) -> Unit,
    ) {
        val placement = ManualGroupPlacement(current, destination)
        if (current == null) {
            addMangaToGroup(destination.groupId, listOf(manga), placement, onResult)
        } else {
            moveMember(manga.source, manga.url, destination.groupId, placement, onResult = onResult)
        }
    }

    private fun addMangaToGroup(
        groupId: String,
        manga: List<Manga>,
        manual: ManualGroupPlacement?,
        onResult: (LinkGroupMutationResult) -> Unit,
    ) {
        mutate(onResult) {
            val links = getCrossSourceMangaLinks.awaitAll()
            if (links.none { it.groupId == groupId }) return@mutate staleChoice()
            val selected = manga.distinctBy { it.source to it.url }
            if (selected.isEmpty()) return@mutate failed()
            if (selected.any { candidate -> links.any { it.source == candidate.source && it.url == candidate.url } }) {
                return@mutate staleChoice()
            }
            val primaries = getCrossSourceGroupPrimary.awaitAll()
            if (manual?.matches(links, primaries) == false) return@mutate staleChoice()
            membershipWrites.conflicts(selected.map { it.key() }, links.filter { it.groupId == groupId }.map { it.key() }, links, selected)
                .takeIf { it.isNotEmpty() }?.let { return@mutate LinkGroupMutationResult(false, groupId = groupId, conflicts = it) }
            val now = System.currentTimeMillis()
            val newLinks = selected.map { candidate ->
                CrossSourceMangaLink(candidate.source, candidate.url, groupId, candidate.title, now, now)
            }
            val entry = membershipWrites.commit(
                actionType = GroupJournalActionType.ADD_MEMBER,
                linkUpserts = newLinks,
                linkDeletes = emptyList(),
                primaryUpserts = emptyList(),
                primaryDeletes = emptyList(),
                linksBefore = links,
                primariesBefore = primaries,
                guardedGroups = setOf(groupId),
            ) ?: return@mutate staleChoice()
            if (manual != null) {
                entry.joinedMember(newLinks.single(), links)
            } else {
                entry.joined(joinSynchronizer, groupId, newLinks.map { link -> link.source to link.url })
            }
        }
    }

    /** Creates a new group from exactly the distinct, currently ungrouped selected manga. */
    fun createGroup(manga: List<Manga>, onResult: (LinkGroupMutationResult) -> Unit = {}) =
        createGroup(manga, null, null, onResult)

    internal fun createReviewedGroup(
        manga: List<Manga>,
        tracking: NewGroupTrackingPlan,
        status: LocalTrackedWorkStatus?,
        onResult: (LinkGroupMutationResult) -> Unit,
    ) = createGroup(manga, tracking, status, onResult)

    private fun createGroup(
        manga: List<Manga>,
        tracking: NewGroupTrackingPlan?,
        status: LocalTrackedWorkStatus?,
        onResult: (LinkGroupMutationResult) -> Unit,
    ) = mutate(onResult) {
        val selected = manga.distinctBy { it.source to it.url }
        if (selected.size < 2) return@mutate failed()
        val keys = selected.map { it.key() }.toSet()
        val links = getCrossSourceMangaLinks.awaitAll()
        val grouped = links.filter { CrossSourceRecordKey(it.source, it.url) in keys }
            .associate { CrossSourceRecordKey(it.source, it.url) to it.groupId }
        if (grouped.isNotEmpty()) return@mutate LinkGroupMutationResult(false, changedGroups = grouped)
        membershipWrites.conflicts(selected.map { it.key() }, emptyList(), links, selected)
            .takeIf { it.isNotEmpty() }?.let { return@mutate LinkGroupMutationResult(false, conflicts = it) }
        val groupId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val writes = selected.map { candidate ->
            CrossSourceMangaLink(candidate.source, candidate.url, groupId, candidate.title, now, now)
        }
        val first = selected.first()
        val entry = membershipWrites.commit(
            actionType = GroupJournalActionType.ADD_MEMBER,
            linkUpserts = writes,
            linkDeletes = emptyList(),
            primaryUpserts = listOf(CrossSourceGroupPrimary(groupId, first.source, first.url, now)),
            primaryDeletes = emptyList(),
            linksBefore = links,
            primariesBefore = getCrossSourceGroupPrimary.awaitAll(),
            canCommitLocked = { tracking == null || newGroupTrackingPlan(selected) == tracking },
        ) ?: return@mutate LinkGroupMutationResult(
            false,
            stale = true,
            changedGroups = newGroupMemberships().filterKeys { it in keys },
        )
        val joined = writes.map { it.source to it.url }
        if (tracking == null) return@mutate entry.joined(joinSynchronizer, groupId, joined)
        suspend fun currentMembership() = getCrossSourceMangaLinks.awaitByGroupId(groupId)
            .mapTo(mutableSetOf()) { CrossSourceRecordKey(it.source, it.url) } == keys
        val previouslyTracked = selected.filter { tracking.editions.getValue(it.key()).workId != null }
        val inheriting = selected.filter { tracking.inherits(it.key()) != null }
        val sharing = try {
            val result = joinSynchronizer.value.join(
                groupId,
                joined,
                entry.id,
                preserveLocalTracking = true,
                replayProgress = false,
                isCurrentLocked = ::currentMembership,
            )
            if (result.sharingComplete && inheriting.isNotEmpty()) {
                if (Injekt.get<eu.kanade.domain.track.interactor.RecordLocalTrackedChapterProgress>()
                        .shareWithNewGroupMembers(previouslyTracked, inheriting, ::currentMembership)
                ) {
                    LinkGroupSharing.COMPLETE
                } else {
                    LinkGroupSharing.INCOMPLETE
                }
            } else {
                result.sharing()
            }
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            LinkGroupSharing.INCOMPLETE
        } catch (_: Exception) {
            LinkGroupSharing.INCOMPLETE
        }
        val toStart = selected.filter { it.key() in tracking.startable }.takeIf { status != null }.orEmpty()
        val started = if (status != null && toStart.isNotEmpty()) {
            try {
                startLocalTracking.value.startNewGroupMembers(groupId, toStart, status)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptySet()
            }
        } else {
            emptySet()
        }
        LinkGroupMutationResult(
            true,
            groupId = groupId,
            sharing = sharing,
            trackingStarted = started,
            trackingInherited = if (sharing == LinkGroupSharing.COMPLETE) inheriting.mapTo(mutableSetOf()) { it.key() } else emptySet(),
            trackingIncomplete = toStart.map { it.key() }.toSet() - started,
        )
    }

    /** Moves exactly one member. Other members of both groups keep their current group IDs. */
    fun moveMember(source: Long, url: String, destinationGroupId: String, onResult: (LinkGroupMutationResult) -> Unit = {}) =
        moveMember(source, url, destinationGroupId, manual = null, onResult = onResult)

    internal fun moveMember(source: Long, url: String, destination: ReviewedDestination, onResult: (LinkGroupMutationResult) -> Unit) =
        moveMember(source, url, destination.groupId, manual = null, reviewed = destination, onResult = onResult)

    private fun moveMember(
        source: Long,
        url: String,
        destinationGroupId: String,
        manual: ManualGroupPlacement?,
        reviewed: ReviewedDestination? = null,
        onResult: (LinkGroupMutationResult) -> Unit,
    ) {
        mutate(onResult) {
            // KMK v0.9.0: the move itself is shared with the bulk tracking page
            when (
                val move = membershipWrites.commitMove(source, url, destinationGroupId, reviewed) { links, primaries ->
                    manual?.matches(links, primaries) != false
                }
            ) {
                is LinkGroupMembershipWrites.Move.Refused -> move.result
                is LinkGroupMembershipWrites.Move.Saved -> if (manual != null) {
                    move.entry.joinedMember(move.moved, move.linksBefore)
                } else {
                    move.entry.joined(joinSynchronizer, destinationGroupId, listOf(source to url))
                }
            }
        }
    }

    /** Removes only the requested member; it never unlinks its former group peers. */
    fun ungroupMember(
        source: Long,
        url: String,
        expectedGroupId: String? = null,
        onResult: (LinkGroupMutationResult) -> Unit = {},
    ) {
        mutate(onResult) { membershipWrites.ungroupMember(source, url, expectedGroupId) }
    }

    /** Explicitly merges the source group into the destination; no other group is read into the write set. */
    fun mergeGroups(sourceGroupId: String, destinationGroupId: String, onResult: (LinkGroupMutationResult) -> Unit = {}) =
        mergeGroups(listOf(sourceGroupId), destinationGroupId, onResult)

    fun mergeGroups(sourceGroupIds: List<String>, destinationGroupId: String, onResult: (LinkGroupMutationResult) -> Unit) =
        mergeGroups(sourceGroupIds, destinationGroupId, reviewed = null, onResult = onResult)

    internal fun mergeGroups(sourceGroupId: String, destination: ReviewedDestination, onResult: (LinkGroupMutationResult) -> Unit) =
        mergeGroups(listOf(sourceGroupId), destination.groupId, reviewed = destination, onResult = onResult)

    private fun mergeGroups(
        sourceGroupIds: List<String>,
        destinationGroupId: String,
        reviewed: ReviewedDestination?,
        onResult: (LinkGroupMutationResult) -> Unit,
    ) {
        mutate(onResult) {
            val links = getCrossSourceMangaLinks.awaitAll()
            val sources = sourceGroupIds.toSet()
            if (sources.isEmpty() || destinationGroupId in sources) return@mutate failed()
            val sourceMembers = links.filter { it.groupId in sources }
            val destinationMembers = links.filter { it.groupId == destinationGroupId }
            if (reviewed != null && !reviewed.matches(destinationMembers, getCrossSourceGroupPrimary.awaitByGroupId(destinationGroupId))) {
                return@mutate staleChoice()
            }
            if (sourceMembers.map { it.groupId }.toSet() != sources || destinationMembers.isEmpty()) return@mutate failed()
            val rejected = membershipWrites.conflicts(sourceMembers.map { it.key() }, destinationMembers.map { it.key() }, links)
            if (rejected.isNotEmpty()) return@mutate LinkGroupMutationResult(false, groupId = destinationGroupId, conflicts = rejected)
            val primaries = getCrossSourceGroupPrimary.awaitAll()
            membershipWrites.saveMerge(sources, destinationGroupId, links, primaries, reviewed)
        }
    }

    /** Ungroups every member only when the user explicitly chooses the group-level action. */
    fun ungroupGroup(groupId: String, onResult: (LinkGroupMutationResult) -> Unit = {}) {
        mutate(onResult) {
            val links = getCrossSourceMangaLinks.awaitAll()
            val members = links.filter { it.groupId == groupId }
            if (members.isEmpty()) return@mutate failed()
            val primaries = getCrossSourceGroupPrimary.awaitAll()
            val hasPrimary = primaries.any { it.groupId == groupId }
            val memberKeys = members.map { it.key() }
            membershipWrites.commit(
                actionType = GroupJournalActionType.UNGROUP,
                linkUpserts = emptyList(),
                linkDeletes = members.map { it.source to it.url },
                primaryUpserts = emptyList(),
                primaryDeletes = if (hasPrimary) listOf(groupId) else emptyList(),
                linksBefore = links,
                primariesBefore = primaries,
                formerPeersByMember = memberKeys.associateWith { memberKeys },
            ).saved()
        }
    }

    /**
     * KMK v0.8.25: the version that gives the group its title and cover here, on the rated lists and in Move and Merge. Can be
     * undone like the other group changes.
     */
    fun setPrimaryVersion(groupId: String, source: Long, url: String, onResult: (LinkGroupMutationResult) -> Unit = {}) {
        mutate(onResult) {
            saveGroupMainSource(
                groupId,
                source,
                url,
                getCrossSourceMangaLinks,
                getCrossSourceGroupPrimary,
                setCrossSourceGroupPrimary.value,
                sourcePreferences.value,
            )
        }
    }

    /** KMK 0.9.6: what the selected groups can use as their main source. Groups that no longer exist are left out. */
    internal suspend fun mainSourceChoices(groupIds: Collection<String>): MainSourceChoices {
        val groups = mainSourceGroups(reader.mainSourceEntries(groupIds), getCrossSourceGroupPrimary.awaitAll())
        val sourceIds = groups.flatMap { group -> group.entries.map { it.key.source } }.distinct()
        val installed = sourceManager.getAll().filterNot { it is tachiyomi.domain.source.model.StubSource }
        return MainSourceChoices(
            groups = groups,
            installed = installed.mapTo(mutableSetOf()) { it.id },
            names = readManagedSourceNames().withCachedSourceNames(sourceIds, ::fallbackSourceName),
            languages = installed.associate { it.id to it.lang },
        )
    }

    internal fun changeMainSources(plan: MainSourcePlan, onResult: (LinkGroupMutationResult) -> Unit = {}) = mutate(onResult) {
        saveGroupMainSources(plan.changes, getCrossSourceGroupPrimary, restoreCrossSourceGroupState) { ids, stored ->
            mainSourceGroups(reader.mainSourceEntries(ids), stored)
        }
    }

    /** How many different sources these groups have together. */
    internal suspend fun sourceCount(groupIds: Collection<String>): Int = reader.sourceCount(groupIds)

    fun undo(entryId: String, onResult: (GroupUndoOutcome) -> Unit = {}) {
        launchEdit(onResult) {
            trackingLifecycle.value.undo(entryId, groupUndoService, groupConfirmations.value) { keys ->
                sourcePreferences.value.suppressAutomaticExactNameJoin(keys)
            }
        }
    }

    /** KMK v0.8.25: the user says the titles in [conflicts] are the same manga after all; [then] repeats the action they asked for. */
    fun confirmSameManga(conflicts: List<LinkGroupConflict>, then: () -> Unit) {
        screenModelScope.launch {
            val ok = try {
                groupConfirmations.value.confirmAsUser(conflicts.map { it.pair })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (ok) then()
        }
    }

    /**
     * Makes every title already in [groupId] one confirmed group and shares the group's rating, tracking, chapter progress and
     * tracker entry with the titles that lack them. For groups made before linking did this.
     */
    fun syncGroup(
        groupId: String,
        preserveLocalTracking: Boolean = false,
        onResult: (LinkGroupMutationResult) -> Unit = {},
    ) {
        mutate(onResult) {
            val links = try {
                getCrossSourceMangaLinks.awaitAll()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            val members = links.filter { it.groupId == groupId }
            val outcome = sync(joinSynchronizer, groupId, members.map { it.source to it.url }, actionId = null, preserveLocalTracking)
            LinkGroupMutationResult(
                succeeded = members.isNotEmpty(),
                groupId = groupId,
                sharing = outcome.sharing(),
                conflicts = outcome?.rejected.orEmpty().map { it.toConflict(links) },
            )
        }
    }

    private suspend fun GroupJournalEntry.joinedMember(
        member: CrossSourceMangaLink,
        linksBefore: List<CrossSourceMangaLink>,
    ): LinkGroupMutationResult {
        val expected = linksBefore.filter { it.groupId == member.groupId }.toSet() + member
        val saved = GroupJoinResult.Saved(member, id, expected)
        val result = resumeMemberSetup(saved)
        // Membership is already committed even if setup could not run.
        return LinkGroupMutationResult(
            succeeded = true,
            undoEntryId = id,
            groupId = member.groupId,
            sharing = result.sharing,
            stale = result.stale,
            memberSetup = saved,
        )
    }

    internal fun retryMemberSetup(saved: GroupJoinResult.Saved, onResult: (LinkGroupMutationResult) -> Unit) {
        mutate(onResult) { resumeMemberSetup(saved) }
    }

    private suspend fun resumeMemberSetup(saved: GroupJoinResult.Saved): LinkGroupMutationResult {
        return try {
            when (
                val outcome = saved.resume(joinSynchronizer) {
                    !GroupUndoJournal.isSuperseded(saved.entryId) &&
                        GroupUndoJournal.snapshot().any { it.id == saved.entryId } &&
                        saved.isCurrentLocked(getCrossSourceMangaLinks, groupConfirmations)
                }
            ) {
                is GroupJoinResult.Added -> LinkGroupMutationResult(
                    succeeded = true,
                    sharing = if (outcome.sharingComplete) LinkGroupSharing.COMPLETE else LinkGroupSharing.INCOMPLETE,
                )
                GroupJoinResult.Unavailable -> staleChoice()
                else -> failed()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed()
        }.let { result ->
            if (result.succeeded) result else result.copy(sharing = LinkGroupSharing.INCOMPLETE)
        }
    }

    private fun mutate(
        onResult: (LinkGroupMutationResult) -> Unit,
        action: suspend () -> LinkGroupMutationResult,
    ) {
        launchEdit(onResult) {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed()
            }
        }
    }

    private var savingMany = false

    /** Runs many edits and reads the groups again once, at the end. Every edit checks the saved groups by itself. */
    internal suspend fun saveMany(edits: suspend () -> Unit) {
        savingMany = true
        try {
            edits()
        } finally {
            savingMany = false
            screenModelScope.launch { loadLatest() }.join()
        }
    }

    private fun <T> launchEdit(onResult: (T) -> Unit, action: suspend () -> T) {
        mutablePendingEdits.update { it + 1 }
        screenModelScope.launch {
            try {
                val result = action()
                if (!savingMany) loadLatest()
                onResult(result)
            } finally {
                mutablePendingEdits.update { it - 1 }
            }
        }
    }

    sealed interface State {
        data object Loading : State
        data class Error(val error: Throwable) : State

        @Immutable
        data class Success(
            val groups: List<LinkGroup>,
            val allGroups: List<LinkGroup>,
            val addCandidates: List<LinkGroupCandidate>,
            val catalogue: CatalogueDirectory? = null,
            val sourceNames: Map<Long, String> = emptyMap(),
        ) : State
    }
}

/** Repository operations shared by screen edits and the process-owned batch. Holds no screen state or navigation. */
internal class LinkGroupMembershipWrites(
    private val getCrossSourceMangaLinks: GetCrossSourceMangaLinks,
    private val getCrossSourceGroupPrimary: GetCrossSourceGroupPrimary,
    private val restoreCrossSourceGroupState: RestoreCrossSourceGroupState,
    private val mangaRepository: MangaRepository,
    private val joinSynchronizer: Lazy<ConfirmedGroupJoinSynchronizer>,
    private val groupConfirmations: Lazy<GroupJoinConfirmations>,
    private val sourcePreferences: Lazy<eu.kanade.domain.source.service.SourcePreferences>,
    private val trackingLifecycle: Lazy<exh.recs.matching.GroupTrackingLifecycle>,
) {
    // KMK v0.9.0: the bulk tracking page changes one member's group with the same writes as the group page
    companion object {
        fun create(): LinkGroupMembershipWrites {
            val links: GetCrossSourceMangaLinks = Injekt.get()
            val primaries: GetCrossSourceGroupPrimary = Injekt.get()
            val sync = lazy { ConfirmedGroupJoinSynchronizer() }
            return LinkGroupMembershipWrites(
                links,
                primaries,
                Injekt.get(),
                Injekt.get(),
                sync,
                lazy { GroupJoinConfirmations() },
                lazy { Injekt.get() },
                lazy { exh.recs.matching.GroupTrackingLifecycle(links, primaries, sync) },
            )
        }
    }

    suspend fun mergeSameNameSet(
        set: SameNameSet,
        reviewed: Map<String, LinkGroup>,
        allowNameVariants: Boolean,
    ): LinkGroupMutationResult {
        val exact = set.sameDisplayTitle
        if (!exact && !allowNameVariants) return staleChoice()
        val sources = set.ticked
        val destination = set.kept.groupId
        val facts = listOf(set.kept) + set.others.filter { it.groupId in sources }
        val ids = facts.map { it.groupId }.toSet()
        val name = LibraryGroupSuggestionPlanner.normalize(set.name)
        if (name.isEmpty() || sources.isEmpty() || destination in sources || sources.any { it in set.blocked } ||
            ids != set.mergeIds || facts.size != ids.size
        ) {
            return staleChoice()
        }

        val groups = facts.map { fact ->
            val group = reviewed[fact.groupId] ?: return staleChoice()
            if (group.primaryTitle != fact.label ||
                (exact && LibraryGroupSuggestionPlanner.normalize(fact.label) != name) ||
                group.links.map { it.key() }.toSet() != fact.members.toSet()
            ) {
                return staleChoice()
            }
            group
        }
        val kept = groups.first()
        val anchors = kept.links.map { it.key() }
        val joining = groups.drop(1).flatMap { group -> group.links.map { it.key() } }
        val links = groups.flatMap { it.links }
        return saveMerge(
            sources,
            destination,
            links,
            groups.mapNotNull { it.storedPrimary },
            keptPrimary = kept.primary?.link?.key(),
        ) {
            // Read user decisions at the write boundary, including between two incoming groups.
            val rejected = conflicts(joining, anchors, links)
            if (rejected.isNotEmpty()) return@saveMerge LinkGroupMutationResult(false, conflicts = rejected)
            val apart = sourcePreferences.value.sameNameGroupsKeptApart().get()
            if (set.isKeptApart(apart)) return@saveMerge LinkGroupMutationResult(false, keptApart = true)
            for (group in groups) {
                val leader = group.primary ?: return@saveMerge staleChoice()
                val manga = mangaRepository.getMangaByUrlAndSourceId(leader.link.url, leader.link.source)
                if (group.copy(primary = leader.copy(manga = manga)).primaryTitle != group.primaryTitle) return@saveMerge staleChoice()
                if (!exact) {
                    // Check the shared name the user saw, including a library or original title on another version.
                    val stillMatches = group.links.any { link ->
                        if (LibraryGroupSuggestionPlanner.normalize(link.title) == name) return@any true
                        val member = if (link == leader.link) manga else mangaRepository.getMangaByUrlAndSourceId(link.url, link.source)
                        listOfNotNull(member?.title, member?.ogTitle).any { LibraryGroupSuggestionPlanner.normalize(it) == name }
                    }
                    if (!stillMatches) return@saveMerge staleChoice()
                }
            }
            null
        }
    }

    suspend fun saveMerge(
        sources: Set<String>,
        destinationGroupId: String,
        links: List<CrossSourceMangaLink>,
        primaries: List<CrossSourceGroupPrimary>,
        reviewed: ReviewedDestination? = null,
        keptPrimary: CrossSourceRecordKey? = null,
        validateLocked: (suspend () -> LinkGroupMutationResult?)? = null,
    ): LinkGroupMutationResult {
        val primaryMap = primaries.associateBy { it.groupId }
        val sourceMembers = links.filter { it.groupId in sources }
        val sourcePrimaries = sources.mapNotNull(primaryMap::get)
        val fallbackPrimary = keptPrimary ?: sourcePrimaries.firstOrNull()?.let { CrossSourceRecordKey(it.source, it.url) }
        val destinationPrimary = primaryMap[destinationGroupId]
        val destinationPrimaryWrites = if (destinationPrimary == null && fallbackPrimary != null) {
            listOf(CrossSourceGroupPrimary(destinationGroupId, fallbackPrimary.source, fallbackPrimary.url, System.currentTimeMillis()))
        } else {
            emptyList()
        }
        var refusal: LinkGroupMutationResult? = null
        val entry = commit(
            actionType = GroupJournalActionType.MERGE,
            linkUpserts = sourceMembers.map { it.copy(groupId = destinationGroupId, updatedAt = System.currentTimeMillis()) },
            linkDeletes = emptyList(),
            primaryUpserts = destinationPrimaryWrites,
            primaryDeletes = sourcePrimaries.map { it.groupId },
            linksBefore = links,
            primariesBefore = primaries,
            guardedGroups = if (reviewed != null || validateLocked != null) sources + destinationGroupId else emptySet(),
            reviewed = reviewed,
            canCommitLocked = {
                refusal = validateLocked?.invoke()
                refusal == null
            },
        )
        if (entry == null) {
            return refusal ?: if (reviewed != null || validateLocked != null) staleChoice() else failed()
        }
        return try {
            entry.joined(joinSynchronizer, destinationGroupId, sourceMembers.map { it.source to it.url })
        } catch (e: CancellationException) {
            if (validateLocked == null) throw e
            // Let the runner publish the committed membership before it propagates its own cancellation.
            LinkGroupMutationResult(true, entry.id, destinationGroupId, LinkGroupSharing.INCOMPLETE)
        }
    }

    /** "Not the same manga" decisions between the titles about to be linked and the group they join. */
    suspend fun conflicts(
        joining: List<CrossSourceRecordKey>,
        existing: List<CrossSourceRecordKey>,
        links: List<CrossSourceMangaLink>,
        extraTitles: List<Manga> = emptyList(),
    ): List<LinkGroupConflict> {
        val pairs = groupConfirmations.value.rejectedAmong(joining, existing)
        return pairs.map { it.toConflict(links, extraTitles) }
    }

    private suspend fun takeBackWhileMembershipLocked(member: CrossSourceRecordKey, formerPeers: List<CrossSourceRecordKey>, actionId: String) =
        guarded { groupConfirmations.value.reverseBetween(member, formerPeers, actionId) }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // the grouping change is saved; a confirmation that could not be taken back stays recorded and is retried next time
        }
    }

    // KMK v0.9.0 -->
    /** A move either saved its link (sharing still to run) or was refused with the result to show. */
    sealed interface Move {
        data class Refused(val result: LinkGroupMutationResult) : Move
        data class Saved(val entry: GroupJournalEntry, val moved: CrossSourceMangaLink, val linksBefore: List<CrossSourceMangaLink>) : Move
    }

    /** Moves exactly one member. Other members of both groups keep their current group IDs. */
    suspend fun commitMove(
        source: Long,
        url: String,
        destinationGroupId: String,
        reviewed: ReviewedDestination? = null,
        canPlace: (List<CrossSourceMangaLink>, List<CrossSourceGroupPrimary>) -> Boolean = { _, _ -> true },
    ): Move {
        val links = getCrossSourceMangaLinks.awaitAll()
        val member = links.singleOrNull { it.source == source && it.url == url } ?: return Move.Refused(staleChoice())
        if (member.groupId == destinationGroupId || links.none { it.groupId == destinationGroupId }) return Move.Refused(staleChoice())
        val primaries = getCrossSourceGroupPrimary.awaitAll()
        if (!canPlace(links, primaries)) return Move.Refused(staleChoice())
        val destinationMembers = links.filter { it.groupId == destinationGroupId }
        if (reviewed?.matches(destinationMembers, primaries.singleOrNull { it.groupId == destinationGroupId }) == false) return Move.Refused(staleChoice())
        conflicts(listOf(member.key()), destinationMembers.map { it.key() }, links)
            .takeIf { it.isNotEmpty() }?.let { return Move.Refused(LinkGroupMutationResult(false, groupId = destinationGroupId, conflicts = it)) }
        val primaryBefore = primaries.associateBy { it.groupId }
        val oldGroupRemaining = links.filter { it.groupId == member.groupId && (it.source != source || it.url != url) }
        val oldPrimary = primaryBefore[member.groupId]
        val primaryUpserts = mutableListOf<CrossSourceGroupPrimary>()
        val primaryDeletes = mutableListOf<String>()
        if (oldPrimary?.source == source && oldPrimary.url == url) {
            val replacement = oldGroupRemaining.firstOrNull()
            if (replacement == null) {
                primaryDeletes += member.groupId
            } else {
                primaryUpserts += CrossSourceGroupPrimary(
                    member.groupId,
                    replacement.source,
                    replacement.url,
                    System.currentTimeMillis(),
                )
            }
        }
        val moved = member.copy(groupId = destinationGroupId, updatedAt = System.currentTimeMillis())
        val entry = commit(
            actionType = GroupJournalActionType.MOVE_MEMBER,
            linkUpserts = listOf(moved),
            linkDeletes = emptyList(),
            primaryUpserts = primaryUpserts,
            primaryDeletes = primaryDeletes,
            linksBefore = links,
            primariesBefore = primaries,
            formerPeersByMember = mapOf(member.key() to oldGroupRemaining.map { it.key() }),
            guardedGroups = setOf(member.groupId, destinationGroupId),
            reviewed = reviewed,
        ) ?: return Move.Refused(staleChoice())
        return Move.Saved(entry, moved, links)
    }

    /** Moves one member and shares the destination group's tracking, rating and tracker entries with it. */
    suspend fun moveMember(source: Long, url: String, destinationGroupId: String): LinkGroupMutationResult =
        when (val move = commitMove(source, url, destinationGroupId)) {
            is Move.Refused -> move.result
            is Move.Saved -> move.entry.joined(joinSynchronizer, destinationGroupId, listOf(source to url))
        }

    /** Removes only the requested member; it never unlinks its former group peers. It keeps its own copy of the tracking. */
    suspend fun ungroupMember(source: Long, url: String, expectedGroupId: String? = null): LinkGroupMutationResult {
        val links = getCrossSourceMangaLinks.awaitAll()
        val member = links.singleOrNull { it.source == source && it.url == url } ?: return failed()
        if (expectedGroupId != null && member.groupId != expectedGroupId) return failed()
        val primaries = getCrossSourceGroupPrimary.awaitAll()
        val primary = primaries.singleOrNull { it.groupId == member.groupId }
        val remaining = links.filter { it.groupId == member.groupId && (it.source != source || it.url != url) }
        val primaryUpserts = mutableListOf<CrossSourceGroupPrimary>()
        val primaryDeletes = mutableListOf<String>()
        if (primary?.source == source && primary.url == url) {
            val replacement = remaining.firstOrNull()
            if (replacement == null) {
                primaryDeletes += member.groupId
            } else {
                primaryUpserts += CrossSourceGroupPrimary(
                    member.groupId,
                    replacement.source,
                    replacement.url,
                    System.currentTimeMillis(),
                )
            }
        }
        return commit(
            actionType = GroupJournalActionType.REMOVE_FROM_GROUP,
            linkUpserts = emptyList(),
            linkDeletes = listOf(source to url),
            primaryUpserts = primaryUpserts,
            primaryDeletes = primaryDeletes,
            linksBefore = links,
            primariesBefore = primaries,
            formerPeersByMember = mapOf(member.key() to remaining.map { it.key() }),
        ).saved()
    }

    suspend fun undo(entryId: String): GroupUndoOutcome =
        trackingLifecycle.value.undo(entryId, GroupUndoService(), groupConfirmations.value) { keys ->
            sourcePreferences.value.suppressAutomaticExactNameJoin(keys)
        }
    // KMK <--

    suspend fun commit(
        actionType: GroupJournalActionType,
        linkUpserts: List<CrossSourceMangaLink>,
        linkDeletes: List<Pair<Long, String>>,
        primaryUpserts: List<CrossSourceGroupPrimary>,
        primaryDeletes: List<String>,
        linksBefore: List<CrossSourceMangaLink>,
        primariesBefore: List<CrossSourceGroupPrimary>,
        formerPeersByMember: Map<CrossSourceRecordKey, List<CrossSourceRecordKey>> = emptyMap(),
        guardedGroups: Set<String> = emptySet(),
        reviewed: ReviewedDestination? = null,
        canCommitLocked: suspend () -> Boolean = { true },
    ): GroupJournalEntry? {
        val touchedKeys = (
            linkUpserts.map { RatedLinkKey(it.source, it.url) } +
                linkDeletes.map { (source, url) -> RatedLinkKey(source, url) }
            ).toSet()
        if (touchedKeys.isEmpty()) return null
        val priorLinks = linksBefore.associateBy { RatedLinkKey(it.source, it.url) }
        val expectedLinks = linkUpserts.associateBy { RatedLinkKey(it.source, it.url) }
        val previousLinks = touchedKeys.associateWith { key -> priorLinks[key]?.let(GroupLinkSnapshot::from) }
        val expectedPostLinks = touchedKeys.associateWith { key -> expectedLinks[key]?.let(GroupLinkSnapshot::from) }
        val touchedGroupIds = (primaryUpserts.map { it.groupId } + primaryDeletes).toSet()
        val priorPrimaries = primariesBefore.associateBy { it.groupId }
        val expectedPrimaries = primaryUpserts.associateBy { it.groupId }
        val previousPrimaries = touchedGroupIds.associateWith { id -> priorPrimaries[id]?.let(GroupPrimarySnapshot::from) }
        val expectedPostPrimaries = touchedGroupIds.associateWith { id -> expectedPrimaries[id]?.let(GroupPrimarySnapshot::from) }
        val entry = GroupJournalEntry(
            id = GroupJournalEntry.newId(),
            timestamp = System.currentTimeMillis(),
            actionType = actionType,
            touchedKeys = touchedKeys,
            previousLinks = previousLinks,
            expectedPostLinks = expectedPostLinks,
            touchedGroupIds = touchedGroupIds,
            previousPrimaries = previousPrimaries,
            expectedPostPrimaries = expectedPostPrimaries,
        )
        val committed = exh.recs.matching.GroupTrackingMembershipCoordinator.withMembershipLock {
            // Check the complete affected groups and primaries before separating a member or writing.
            for (groupId in guardedGroups) {
                val members = getCrossSourceMangaLinks.awaitByGroupId(groupId)
                val primary = getCrossSourceGroupPrimary.awaitByGroupId(groupId)
                if (members.toSet() != linksBefore.filter { it.groupId == groupId }.toSet() || primary != priorPrimaries[groupId] ||
                    (reviewed != null && groupId == reviewed.groupId && !reviewed.matches(members, primary))
                ) {
                    return@withMembershipLock false
                }
            }
            if (touchedKeys.any { key ->
                    getCrossSourceMangaLinks.awaitBySourceUrl(key.source, key.url)?.groupId != priorLinks[key]?.groupId
                }
            ) {
                return@withMembershipLock false
            }
            if (!canCommitLocked()) return@withMembershipLock false
            if (actionType in setOf(GroupJournalActionType.REMOVE_FROM_GROUP, GroupJournalActionType.MOVE_MEMBER, GroupJournalActionType.UNGROUP)) {
                trackingLifecycle.value.separate(touchedKeys.map { it.source to it.url }.toSet())
            }
            if (linkDeletes.isNotEmpty()) sourcePreferences.value.suppressAutomaticExactNameJoin(linkDeletes)
            restoreCrossSourceGroupState.await(linkUpserts, linkDeletes, primaryUpserts, primaryDeletes)
            GroupUndoJournal.record(entry)
            // Backup capture uses the same lock. Finish revoking group-owned confirmations
            // before exposing a detached membership, without rolling back a saved group on failure.
            formerPeersByMember.forEach { (member, peers) ->
                takeBackWhileMembershipLocked(member, peers, entry.id)
            }
            true
        }
        return entry.takeIf { committed }
    }
}

/** Confirms the new members and gives them the group's tracking, rating and tracker entries. Never fails the link itself. */
private suspend fun sync(
    joinSynchronizer: Lazy<ConfirmedGroupJoinSynchronizer>,
    groupId: String,
    joined: List<Pair<Long, String>>,
    actionId: String?,
    preserveLocalTracking: Boolean = false,
): ConfirmedGroupJoinSynchronizer.JoinOutcome? = try {
    joinSynchronizer.value.join(groupId, joined, actionId, preserveLocalTracking = preserveLocalTracking)
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    // the link is already saved; the synchronizer logs its own step failures
    null
}

private fun ConfirmedGroupJoinSynchronizer.JoinOutcome?.sharing() =
    if (this?.sharingComplete == true) LinkGroupSharing.COMPLETE else LinkGroupSharing.INCOMPLETE

/** After a join was saved: shares with the new members and says whether that finished. */
private suspend fun GroupJournalEntry?.joined(
    joinSynchronizer: Lazy<ConfirmedGroupJoinSynchronizer>,
    groupId: String,
    keys: List<Pair<Long, String>>,
): LinkGroupMutationResult {
    val entry = this ?: return failed()
    val outcome = try {
        sync(joinSynchronizer, groupId, keys, entry.id)
    } catch (_: CancellationException) {
        // A nested sharing timeout leaves this caller active and the membership already saved.
        currentCoroutineContext().ensureActive()
        null
    }
    return LinkGroupMutationResult(true, entry.id, groupId, outcome.sharing())
}

private fun GroupJournalEntry?.saved() = this?.let { LinkGroupMutationResult(true, it.id) } ?: failed()

internal suspend fun saveGroupMainSource(
    groupId: String,
    source: Long,
    url: String,
    links: GetCrossSourceMangaLinks,
    primaries: GetCrossSourceGroupPrimary,
    setter: tachiyomi.domain.taste.interactor.SetCrossSourceGroupPrimary,
    preferences: eu.kanade.domain.source.service.SourcePreferences,
    stillEligible: suspend () -> Boolean = { true },
): LinkGroupMutationResult = exh.recs.matching.GroupTrackingMembershipCoordinator.withMembershipLock {
    if (links.awaitBySourceUrl(source, url)?.groupId != groupId) return@withMembershipLock failed()
    val previous = primaries.awaitByGroupId(groupId)
    if (!stillEligible()) return@withMembershipLock failed()
    if (previous?.source == source && previous.url == url) return@withMembershipLock LinkGroupMutationResult(true)
    val entry = exh.util.GroupUndoRecorder.buildSetPrimaryEntry(preferences, groupId, previous, RatedLinkKey(source, url))
    setter.await(groupId, source, url)
    entry?.let(GroupUndoJournal::record)
    LinkGroupMutationResult(true, entry?.id)
}

private fun failed() = LinkGroupMutationResult(false)
private fun staleChoice() = LinkGroupMutationResult(false, stale = true)

private fun CrossSourceIdentityPair.toConflict(links: List<CrossSourceMangaLink>, extra: List<Manga> = emptyList()): LinkGroupConflict {
    fun title(key: CrossSourceRecordKey) = links.firstOrNull { it.source == key.source && it.url == key.url }?.title
        ?: extra.firstOrNull { it.source == key.source && it.url == key.url }?.title
        ?: key.url
    return LinkGroupConflict(this, title(left), title(right))
}

private fun CrossSourceMangaLink.key() = CrossSourceRecordKey(source, url)
private fun Manga.key() = CrossSourceRecordKey(source, url)
