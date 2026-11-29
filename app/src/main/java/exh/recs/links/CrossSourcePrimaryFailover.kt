package exh.recs.links

import exh.recs.matching.GroupTrackingMembershipCoordinator
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.repository.TasteRepository

internal enum class PrimarySourceAvailability {
    AVAILABLE,
    ABSENT,
    UNKNOWN,
}

/** A process-local revision for refreshing an open group screen after a committed move. */
interface GroupPrimaryFailoverEvents {
    val groupPrimaryFailoverRevision: StateFlow<Long>
}

internal fun groupPrimaryDiscoveryReady(
    discovery: StateFlow<Boolean>,
    registry: StateFlow<Boolean>,
    restoring: StateFlow<Boolean>,
    syncing: StateFlow<Boolean>,
): Flow<Boolean> = combine(discovery, registry, restoring, syncing) { discovered, registered, restore, sync ->
    discovered && registered && !restore && !sync
}

/** Reconcile a discovery change against the shared, persisted group primary. */
internal class CrossSourcePrimaryFailover(private val repository: TasteRepository) {

    val linkedSourceIds = repository.observeLinkedSourceIds()

    suspend fun reconcile(
        sourceIds: List<Long>,
        onCommitted: () -> Unit = {},
        availability: (Long) -> PrimarySourceAvailability,
    ) {
        val sampled = mutableMapOf<Long, PrimarySourceAvailability>()
        fun status(source: Long) = sampled.getOrPut(source) { availability(source) }
        var committed = false

        try {
            for (source in sourceIds) {
                if (status(source) != PrimarySourceAvailability.ABSENT) continue
                for (primary in repository.getCrossSourceGroupPrimaryCandidates(source)) {
                    val next = repository.getCrossSourceMangaLinksByGroupId(primary.groupId)
                        .asSequence()
                        .filter { status(it.source) == PrimarySourceAvailability.AVAILABLE }
                        .minWithOrNull(compareBy(CrossSourceMangaLink::createdAt, CrossSourceMangaLink::source, CrossSourceMangaLink::url))
                        ?: continue

                    GroupTrackingMembershipCoordinator.withMembershipLock {
                        currentCoroutineContext().ensureActive()
                        // Once the transaction starts, retain its commit result even if discovery emits again.
                        withContext(NonCancellable) {
                            val changed = repository.failOverCrossSourceGroupPrimary(
                                expected = primary,
                                replacement = CrossSourceGroupPrimary(
                                    groupId = primary.groupId,
                                    source = next.source,
                                    url = next.url,
                                    updatedAt = maxOf(primary.updatedAt ?: 0, System.currentTimeMillis()),
                                ),
                                stillEligible = {
                                    availability(source) == PrimarySourceAvailability.ABSENT &&
                                        availability(next.source) == PrimarySourceAvailability.AVAILABLE
                                },
                            )
                            committed = committed || changed
                        }
                    }
                }
            }
        } finally {
            if (committed) onCommitted()
        }
    }
}
