package exh.recs.matching

import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class CrossSourceIdentityAuthorizationResolver(
    private val getDecisions: GetCrossSourceIdentityDecisions = Injekt.get(),
) {
    companion object {
        private const val MAX_CACHED_GROUP_MEMBERS = 32

        /** In-memory equivalent of the repository-backed lookup for a single origin. */
        internal fun confirmedGroupMembers(
            origin: CrossSourceRecordKey,
            members: List<CrossSourceMangaLink>,
            decisions: Map<CrossSourceIdentityPair, CrossSourceIdentityDecision>,
        ): List<CrossSourceMangaLink> = resolveConfirmedGroupMembers(origin, members, decisions::get)

        private inline fun resolveConfirmedGroupMembers(
            origin: CrossSourceRecordKey,
            members: List<CrossSourceMangaLink>,
            lookup: (CrossSourceIdentityPair) -> CrossSourceIdentityDecision?,
        ): List<CrossSourceMangaLink> {
            val reached = linkedSetOf(origin)
            val excluded = mutableSetOf<CrossSourceRecordKey>()
            val frontier = ArrayDeque(listOf(origin))
            while (frontier.isNotEmpty()) {
                val current = frontier.removeFirst()
                for (member in members) {
                    val key = CrossSourceRecordKey(member.source, member.url)
                    if (key in reached || key in excluded) continue
                    val decision = lookup(CrossSourceIdentityDecisionPolicy.canonicalPair(current, key))
                    if (!CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(decision)) continue
                    if (current != origin) {
                        val directDecision = lookup(CrossSourceIdentityDecisionPolicy.canonicalPair(origin, key))
                        if (CrossSourceIdentityDecisionPolicy.isCurrentRejection(directDecision)) {
                            excluded += key
                            continue
                        }
                    }
                    reached += key
                    frontier += key
                }
            }
            return members.filter { CrossSourceRecordKey(it.source, it.url) in reached }
        }

        fun confirmedLinkGroupByKey(
            links: List<CrossSourceMangaLink>,
            decisions: List<CrossSourceIdentityDecision>,
        ): Map<String, String> {
            val linkByRecord = links.associateBy { CrossSourceRecordKey(it.source, it.url) }
            val neighbors = mutableMapOf<CrossSourceRecordKey, MutableSet<CrossSourceRecordKey>>()
            val ambiguous = mutableSetOf<String>()
            for (decision in decisions) {
                val (left, right) = decision.pair
                val group = linkByRecord[left]?.groupId ?: continue
                if (linkByRecord[right]?.groupId != group) continue
                if (CrossSourceIdentityDecisionPolicy.isCurrentRejection(decision)) ambiguous += group
                if (CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(decision)) {
                    neighbors.getOrPut(left) { mutableSetOf() }.add(right)
                    neighbors.getOrPut(right) { mutableSetOf() }.add(left)
                }
            }
            return buildMap {
                // A stored ID may contain disconnected confirmed pairs from an older merge.
                // Only expose one confirmed group when its confirmed endpoints form one component.
                for ((group, keys) in neighbors.keys.groupBy { linkByRecord.getValue(it).groupId }) {
                    if (group in ambiguous) continue
                    val pending = ArrayDeque(listOf(keys.first()))
                    val reached = mutableSetOf(keys.first())
                    while (pending.isNotEmpty()) {
                        for (peer in neighbors.getValue(pending.removeFirst())) {
                            if (reached.add(peer)) pending.addLast(peer)
                        }
                    }
                    if (reached.size == keys.size) keys.forEach { put("${it.source}|${it.url}", group) }
                }
            }
        }
    }

    suspend fun isConfirmed(
        firstSource: Long,
        firstUrl: String,
        secondSource: Long,
        secondUrl: String,
    ): Boolean {
        val pair = CrossSourceIdentityDecisionPolicy.canonicalPair(
            CrossSourceRecordKey(firstSource, firstUrl),
            CrossSourceRecordKey(secondSource, secondUrl),
        )
        return CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(getDecisions.await(pair))
    }

    // KMK --> v0.8.24
    suspend fun isRejected(firstSource: Long, firstUrl: String, secondSource: Long, secondUrl: String): Boolean {
        val pair = CrossSourceIdentityDecisionPolicy.canonicalPair(
            CrossSourceRecordKey(firstSource, firstUrl),
            CrossSourceRecordKey(secondSource, secondUrl),
        )
        return CrossSourceIdentityDecisionPolicy.isCurrentRejection(getDecisions.await(pair))
    }
    // KMK <--

    /**
     * Members of [origin]'s legacy group that the user confirmed as the same manga, in [members] order.
     *
     * KMK v0.8.24: confirmations chain. Users typically confirm every version against one version (A = hub, B = hub), so a
     * member counts when it is reachable from the origin through confirmed pairs, not only when it was confirmed directly
     * against the origin. A current explicit rejection between the origin and a member always excludes that member. Legacy
     * group membership alone still never authorizes anything.
     */
    suspend fun confirmedGroupMembers(
        originSource: Long,
        originUrl: String,
        members: List<CrossSourceMangaLink>,
    ): List<CrossSourceMangaLink> =
        resolveConfirmedGroupMembers(CrossSourceRecordKey(originSource, originUrl), members) { getDecisions.await(it) }

    internal suspend fun confirmedGroupMembers(
        originSource: Long,
        originUrl: String,
        members: List<CrossSourceMangaLink>,
        decisionsByPair: MutableMap<CrossSourceIdentityPair, CrossSourceIdentityDecision?>,
    ): List<CrossSourceMangaLink> {
        // Malformed legacy groups can be large. Avoid retaining a quadratic set of pair lookups.
        if (members.size > MAX_CACHED_GROUP_MEMBERS) return confirmedGroupMembers(originSource, originUrl, members)

        return resolveConfirmedGroupMembers(CrossSourceRecordKey(originSource, originUrl), members) { pair ->
            // A missing decision is also a completed lookup for this evaluation.
            if (pair !in decisionsByPair) decisionsByPair[pair] = getDecisions.await(pair)
            decisionsByPair[pair]
        }
    }
}
