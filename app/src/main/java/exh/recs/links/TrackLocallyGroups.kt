package exh.recs.links

import androidx.compose.runtime.Immutable
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.ui.manga.track.StartLocalTracking
import exh.recs.loved.RatedGroupMergePlanner
import exh.recs.loved.RatedMangaKey
import exh.recs.matching.ConfirmedGroupJoinSynchronizer
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import exh.recs.matching.CrossSourceIdentityDecisionController
import exh.recs.matching.CrossSourceIdentityMutationResult
import exh.recs.matching.GroupJoinConfirmations
import exh.recs.matching.GroupTrackingMembershipCoordinator
import exh.recs.matching.recordKey
import exh.util.GroupFoldTrackingUndo
import exh.util.GroupJournalActionType
import exh.util.GroupJournalEntry
import exh.util.GroupLinkSnapshot
import exh.util.GroupUndoJournal
import exh.util.GroupUndoOutcome
import exh.util.GroupUndoRecorder
import exh.util.GroupUndoResult
import exh.util.GroupUndoService
import exh.util.RatedLinkKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.RestoreCrossSourceGroupState
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale
import kotlin.coroutines.coroutineContext

// KMK v0.9.0 -->
/** One of your groups, as Track locally offers it. */
@Immutable
data class GroupChoice(
    val groupId: String,
    val label: String,
    /** Every name the group is known by, for searching. */
    val names: List<String>,
    val versionCount: Int,
    /** Another name it goes by, shown so groups with the same name can be told apart. */
    val otherName: String?,
    val cover: Manga?,
    /** It holds a title the user marked "Not the same manga" as this one; it cannot be chosen. */
    val rejected: Boolean,
    /** The group's local tracking, shown for groups with this manga's name so the user sees what Add to group brings. */
    val tracking: LocalTrackedWork? = null,
    /** Versions on the rated lists; a group without any is not shown there, which tells same-name groups apart. */
    val ratedVersions: Int = 0,
    /** Concrete saved memberships offered as one choice. An ordinary choice leaves this empty. */
    val overlapMembers: Map<String, Set<CrossSourceRecordKey>> = emptyMap(),
)

/** The groups a manga could join. [preselected] is set only when exactly one group has the same name and it can be chosen. */
@Immutable
data class GroupMatches(
    val exact: List<GroupChoice>,
    val close: List<GroupChoice>,
    val all: List<GroupChoice>,
    val preselected: String?,
) {
    /**
     * True when a group with this manga's name, or a close one, can be chosen. Without one, Track locally tracks the manga on its
     * own straight away; other versions can be added later from Track other versions.
     */
    val hasSuggestions: Boolean get() = (exact + close).any { !it.rejected }

    fun selectionOutsideSuggestions(selected: String?): GroupChoice? {
        if (selected == null || exact.any { it.groupId == selected } || close.any { it.groupId == selected }) return null
        return all.find { it.groupId == selected }
    }

    companion object {
        /** The same matches with [groupId] shown as "You marked this as not the same manga" and no longer chosen. */
        fun markRejected(matches: GroupMatches, groupId: String): GroupMatches {
            fun List<GroupChoice>.mark() = map { if (it.groupId == groupId) it.copy(rejected = true) else it }
            return matches.copy(
                exact = matches.exact.mark(),
                close = matches.close.mark(),
                all = matches.all.mark(),
                preselected = matches.preselected?.takeUnless { it == groupId },
            )
        }
    }
}

/**
 * Finds the groups a manga can join when it is tracked locally: the ones that use its name (any member's title, as saved or as
 * in the library, and original title), then close names, the way Group library automatically matches. Returns null when the
 * manga is already in a group or there are no groups, so Track locally then works exactly as before.
 */
class GroupMatchFinder(
    private val getCrossSourceMangaLinks: GetCrossSourceMangaLinks = Injekt.get(),
    private val getCrossSourceGroupPrimary: GetCrossSourceGroupPrimary = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val localTrackerRepository: LocalTrackerRepository = Injekt.get(),
    private val confirmations: Lazy<GroupJoinConfirmations> = lazy { GroupJoinConfirmations() },
    private val getMangaTaste: Lazy<tachiyomi.domain.taste.interactor.GetMangaTaste> = lazy { Injekt.get() },
    private val identityDecisions: Lazy<GetCrossSourceIdentityDecisions> = lazy { Injekt.get() },
    private val keptApart: () -> Set<String> = { Injekt.get<SourcePreferences>().sameNameGroupsKeptApart().get() },
) {
    suspend fun find(manga: Manga): GroupMatches? = if (manga.source == 0L) null else session()?.find(manga)

    /**
     * Loads the groups once so several manga can be matched without reading every group again (the Track locally list). A
     * session is a snapshot: open a new one after groups change.
     */
    suspend fun session(): Session? {
        val links = getCrossSourceMangaLinks.awaitAll()
        if (links.isEmpty()) return null
        val primaries = try {
            getCrossSourceGroupPrimary.awaitAll().associateBy { it.groupId }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyMap()
        }
        val members = memberManga(links)
        val rated = try {
            getMangaTaste.value.awaitAll().mapTo(HashSet()) { it.source to it.url }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptySet()
        }
        val byGroup = links.groupBy { it.groupId }
        fun choice(groupId: String, groupLinks: List<CrossSourceMangaLink>): GroupChoice {
            val withManga = groupLinks.map { it to members[it.source to it.url] }
            val primary = primaries[groupId]?.let { row -> withManga.firstOrNull { it.first.source == row.source && it.first.url == row.url } }
                ?: withManga.first()
            val names = withManga.flatMap { (link, member) -> listOfNotNull(link.title, member?.title, member?.ogTitle) }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { LibraryGroupSuggestionPlanner.normalize(it) }
            val label = listOfNotNull(primary.second?.title, primary.first.title).firstOrNull { it.isNotBlank() }
                ?: names.firstOrNull()
                ?: groupId
            return GroupChoice(
                groupId = groupId,
                label = label,
                names = names,
                versionCount = groupLinks.distinctBy { it.source }.size,
                otherName = names.firstOrNull { LibraryGroupSuggestionPlanner.normalize(it) != LibraryGroupSuggestionPlanner.normalize(label) },
                cover = primary.second ?: withManga.firstNotNullOfOrNull { it.second },
                rejected = false,
                ratedVersions = groupLinks.count { (it.source to it.url) in rated },
            )
        }
        val choices = byGroup.map { (id, groupLinks) -> choice(id, groupLinks) }
        var separation = emptyList<Set<String>>()
        val overlap = if (byGroup.size > 1) {
            try {
                val saved = keptApart()
                separation = saved.map { it.split(',').toSet() }
                ConfirmedGroupOverlap(byGroup, identityDecisions.value.awaitAll(), saved)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
        val folded = overlap?.components.orEmpty().mapNotNull { ids ->
            val eligible = ids.sorted().filter { preservesKeptApart(ids, it, separation) }
            val keep = eligible.firstOrNull { id ->
                val primary = primaries[id]
                primary != null && byGroup.getValue(id).any { it.source == primary.source && it.url == primary.url }
            } ?: eligible.firstOrNull() ?: return@mapNotNull null
            val groups = ids.sorted().associateWith(byGroup::getValue)
            val combined = byGroup.getValue(keep) + groups.filterKeys { it != keep }.values.flatten()
            val workIds = try {
                combined.mapNotNull { localTrackerRepository.getWorkIdBySourceUrl(it.source, it.url) }.toSet()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@mapNotNull null
            }
            if (workIds.size > 1) return@mapNotNull null
            choice(keep, combined)
                .copy(overlapMembers = groups.mapValues { (_, rows) -> rows.map { it.recordKey() }.toSet() })
        }
        return Session(links, byGroup, choices, overlap, folded)
    }

    /** Member manga by source, one read per source rather than one per link. */
    private suspend fun memberManga(links: List<CrossSourceMangaLink>): Map<Pair<Long, String>, Manga> {
        val wanted = links.mapTo(HashSet()) { it.source to it.url }
        val found = HashMap<Pair<Long, String>, Manga>()
        links.map { it.source }.distinct().forEach { source ->
            try {
                mangaRepository.getMangaBySourceId(source).forEach { manga ->
                    val key = manga.source to manga.url
                    if (key in wanted) found[key] = manga
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        return found
    }

    inner class Session internal constructor(
        private val links: List<CrossSourceMangaLink>,
        private val byGroup: Map<String, List<CrossSourceMangaLink>>,
        private val choices: List<GroupChoice>,
        private val overlap: ConfirmedGroupOverlap? = null,
        private val folded: List<GroupChoice> = emptyList(),
    ) {
        private val linked = links.mapTo(HashSet()) { it.source to it.url }
        private val normalized = normalizedNames(choices)
        private val foldedNames = normalizedNames(folded)

        private fun normalizedNames(groups: List<GroupChoice>) = groups.associate { choice ->
            choice.groupId to choice.names.map(LibraryGroupSuggestionPlanner::normalize).filter { it.isNotEmpty() }.toSet()
        }

        private fun names(choice: GroupChoice): Set<String> =
            (if (choice.overlapMembers.isEmpty()) normalized else foldedNames).getValue(choice.groupId)

        /** The group this manga already belongs to, if any. */
        fun groupOf(manga: Manga): GroupChoice? =
            links.firstOrNull { it.source == manga.source && it.url == manga.url }?.let { link -> choices.firstOrNull { it.groupId == link.groupId } }

        suspend fun find(manga: Manga): GroupMatches? {
            if (manga.source == 0L) return null
            if ((manga.source to manga.url) in linked) return null
            val origin = manga.recordKey()
            val offeredFolds = folded.filter { overlap?.hasRejection(origin, it.overlapMembers.keys) == false }
            val aliased = offeredFolds.flatMapTo(HashSet()) { it.overlapMembers.keys }
            val offered = if (aliased.isEmpty()) choices else choices.filterNot { it.groupId in aliased } + offeredFolds
            return matches(manga, offered)
        }

        // KMK v0.9.0: the other groups a manga already in a group can move to, offered and checked the same way
        suspend fun findForMove(manga: Manga): GroupMatches? {
            // local files can be grouped too, so they can also move
            val current = groupOf(manga)?.groupId ?: return null
            return matches(manga, choices.filter { it.groupId != current })
        }

        private suspend fun matches(manga: Manga, offered: List<GroupChoice>): GroupMatches {
            val own = setOf(manga.title, manga.ogTitle).map(LibraryGroupSuggestionPlanner::normalize).filter { it.isNotEmpty() }.toSet()
            val exactIds = offered.filter { choice -> names(choice).any { it in own } }.map { it.groupId }.toSet()
            val closeIds = offered.filter { choice ->
                choice.groupId !in exactIds &&
                    names(choice).any { name -> own.any { LibraryGroupSuggestionPlanner.close(it, name) } }
            }.map { it.groupId }.toSet()
            // only the groups that are offered first need the "Not the same manga" check; search results are checked on choosing
            val rejectedGroups = rejectedGroups(manga, exactIds + closeIds)
            val tracking = exactIds.associateWith { trackingOf(byGroup[it].orEmpty()) }
            val resolved = offered.map { choice ->
                choice.copy(rejected = choice.groupId in rejectedGroups, tracking = tracking[choice.groupId])
            }
            // the group on the rated lists first: with two groups of one name, it is the one the user knows
            val exact = resolved.filter { it.groupId in exactIds }
                .sortedWith(compareByDescending<GroupChoice> { it.ratedVersions }.thenByDescending { it.versionCount })
            return GroupMatches(
                exact = exact,
                close = resolved.filter { it.groupId in closeIds },
                all = resolved.sortedBy { it.label.lowercase(Locale.ROOT) },
                preselected = exact.singleOrNull()?.takeUnless { it.rejected }?.groupId,
            )
        }

        /** True when the user marked a member of [groupId] as not the same manga as [manga]. */
        suspend fun isRejected(manga: Manga, groupId: String): Boolean = groupId in rejectedGroups(manga, setOf(groupId))

        private suspend fun rejectedGroups(manga: Manga, groupIds: Set<String>): Set<String> {
            if (groupIds.isEmpty()) return emptySet()
            val origin = CrossSourceRecordKey(manga.source, manga.url)
            val candidates = groupIds.flatMap { byGroup[it].orEmpty() }
            val partners = try {
                confirmations.value.rejectedAmong(listOf(origin), candidates.map { CrossSourceRecordKey(it.source, it.url) })
                    .flatMap { listOf(it.left, it.right) }
                    .filter { it != origin }
                    .toSet()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptySet()
            }
            return candidates.filter { CrossSourceRecordKey(it.source, it.url) in partners }.mapTo(HashSet()) { it.groupId }
        }
    }

    private suspend fun trackingOf(groupLinks: List<CrossSourceMangaLink>): LocalTrackedWork? = try {
        groupLinks.firstNotNullOfOrNull { localTrackerRepository.getWorkIdBySourceUrl(it.source, it.url) }
            ?.let { localTrackerRepository.getWork(it) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
        /** True when [query] is part of one of the group's names, ignoring case, accents and punctuation. */
        fun matchesQuery(choice: GroupChoice, query: String): Boolean {
            val wanted = LibraryGroupSuggestionPlanner.normalize(query)
            if (wanted.isEmpty()) return true
            return choice.names.any { LibraryGroupSuggestionPlanner.normalize(it).contains(wanted) }
        }
    }
}

data class PendingGroupTracking(
    val saved: GroupJoinResult.Saved,
    val status: LocalTrackedWorkStatus?,
    val localSetup: StartLocalTracking.BatchSetup = saved.foldTracking?.let {
        StartLocalTracking.BatchSetup(saved.entryId, originOnly = true, existingWorkId = it.attachToWork)
    } ?: StartLocalTracking.BatchSetup(),
)

sealed interface GroupJoinResult {
    data object Unavailable : GroupJoinResult
    data object Rejected : GroupJoinResult
    data class Added(val entryId: String, val sharingComplete: Boolean) : GroupJoinResult
    class Saved internal constructor(
        val link: CrossSourceMangaLink,
        val entryId: String,
        internal val members: Set<CrossSourceMangaLink>,
        internal val foldedGroups: Set<String> = emptySet(),
        internal val foldTracking: GroupFoldTrackingUndo? = null,
    ) : GroupJoinResult {
        internal val sharing = ConfirmedGroupJoinSynchronizer.JoinProgress()
    }
}

/**
 * Adds a manga to a group the way the group manager's Add title does: one undoable link change, then the join (confirmed as the
 * same manga unless the user said otherwise, the group's local tracking, its rating if the manga has none, the tracker entry and
 * chapter progress). [undo] puts it back on its own: the link and what the join confirmed are taken back and the manga keeps
 * its own local tracking record.
 */
class GroupJoinAction(
    private val getCrossSourceMangaLinks: GetCrossSourceMangaLinks = Injekt.get(),
    private val restoreCrossSourceGroupState: RestoreCrossSourceGroupState = Injekt.get(),
    private val localTrackerRepository: LocalTrackerRepository = Injekt.get(),
    private val synchronizer: Lazy<ConfirmedGroupJoinSynchronizer> = lazy { ConfirmedGroupJoinSynchronizer() },
    private val undoService: Lazy<GroupUndoService> = lazy { GroupUndoService() },
    private val confirmations: Lazy<GroupJoinConfirmations> = lazy { GroupJoinConfirmations() },
    private val now: () -> Long = System::currentTimeMillis,
    private val undoLifecycle: Lazy<exh.recs.matching.GroupTrackingLifecycle> = lazy {
        exh.recs.matching.GroupTrackingLifecycle(
            links = getCrossSourceMangaLinks,
            synchronizer = synchronizer,
            repository = lazy { localTrackerRepository },
            clock = now,
        )
    },
    private val overlapIdentity: Lazy<CrossSourceIdentityDecisionController> = lazy { CrossSourceIdentityDecisionController() },
    private val overlapResolver: Lazy<CrossSourceIdentityAuthorizationResolver> = lazy { CrossSourceIdentityAuthorizationResolver() },
    private val overlapPrimaries: Lazy<GetCrossSourceGroupPrimary> = lazy { Injekt.get() },
    private val overlapPreferences: Lazy<SourcePreferences> = lazy { Injekt.get() },
    private val overlapTransaction: suspend (suspend () -> Boolean) -> Boolean = { write ->
        Injekt.get<DatabaseHandler>().await(inTransaction = true) { write() }
    },
) {
    suspend fun add(manga: Manga, groupId: String): GroupJoinResult {
        val saved = save(manga, groupId)
        if (saved !is GroupJoinResult.Saved) return saved
        val outcome = synchronizer.value.join(groupId, listOf(manga.source to manga.url), saved.entryId)
        return GroupJoinResult.Added(saved.entryId, outcome.sharingComplete)
    }

    /** Persist the accepted link and Undo once. Sharing can then fail independently. */
    suspend fun save(manga: Manga, groupId: String): GroupJoinResult =
        GroupTrackingMembershipCoordinator.withMembershipLock { saveLocked(manga, groupId) }

    /** The picker supplied the exact group rows it presented as one confirmed work. */
    internal suspend fun saveProvenFold(manga: Manga, choice: GroupChoice): GroupJoinResult {
        return GroupTrackingMembershipCoordinator.withMembershipLock {
            val expected = choice.overlapMembers
            if (expected.size < 2 || choice.groupId !in expected || manga.source <= 0 || manga.url.isBlank() ||
                getCrossSourceMangaLinks.awaitBySourceUrl(manga.source, manga.url) != null
            ) {
                return@withMembershipLock GroupJoinResult.Unavailable
            }

            val members = expected.keys.associateWith { getCrossSourceMangaLinks.awaitByGroupId(it) }
            if (members.any { (id, rows) -> rows.isEmpty() || rows.map { it.recordKey() }.toSet() != expected.getValue(id) }) {
                return@withMembershipLock GroupJoinResult.Unavailable
            }
            val all = members.values.flatten()
            if (all.any { it.source <= 0 || it.url.isBlank() }) return@withMembershipLock GroupJoinResult.Unavailable
            val preferences = overlapPreferences.value
            val keptApart = preferences.sameNameGroupsKeptApart().get().map { it.split(',').toSet() }
            if (!preservesKeptApart(expected.keys, choice.groupId, keptApart)) return@withMembershipLock GroupJoinResult.Unavailable
            if (overlapIdentity.value.hasRejectedPair(all.map { it.recordKey() } + manga.recordKey())) {
                return@withMembershipLock GroupJoinResult.Rejected
            }
            val anchor = members.getValue(choice.groupId).first()
            if (overlapResolver.value.confirmedGroupMembers(anchor.source, anchor.url, all).size != all.size) {
                return@withMembershipLock GroupJoinResult.Unavailable
            }

            val origin = manga.recordKey()
            val trackingBefore = (all.map { it.recordKey() } + origin).associateWith {
                localTrackerRepository.getWorkIdBySourceUrl(it.source, it.url)
            }
            val distinctWorks = trackingBefore.values.filterNotNull().distinct()
            if (distinctWorks.size > 1) return@withMembershipLock GroupJoinResult.Unavailable
            val attachTo = distinctWorks.singleOrNull()?.takeIf {
                trackingBefore[origin] == null && preferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()
            }
            val originalWorkSources = attachTo?.let { work ->
                localTrackerRepository.getSources(work).map { CrossSourceRecordKey(it.source, it.url) }.toSet()
            }.orEmpty()
            val trackingUndo = GroupFoldTrackingUndo(origin, trackingBefore, attachTo, originalWorkSources)
            val at = now()
            val destination = members.getValue(choice.groupId)
            val selected = members.values.map { versions ->
                val member = versions.first()
                RatedGroupMergePlanner.SelectedEntry(RatedMangaKey(member.source, member.url), member.title, member.groupId)
            }
            val plan = checkNotNull(
                RatedGroupMergePlanner.plan(
                    selected + RatedGroupMergePlanner.SelectedEntry(RatedMangaKey(manga.source, manga.url), manga.title, null),
                    members,
                    at,
                    preferredGroupId = choice.groupId,
                ) { error("Expected an existing group") },
            )
            val previous = all.associateBy { it.recordKey() }
            val writes = plan.writes.filterNot { previous[it.recordKey()]?.groupId == choice.groupId }
                .map { it.copy(updatedAt = maxOf(it.updatedAt, previous[it.recordKey()]?.updatedAt ?: at)) }
            val fold = GroupUndoRecorder.prepareFold(
                preferences,
                plan.copy(writes = writes),
                members,
                at,
                overlapPrimaries.value::awaitByGroupId,
                watchDestination = true,
            )
            val entry = checkNotNull(fold.entry).copy(foldTracking = trackingUndo)
            val link = writes.single { it.recordKey() == manga.recordKey() }
            coroutineContext.ensureActive()
            withContext(NonCancellable) {
                val pair = CrossSourceIdentityDecisionPolicy.canonicalPair(manga.recordKey(), anchor.recordKey())
                val confirmed = overlapIdentity.value.confirmAndFoldGroupsLocked(
                    listOf(pair),
                    overlapTransaction,
                    recordUndo = false,
                ) {
                    restoreCrossSourceGroupState.await(writes, emptyList(), fold.primaryUpserts, fold.primaryDeletes)
                }
                if (confirmed.rejected.isNotEmpty()) return@withContext GroupJoinResult.Rejected
                if (confirmed.result == CrossSourceIdentityMutationResult.CONFLICT ||
                    confirmed.result == CrossSourceIdentityMutationResult.FAILED
                ) {
                    return@withContext GroupJoinResult.Unavailable
                }
                GroupUndoJournal.record(entry)
                confirmations.value.recordWritten(confirmed.written, entry.id)
                GroupJoinResult.Saved(link, entry.id, (destination + writes).toSet(), expected.keys.toSet(), trackingUndo)
            }
        }
    }

    internal suspend fun saveLocked(manga: Manga, groupId: String, automatic: Boolean = false): GroupJoinResult {
        if (manga.source == 0L) return GroupJoinResult.Unavailable
        val members = if (automatic) {
            if (getCrossSourceMangaLinks.awaitBySourceUrl(manga.source, manga.url) != null) return GroupJoinResult.Unavailable
            getCrossSourceMangaLinks.awaitByGroupId(groupId)
        } else {
            val links = getCrossSourceMangaLinks.awaitAll()
            if (links.any { it.source == manga.source && it.url == manga.url }) return GroupJoinResult.Unavailable
            links.filter { it.groupId == groupId }
        }
        if (members.isEmpty()) return GroupJoinResult.Unavailable
        val rejected = if (automatic) hasAutomaticJoinRejection(manga, members) else isRejected(manga, members)
        if (rejected) return GroupJoinResult.Rejected
        val at = now()
        val link = CrossSourceMangaLink(manga.source, manga.url, groupId, manga.title, at, at)
        val key = RatedLinkKey(manga.source, manga.url)
        val entry = GroupJournalEntry(
            id = GroupJournalEntry.newId(),
            timestamp = at,
            actionType = GroupJournalActionType.ADD_MEMBER,
            touchedKeys = setOf(key),
            previousLinks = mapOf(key to null),
            expectedPostLinks = mapOf(key to GroupLinkSnapshot.from(link)),
            touchedGroupIds = emptySet(),
            previousPrimaries = emptyMap(),
            expectedPostPrimaries = emptyMap(),
            automaticExactNameJoin = automatic,
        )
        restoreCrossSourceGroupState.await(listOf(link), emptyList(), emptyList(), emptyList())
        GroupUndoJournal.record(entry)
        return GroupJoinResult.Saved(link, entry.id, members.toSet() + link)
    }

    /** Requires the same membership rows, including the exact generation of the new link. */
    suspend fun isCurrentLocked(saved: GroupJoinResult.Saved): Boolean {
        if (!saved.isCurrentLocked(getCrossSourceMangaLinks, confirmations)) return false
        val tracking = saved.foldTracking ?: return true
        if (tracking.safeDetach(localTrackerRepository, saved.entryId) == null) return false
        val keptApart = overlapPreferences.value.sameNameGroupsKeptApart().get().map { it.split(',').toSet() }
        if (!preservesKeptApart(saved.foldedGroups, saved.link.groupId, keptApart)) return false
        val existing = saved.members.filterNot { it == saved.link }
        val anchor = existing.first()
        // A withdrawn bridge cannot be replaced by confirmations created for the newly added title.
        val resolver = overlapResolver.value
        return resolver.confirmedGroupMembers(anchor.source, anchor.url, existing).size == existing.size &&
            resolver.confirmedGroupMembers(saved.link.source, saved.link.url, saved.members.toList()).size == saved.members.size
    }

    suspend fun resume(
        saved: GroupJoinResult.Saved,
        loadChapters: Boolean = true,
        canShareLocked: suspend () -> Boolean = { true },
        confirmJoin: Boolean = false,
        forLocalTracking: Boolean = false,
    ): GroupJoinResult = saved.resume(synchronizer, loadChapters, canShareLocked, confirmJoin, forLocalTracking) {
        isCurrentLocked(saved)
    }

    internal suspend fun hasAutomaticJoinRejection(manga: Manga, members: List<CrossSourceMangaLink>): Boolean =
        hasAutomaticJoinRejection(manga.source, manga.url, members)

    internal suspend fun hasAutomaticJoinRejection(source: Long, url: String, members: List<CrossSourceMangaLink>): Boolean {
        val keys = (members.map { it.recordKey() } + CrossSourceRecordKey(source, url)).distinct()
        return confirmations.value.rejectedAmong(keys, keys).isNotEmpty()
    }

    private suspend fun isRejected(manga: Manga, members: List<CrossSourceMangaLink>): Boolean =
        confirmations.value.rejectedAmong(
            listOf(CrossSourceRecordKey(manga.source, manga.url)),
            members.map { CrossSourceRecordKey(it.source, it.url) },
        ).isNotEmpty()

    /** A picker may have opened just before an automatic join saved. Explicit standalone wins over that join. */
    suspend fun keepOnItsOwn(manga: Manga, preferences: SourcePreferences): Boolean {
        val key = RatedLinkKey(manga.source, manga.url)
        val automaticEntry = GroupTrackingMembershipCoordinator.withMembershipLock {
            preferences.suppressAutomaticExactNameJoin(listOf(manga.source to manga.url))
            val current = getCrossSourceMangaLinks.awaitBySourceUrl(manga.source, manga.url) ?: return@withMembershipLock null
            val snapshot = GroupLinkSnapshot.from(current)
            GroupUndoJournal.snapshot().firstOrNull { entry ->
                entry.automaticExactNameJoin &&
                    entry.expectedPostLinks[key] == snapshot &&
                    !GroupUndoJournal.isSuperseded(entry.id)
            }
        } ?: return true
        val outcome = undo(automaticEntry.id) { preferences.suppressAutomaticExactNameJoin(it) }
        return outcome.result in setOf(GroupUndoResult.RESTORED, GroupUndoResult.MEMBERSHIP_RESTORED)
    }

    suspend fun undo(entryId: String, suppressAutomaticJoin: (Set<Pair<Long, String>>) -> Unit = {}): GroupUndoOutcome =
        undoLifecycle.value.undo(entryId, undoService.value, confirmations.value, suppressAutomaticJoin)
}

internal suspend fun GroupJoinAction.saveChoice(manga: Manga, choice: GroupChoice): GroupJoinResult =
    if (choice.overlapMembers.isEmpty()) save(manga, choice.groupId) else saveProvenFold(manga, choice)

internal suspend fun GroupJoinResult.Saved.isCurrentLocked(
    links: GetCrossSourceMangaLinks,
    confirmations: Lazy<GroupJoinConfirmations>,
): Boolean {
    val current = links.awaitByGroupId(link.groupId)
    if (current.toSet() != members) return false
    val keys = current.map { CrossSourceRecordKey(it.source, it.url) }
    return confirmations.value.rejectedAmong(keys, keys).isEmpty()
}

internal suspend fun GroupJoinResult.Saved.resume(
    synchronizer: Lazy<ConfirmedGroupJoinSynchronizer>,
    loadChapters: Boolean = true,
    canShareLocked: suspend () -> Boolean = { true },
    // KMK v0.9.0: an automatic join by exact title alone confirms the group under this join's undo entry
    confirmJoin: Boolean = false,
    forLocalTracking: Boolean = false,
    isCurrentLocked: suspend () -> Boolean,
): GroupJoinResult {
    val current = GroupTrackingMembershipCoordinator.withMembershipLock { isCurrentLocked() }
    if (!current) return GroupJoinResult.Unavailable
    val groupId = link.groupId
    val joined = link.source to link.url
    val outcome = if (foldedGroups.isNotEmpty()) {
        synchronizer.value.resumeProvenFold(groupId, joined, entryId, sharing) {
            isCurrentLocked() && canShareLocked()
        }
    } else if (loadChapters && forLocalTracking) {
        synchronizer.value.resumeJoinForLocalTracking(groupId, joined, entryId, sharing, isCurrentLocked)
    } else if (loadChapters) {
        synchronizer.value.resumeJoin(groupId, joined, entryId, sharing, isCurrentLocked)
    } else if (confirmJoin) {
        synchronizer.value.resumeTitleMatchedLocalJoin(groupId, joined, entryId, sharing) {
            isCurrentLocked() && canShareLocked()
        }
    } else {
        synchronizer.value.resumeConfirmedLocalJoin(groupId, joined, sharing) {
            isCurrentLocked() && canShareLocked()
        }
    }
    return when {
        outcome.membershipChanged -> GroupJoinResult.Unavailable
        outcome.rejected.isNotEmpty() -> GroupJoinResult.Rejected
        else -> GroupJoinResult.Added(entryId, outcome.sharingComplete)
    }
}
// KMK <--
