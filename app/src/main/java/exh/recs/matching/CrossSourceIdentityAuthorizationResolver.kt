package exh.recs.matching

import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class CrossSourceIdentityAuthorizationResolver(
    private val getDecisions: GetCrossSourceIdentityDecisions = Injekt.get(),
) {
    companion object {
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
    ): List<CrossSourceMangaLink> {
        fun key(link: CrossSourceMangaLink) = link.source to link.url
        val origin = originSource to originUrl
        val reached = linkedSetOf(origin)
        val excluded = mutableSetOf<Pair<Long, String>>()
        val frontier = ArrayDeque(listOf(origin))
        while (frontier.isNotEmpty()) {
            val (currentSource, currentUrl) = frontier.removeFirst()
            for (member in members) {
                val memberKey = key(member)
                if (memberKey in reached || memberKey in excluded) continue
                if (isConfirmed(currentSource, currentUrl, member.source, member.url)) {
                    if ((currentSource to currentUrl) != origin && isRejected(originSource, originUrl, member.source, member.url)) {
                        excluded += memberKey
                        continue
                    }
                    reached += memberKey
                    frontier += memberKey
                }
            }
        }
        return members.filter { key(it) in reached }
    }
}
