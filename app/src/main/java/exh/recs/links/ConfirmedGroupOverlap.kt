package exh.recs.links

import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey

/** Projection of real group IDs through current, user-confirmed edges between their saved members. */
internal class ConfirmedGroupOverlap(
    byGroup: Map<String, List<CrossSourceMangaLink>>,
    decisions: List<CrossSourceIdentityDecision>,
    keptApart: Set<String>,
) {
    private val groupsByKey = buildMap {
        byGroup.forEach { (id, links) -> links.forEach { put(CrossSourceRecordKey(it.source, it.url), id) } }
    }
    private val negativeGroups = mutableMapOf<CrossSourceRecordKey, MutableSet<String>>()
    val components: List<Set<String>>

    init {
        val edges = mutableMapOf<CrossSourceRecordKey, MutableList<CrossSourceRecordKey>>()
        val negatives = decisions.filter(CrossSourceIdentityDecisionPolicy::isCurrentRejection)
        for (decision in decisions) {
            val (left, right) = decision.pair
            if (left !in groupsByKey || right !in groupsByKey ||
                !CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(decision)
            ) {
                continue
            }
            edges.getOrPut(left, ::mutableListOf).add(right)
            edges.getOrPut(right, ::mutableListOf).add(left)
        }
        val componentByKey = mutableMapOf<CrossSourceRecordKey, CrossSourceRecordKey>()
        val groupsByComponent = mutableMapOf<CrossSourceRecordKey, MutableSet<String>>()
        for (key in edges.keys) {
            if (componentByKey.putIfAbsent(key, key) != null) continue
            val pending = ArrayDeque(listOf(key))
            val ids = groupsByComponent.getOrPut(key, ::mutableSetOf)
            while (pending.isNotEmpty()) {
                val current = pending.removeFirst()
                ids += groupsByKey.getValue(current)
                for (peer in edges.getValue(current)) {
                    if (componentByKey.putIfAbsent(peer, key) == null) pending.addLast(peer)
                }
            }
        }
        val rejectedComponents = mutableSetOf<CrossSourceRecordKey>()
        for (decision in negatives) {
            val (left, right) = decision.pair
            groupsByKey[right]?.let { negativeGroups.getOrPut(left, ::mutableSetOf).add(it) }
            groupsByKey[left]?.let { negativeGroups.getOrPut(right, ::mutableSetOf).add(it) }
            val component = componentByKey[left]
            if (component != null && component == componentByKey[right]) rejectedComponents += component
        }
        val separation = keptApart.map { it.split(',').toSet() }
        components = groupsByComponent.mapNotNull { (component, ids) ->
            ids.takeIf {
                ids.size > 1 && component !in rejectedComponents && !groupsKeptApart(ids, separation) &&
                    ids.all { id ->
                        byGroup.getValue(id).all { link ->
                            link.source > 0 && link.url.isNotBlank() &&
                                componentByKey[CrossSourceRecordKey(link.source, link.url)] == component
                        }
                    }
            }
        }
    }

    fun hasRejection(origin: CrossSourceRecordKey, ids: Set<String>): Boolean =
        negativeGroups[origin]?.any { it in ids } == true
}

private fun groupsKeptApart(ids: Set<String>, separation: Collection<Set<String>>): Boolean =
    separation.any { choice -> choice.count { it in ids } > 1 }

internal fun preservesKeptApart(ids: Set<String>, destination: String, separation: Collection<Set<String>>): Boolean =
    separation.none { choice ->
        choice.size > 1 && choice.any { it in ids && it != destination }
    }
