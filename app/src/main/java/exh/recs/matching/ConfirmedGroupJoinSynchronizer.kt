package exh.recs.matching

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.RecordLocalTrackedChapterProgress
import eu.kanade.domain.track.interactor.ShareTrackerBindingWithLinkedVersions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.domain.source.interactor.UpdateMangaFromRemote
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK v0.8.25 -->
/**
 * Everything that has to happen after titles are added to, moved into or merged into a link group from a screen that only
 * writes link rows (Link groups, Rated titles).
 *
 * Before this existed those screens saved the link and stopped: the new titles were never marked as confirmed to be the same
 * manga, so every "linked versions" feature skipped them (they only act on confirmed members), and nothing ran that would
 * give them the group's tracking, chapter progress, rating or tracker entry.
 *
 * Order matters: confirm, then local tracking (so the new titles become tracked members), then rating, then tracker
 * entries, then a first replay of chapter progress; all of that is local and quick. Loading chapter lists from sources for
 * versions that were never opened runs in the background afterwards. Each step honours its own setting and a failure in one
 * never undoes the link or stops the next step. The caller passes every title that should receive the group, which includes
 * the title the user is standing on.
 */
class ConfirmedGroupJoinSynchronizer(
    private val getCrossSourceMangaLinks: GetCrossSourceMangaLinks = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val getTracks: GetTracks = Injekt.get(),
    private val identityController: CrossSourceIdentityDecisionController = CrossSourceIdentityDecisionController(),
    private val localTrackingPropagator: ConfirmedGroupLocalTrackingPropagator =
        ConfirmedGroupLocalTrackingPropagator(Injekt.get<LocalTrackerRepository>()),
    private val ratingActions: ConfirmedGroupTasteRatingActions = ConfirmedGroupTasteRatingManager(),
    private val shareTrackerBinding: ShareTrackerBindingWithLinkedVersions = ShareTrackerBindingWithLinkedVersions(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    // replays the saved progress of the group's own record, not of every tracked work
    private val progressReplay: suspend (List<Manga>) -> Unit = { Injekt.get<RecordLocalTrackedChapterProgress>().synchronizeFor(it) },
    private val chapterCount: suspend (Manga) -> Int = { Injekt.get<GetChaptersByMangaId>().await(it.id).size },
    private val fetchChapters: suspend (Manga) -> Unit = { Injekt.get<UpdateMangaFromRemote>().invoke(it, fetchChapters = true) },
    // Loading chapter lists from sources is slow, so it runs here and not while the screen waits.
    private val backgroundScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    // KMK v0.8.25: which confirmations grouping wrote, so removing or undoing the grouping can take them back
    private val confirmations: Lazy<GroupJoinConfirmations> = lazy { GroupJoinConfirmations() },
    private val guardedProgressReplay: suspend (List<Manga>, suspend () -> Boolean) -> Boolean = { manga, current ->
        val propagate = sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()
        Injekt.get<RecordLocalTrackedChapterProgress>().synchronizeForCurrentMembership(
            manga,
            allowCrossSource = propagate,
            isCurrentLocked = current,
        )
    },
    private val matcherProgressReplay: suspend (List<Manga>, suspend () -> Boolean) -> Boolean = { manga, current ->
        Injekt.get<RecordLocalTrackedChapterProgress>().synchronizeForCurrentMembership(
            manga,
            attachUntrackedVersions = sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get(),
            isCurrentLocked = current,
        )
    },
    private val trackedProgressReplay: suspend (List<Manga>, suspend () -> Boolean) -> Boolean = { manga, current ->
        Injekt.get<RecordLocalTrackedChapterProgress>().synchronizeForCurrentMembership(
            manga,
            restrictToProvidedManga = true,
            isCurrentLocked = current,
        )
    },
) {

    /**
     * KMK v0.8.25: what joining did. [sharingComplete] is false when a sharing step failed (the link itself is saved either way);
     * [rejected] are pairs the user marked as not the same manga. Any rejection stops sharing for the complete batch.
     */
    data class JoinOutcome(
        val sharingComplete: Boolean,
        val rejected: List<CrossSourceIdentityPair> = emptyList(),
        val membershipChanged: Boolean = false,
    )

    internal enum class JoinStep { CONFIRM, TRACKING, RATING, BINDINGS, PROGRESS, CHAPTERS }

    internal class JoinProgress {
        private val completed = mutableSetOf<JoinStep>()
        internal var undoSharingStarted = false

        suspend fun run(step: JoinStep, action: suspend () -> Boolean): Boolean {
            if (step in completed) return true
            return action().also { if (it) completed += step }
        }
    }

    internal suspend fun resumeJoin(
        groupId: String,
        joined: Pair<Long, String>,
        actionId: String,
        progress: JoinProgress,
        isCurrentLocked: suspend () -> Boolean,
    ): JoinOutcome = synchronize(groupId, listOf(joined), actionId, true, progress, isCurrentLocked = isCurrentLocked)

    internal suspend fun resumeJoinForLocalTracking(
        groupId: String,
        joined: Pair<Long, String>,
        actionId: String,
        progress: JoinProgress,
        isCurrentLocked: suspend () -> Boolean,
    ): JoinOutcome = synchronize(
        groupId,
        listOf(joined),
        actionId,
        confirmGroup = true,
        progress = progress,
        shareExternalBindings = false,
        isCurrentLocked = isCurrentLocked,
    )

    /** KMK v0.9.0: an automatic join by exact title. Its confirmations belong to [actionId], so Undo takes them back. */
    internal suspend fun resumeTitleMatchedLocalJoin(
        groupId: String,
        joined: Pair<Long, String>,
        actionId: String,
        progress: JoinProgress,
        isCurrentLocked: suspend () -> Boolean,
    ): JoinOutcome = synchronize(
        groupId,
        listOf(joined),
        actionId,
        confirmGroup = true,
        progress = progress,
        loadChapters = false,
        shareExternalBindings = false,
        isCurrentLocked = isCurrentLocked,
    )

    /** The automatic join was authorized by existing decisions. Preserve those decisions as written. */
    internal suspend fun resumeConfirmedLocalJoin(
        groupId: String,
        joined: Pair<Long, String>,
        progress: JoinProgress,
        isCurrentLocked: suspend () -> Boolean,
    ): JoinOutcome = synchronize(
        groupId,
        listOf(joined),
        actionId = null,
        confirmGroup = false,
        progress = progress,
        loadChapters = false,
        shareExternalBindings = false,
        isCurrentLocked = isCurrentLocked,
    )

    internal suspend fun resumeProvenFold(
        groupId: String,
        joined: Pair<Long, String>,
        actionId: String,
        progress: JoinProgress,
        isCurrentLocked: suspend () -> Boolean,
    ): JoinOutcome = synchronize(
        groupId,
        listOf(joined),
        actionId,
        confirmGroup = false,
        progress = progress,
        loadChapters = false,
        originOnlySetup = true,
        isCurrentLocked = isCurrentLocked,
    )

    internal suspend fun shareRatedMerge(
        groupId: String,
        joined: List<Pair<Long, String>>,
        actionId: String,
        expectedMembers: Set<CrossSourceRecordKey>,
        isCurrentLocked: suspend () -> Boolean,
    ): JoinOutcome = synchronize(groupId, joined, actionId, confirmGroup = true) {
        isCurrentLocked() &&
            getCrossSourceMangaLinks.awaitByGroupId(groupId).mapTo(mutableSetOf()) { it.recordKey() } == expectedMembers &&
            !identityController.hasRejectedPair(expectedMembers)
    }

    // KMK -->
    internal suspend fun resumeUndo(
        groupId: String,
        members: List<Pair<Long, String>>,
        progress: JoinProgress,
        isCurrentLocked: suspend () -> Boolean,
    ): JoinOutcome {
        suspend fun authorized(): Boolean {
            val links = getCrossSourceMangaLinks.awaitByGroupId(groupId)
            val keys = links.map { it.recordKey() }
            return !identityController.hasRejectedPair(keys) && identityController.selectionCovers(links, keys.take(1))
        }
        val blocked = GroupTrackingMembershipCoordinator.withMembershipLock {
            when {
                !isCurrentLocked() -> JoinOutcome(false, membershipChanged = true)
                !authorized() -> JoinOutcome(!progress.undoSharingStarted, membershipChanged = progress.undoSharingStarted)
                else -> {
                    progress.undoSharingStarted = true
                    null
                }
            }
        }
        return blocked ?: synchronize(groupId, members, null, false, progress, loadChapters = false) {
            isCurrentLocked() && authorized()
        }
    }
    // KMK <--

    private class MembershipChanged : Exception()

    /** @return true when every step ran without error. */
    suspend fun onMembersJoined(groupId: String, joined: Collection<Pair<Long, String>>): Boolean =
        join(groupId, joined).sharingComplete

    internal suspend fun onLocalTrackingStarted(groupId: String, members: Collection<Pair<Long, String>>) {
        synchronize(groupId, members, actionId = null, confirmGroup = true, shareExternalBindings = false)
    }

    internal suspend fun resumeTrackedVersions(
        groupId: String,
        members: Collection<Pair<Long, String>>,
        progress: JoinProgress,
        isCurrentLocked: suspend () -> Boolean,
    ): JoinOutcome = synchronize(
        groupId,
        members,
        null,
        confirmGroup = false,
        progress = progress,
        trackedVersionsOnly = true,
        shareExternalBindings = false,
        isCurrentLocked = isCurrentLocked,
    )

    /** [actionId] ties the confirmations this writes to one group action, so its Undo can take them back. */
    suspend fun join(
        groupId: String,
        joined: Collection<Pair<Long, String>>,
        actionId: String? = null,
        preserveLocalTracking: Boolean = false,
        replayProgress: Boolean = true,
        isCurrentLocked: (suspend () -> Boolean)? = null,
    ): JoinOutcome = synchronize(
        groupId,
        joined,
        actionId,
        confirmGroup = true,
        preserveLocalTracking = preserveLocalTracking,
        replayProgress = replayProgress,
        isCurrentLocked = isCurrentLocked,
    )

    /** Matcher consent is limited to the selected records. Recheck current membership without creating confirmations. */
    internal suspend fun shareConfirmedSelection(
        groupId: String,
        joined: Collection<Pair<Long, String>>,
        expectedMembers: Set<CrossSourceRecordKey>,
        // KMK v0.9.0: saved versions the reader left unconfirmed stay in the group and receive nothing
        leftOut: Set<CrossSourceRecordKey> = emptySet(),
    ): JoinOutcome = synchronize(groupId, joined, actionId = null, confirmGroup = false, matcherShare = true, leftOut = leftOut) {
        val stored = getCrossSourceMangaLinks.awaitByGroupId(groupId)
        val members = stored.filterNot { it.recordKey() in leftOut }
        val keys = members.map { it.recordKey() }
        stored.mapTo(mutableSetOf()) { it.recordKey() } == expectedMembers && !identityController.hasRejectedPair(keys) &&
            identityController.selectionCovers(members, joined.take(1).map { CrossSourceRecordKey(it.first, it.second) })
    }

    private suspend fun synchronize(
        groupId: String,
        joined: Collection<Pair<Long, String>>,
        actionId: String?,
        confirmGroup: Boolean,
        progress: JoinProgress? = null,
        loadChapters: Boolean = true,
        matcherShare: Boolean = false,
        originOnlySetup: Boolean = false,
        trackedVersionsOnly: Boolean = false,
        shareExternalBindings: Boolean = true,
        preserveLocalTracking: Boolean = false,
        replayProgress: Boolean = true,
        leftOut: Set<CrossSourceRecordKey> = emptySet(),
        isCurrentLocked: (suspend () -> Boolean)? = null,
    ): JoinOutcome {
        if (joined.isEmpty()) return JoinOutcome(true)
        var ok = true
        var rejected = emptyList<CrossSourceIdentityPair>()
        suspend fun <T> checked(locked: Boolean = false, action: suspend () -> T): T {
            val check = isCurrentLocked ?: return action()
            if (locked) {
                return GroupTrackingMembershipCoordinator.withMembershipLock {
                    if (!check()) throw MembershipChanged()
                    action()
                }
            }
            GroupTrackingMembershipCoordinator.withMembershipLock {
                if (!check()) throw MembershipChanged()
            }
            return action()
        }

        suspend fun checkpoint(name: JoinStep, action: suspend () -> Boolean): Boolean =
            progress?.run(name, action) ?: action()

        suspend fun replay(manga: List<Manga>) {
            if (isCurrentLocked == null) {
                progressReplay(manga)
            } else {
                if (trackedVersionsOnly) {
                    if (!trackedProgressReplay(manga, isCurrentLocked)) throw MembershipChanged()
                    return
                }
                if (matcherShare) {
                    if (!matcherProgressReplay(manga, isCurrentLocked)) throw MembershipChanged()
                    return
                }
                val targets = if (sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()) {
                    manga
                } else {
                    manga.filter { (it.source to it.url) in joined }
                }
                if (!guardedProgressReplay(targets, isCurrentLocked)) throw MembershipChanged()
            }
        }

        try {
            val joinedKeys = joined.toSet()
            val members = checked(locked = true) {
                val stored = getCrossSourceMangaLinks.awaitByGroupId(groupId)
                if (trackedVersionsOnly) {
                    // Tracking resumes an existing confirmed selection. The stored group may include legacy editions.
                    val byKey = stored.associateBy { it.source to it.url }
                    joinedKeys.map { byKey[it] ?: throw MembershipChanged() }
                } else {
                    stored.filterNot { it.recordKey() in leftOut }
                }
            }
            if (confirmGroup) {
                val confirmed = checkpoint(JoinStep.CONFIRM) {
                    checked(locked = true) {
                        confirmMembers(members, actionId).let { (complete, refused) ->
                            rejected = refused
                            complete && refused.isEmpty()
                        }
                    }
                }
                if (!confirmed) return JoinOutcome(false, rejected)
            } else {
                val keys = members.map { it.recordKey() }
                val receivers = joinedKeys.map { CrossSourceRecordKey(it.first, it.second) }
                // The tracking guard resolves the origin's confirmed component against the complete stored group.
                if (!keys.containsAll(receivers) || identityController.hasRejectedPair(keys) ||
                    (!trackedVersionsOnly && !identityController.selectionCovers(members, receivers.take(1)))
                ) {
                    return JoinOutcome(false, membershipChanged = isCurrentLocked != null)
                }
            }
            if (members.isEmpty()) return JoinOutcome(true)
            val allManga = members.mapNotNull { it.toManga() }
            // KMK v0.9.0: a member saved only as a link (its source removed, or restored from another device) has no manga
            // here. Take tracker entries from a member that does, instead of failing the whole share.
            val anchor = allManga.firstOrNull { (it.source to it.url) !in joinedKeys }
                ?: allManga.firstOrNull()
                ?: run {
                    logcat(LogPriority.WARN) { "KMK group: no member of the group has a manga to share from" }
                    return JoinOutcome(false)
                }
            if (trackedVersionsOnly && allManga.size != joinedKeys.size) throw MembershipChanged()
            val sharingMembers = members

            if (!originOnlySetup) {
                ok = checkpoint(JoinStep.TRACKING) {
                    checked {
                        step {
                            val enabled = sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()
                            val tracked = if (isCurrentLocked == null) {
                                localTrackingPropagator.propagateIfAnyTracked(
                                    allManga,
                                    enabled,
                                    consolidateExistingWorks = confirmGroup && !preserveLocalTracking,
                                )
                            } else {
                                localTrackingPropagator.propagateIfAnyTracked(
                                    allManga,
                                    enabled,
                                    consolidateExistingWorks = !matcherShare && !trackedVersionsOnly && !preserveLocalTracking,
                                ) {
                                    if (!isCurrentLocked()) throw MembershipChanged()
                                }
                            }
                            check(!trackedVersionsOnly || tracked) { "The tracked work could not be shared" }
                        }
                    }
                } && ok
            }
            // The rating write is local and must use the group the user approved.
            ok = checkpoint(JoinStep.RATING) {
                checked(locked = true) {
                    step {
                        allManga
                            .filter { (it.source to it.url) in joinedKeys }
                            .forEach { ratingActions.applyGroupRatingToJoinedMember(sharingMembers, it) }
                    }
                }
            } && ok
            if (!originOnlySetup && shareExternalBindings) {
                ok = checkpoint(JoinStep.BINDINGS) {
                    checked(locked = true) {
                        step {
                            val recipients = if (trackedVersionsOnly) allManga.mapTo(mutableSetOf()) { it.id } else null
                            for (track in getTracks.await(anchor.id)) {
                                when {
                                    recipients != null -> shareTrackerBinding.shareForGroupSetup(track, recipients)
                                    isCurrentLocked != null -> shareTrackerBinding.shareForGroupSetup(track)
                                    else -> shareTrackerBinding.await(track)
                                }
                            }
                        }
                    }
                } && ok
            }
            if (!originOnlySetup && replayProgress) {
                ok = checkpoint(JoinStep.PROGRESS) {
                    step { replay(allManga) }
                } && ok
            }

            // Download missing chapter lists without holding the membership lock.
            if (loadChapters && replayProgress) {
                checkpoint(JoinStep.CHAPTERS) {
                    val needChapters = checked {
                        allManga.filter { (it.source to it.url) in joinedKeys && chapterCount(it) == 0 }
                    }
                    if (needChapters.isNotEmpty()) {
                        backgroundScope.launch {
                            try {
                                needChapters.forEach { manga ->
                                    try {
                                        checked { fetchChapters(manga) }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: MembershipChanged) {
                                        throw e
                                    } catch (e: Exception) {
                                        logcat(LogPriority.WARN, e) { "KMK group: could not load the chapters of a new group member" }
                                    }
                                }
                                replay(allManga)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: MembershipChanged) {
                                // The saved join no longer owns this replay.
                            } catch (e: Exception) {
                                logcat(LogPriority.WARN, e) { "KMK group: could not apply progress after loading chapters" }
                            }
                        }
                    }
                    true
                }
            }
            checked { Unit }
        } catch (_: MembershipChanged) {
            return JoinOutcome(false, membershipChanged = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "KMK group: could not finish syncing the new group members" }
            ok = false
        }
        return JoinOutcome(ok, rejected)
    }

    private suspend fun confirmMembers(
        members: List<CrossSourceMangaLink>,
        actionId: String?,
    ): Pair<Boolean, List<CrossSourceIdentityPair>> {
        val keys = members.map { CrossSourceRecordKey(it.source, it.url) }.distinct()
        val pairs = keys.flatMapIndexed { index, left ->
            keys.drop(index + 1).map { right -> CrossSourceIdentityDecisionPolicy.canonicalPair(left, right) }
        }
        if (pairs.isEmpty()) return true to emptyList()
        // Grouping implies "same manga", but never over the user's own "Not the same manga".
        val outcome = identityController.confirmUnlessRejected(pairs)
        try {
            confirmations.value.recordWritten(outcome.written, actionId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "KMK group: could not remember which confirmations grouping wrote" }
        }
        val ok = outcome.result != CrossSourceIdentityMutationResult.FAILED && outcome.result != CrossSourceIdentityMutationResult.CONFLICT
        return ok to outcome.rejected
    }

    private suspend fun step(block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: MembershipChanged) {
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logcat(LogPriority.WARN, e) { "KMK group: a sync step failed after linking" }
        false
    }

    private suspend fun CrossSourceMangaLink.toManga(): Manga? = getManga.await(url, source)
}
// KMK <--
