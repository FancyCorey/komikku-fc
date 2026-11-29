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
import tachiyomi.domain.taste.model.CrossSourceGroupPrimaryCandidate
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

// KMK v0.9.0 -->
/**
 * The main source a failover replaced, so it can come back when its source returns. [replacementUpdatedAt] tells a failover
 * write apart from a later choice by the user: if the group's main changed since, the user's newer choice is kept.
 */
internal data class DisplacedGroupPrimary(
    val groupId: String,
    val source: Long,
    val url: String,
    val replacementSource: Long,
    val replacementUrl: String,
    val replacementUpdatedAt: Long,
)

/** Device-local memory of displaced main sources. */
internal interface DisplacedGroupPrimaries {
    fun all(): List<DisplacedGroupPrimary>
    fun put(entry: DisplacedGroupPrimary)
    fun remove(groupId: String)

    object None : DisplacedGroupPrimaries {
        override fun all() = emptyList<DisplacedGroupPrimary>()
        override fun put(entry: DisplacedGroupPrimary) = Unit
        override fun remove(groupId: String) = Unit
    }
}

/** Stores each entry as one string, so a corrupt entry is dropped on its own. */
internal class PreferenceDisplacedGroupPrimaries(
    private val read: () -> Set<String>,
    private val write: (Set<String>) -> Unit,
) : DisplacedGroupPrimaries {
    private val lock = Any()

    override fun all(): List<DisplacedGroupPrimary> = read().mapNotNull(::decode)

    override fun put(entry: DisplacedGroupPrimary) = synchronized(lock) {
        write(read().filterNot { decode(it)?.groupId == entry.groupId }.toSet() + encode(entry))
    }

    override fun remove(groupId: String) = synchronized(lock) {
        write(read().filterNot { decode(it)?.groupId == groupId }.toSet())
    }

    private fun encode(e: DisplacedGroupPrimary) =
        listOf(e.groupId, e.source, e.url, e.replacementSource, e.replacementUrl, e.replacementUpdatedAt).joinToString(SEPARATOR)

    private fun decode(value: String): DisplacedGroupPrimary? {
        val parts = value.split(SEPARATOR)
        if (parts.size != 6) return null
        return DisplacedGroupPrimary(
            groupId = parts[0],
            source = parts[1].toLongOrNull() ?: return null,
            url = parts[2],
            replacementSource = parts[3].toLongOrNull() ?: return null,
            replacementUrl = parts[4],
            replacementUpdatedAt = parts[5].toLongOrNull() ?: return null,
        )
    }

    private companion object {
        const val SEPARATOR = "\u001F"
    }
}
// KMK <--

/** Reconcile a discovery change against the shared, persisted group primary. */
internal class CrossSourcePrimaryFailover(
    private val repository: TasteRepository,
    // KMK v0.9.0: remembers the main a failover replaced, and switches back when its source returns
    private val displaced: DisplacedGroupPrimaries = DisplacedGroupPrimaries.None,
) {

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
            // KMK v0.9.0 -->
            for (entry in displaced.all()) {
                if (status(entry.source) != PrimarySourceAvailability.AVAILABLE) continue
                val current = repository.getCrossSourceGroupPrimary(entry.groupId)
                if (current == null ||
                    current.source != entry.replacementSource ||
                    current.url != entry.replacementUrl ||
                    current.updatedAt != entry.replacementUpdatedAt
                ) {
                    // The user (or a restore, merge or ungroup) chose another main since: keep that choice.
                    displaced.remove(entry.groupId)
                    continue
                }
                if (repository.getCrossSourceMangaLinksByGroupId(entry.groupId).none { it.source == entry.source && it.url == entry.url }) {
                    displaced.remove(entry.groupId)
                    continue
                }
                GroupTrackingMembershipCoordinator.withMembershipLock {
                    currentCoroutineContext().ensureActive()
                    withContext(NonCancellable) {
                        val changed = repository.failOverCrossSourceGroupPrimary(
                            expected = CrossSourceGroupPrimaryCandidate(current.groupId, current.source, current.url, current.updatedAt),
                            replacement = CrossSourceGroupPrimary(
                                groupId = entry.groupId,
                                source = entry.source,
                                url = entry.url,
                                updatedAt = maxOf(current.updatedAt, System.currentTimeMillis()),
                            ),
                            stillEligible = { availability(entry.source) == PrimarySourceAvailability.AVAILABLE },
                        )
                        if (changed) displaced.remove(entry.groupId)
                        committed = committed || changed
                    }
                }
            }
            // KMK <--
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
                            val replacement = CrossSourceGroupPrimary(
                                groupId = primary.groupId,
                                source = next.source,
                                url = next.url,
                                updatedAt = maxOf(primary.updatedAt ?: 0, System.currentTimeMillis()),
                            )
                            val changed = repository.failOverCrossSourceGroupPrimary(
                                expected = primary,
                                replacement = replacement,
                                stillEligible = {
                                    availability(source) == PrimarySourceAvailability.ABSENT &&
                                        availability(next.source) == PrimarySourceAvailability.AVAILABLE
                                },
                            )
                            // KMK v0.9.0: remember the first main that was replaced, through any chain of failovers
                            if (changed) {
                                val earlier = displaced.all().firstOrNull { it.groupId == primary.groupId }
                                    ?.takeIf { it.replacementSource == primary.source && it.replacementUrl == primary.url }
                                displaced.put(
                                    DisplacedGroupPrimary(
                                        groupId = primary.groupId,
                                        source = earlier?.source ?: primary.source,
                                        url = earlier?.url ?: primary.url,
                                        replacementSource = replacement.source,
                                        replacementUrl = replacement.url,
                                        replacementUpdatedAt = replacement.updatedAt,
                                    ),
                                )
                            }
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
