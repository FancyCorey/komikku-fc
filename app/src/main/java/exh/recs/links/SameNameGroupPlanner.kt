package exh.recs.links

import androidx.compose.runtime.Immutable
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import java.util.Locale

// KMK v0.9.0 -->
/**
 * Pure planner for "Groups with the same name": sets of groups that use one name, with the group to keep and the groups to
 * merge into it ticked. Same name is not proof of the same manga, so nothing is merged until the user taps Merge, and a group
 * holding a title the user marked "Not the same manga" as a title in the kept group (or in another ticked group) is not ticked.
 */
object SameNameGroupPlanner {

    @Immutable
    data class GroupFacts(
        val groupId: String,
        val label: String,
        /** Every name the group goes by: link titles, library titles and original titles. */
        val names: Set<String>,
        val members: List<CrossSourceRecordKey>,
        /** Versions on the rated lists. */
        val ratedVersions: Int,
        val tracked: Boolean,
        /** When the group's first version was linked. */
        val createdAt: Long,
    ) {
        val versions: Int get() = members.size
    }

    @Immutable
    data class SameNameSet(
        /** Groups sorted by group ID, joined; identifies the set for Keep apart. */
        val key: String,
        val name: String,
        /** Every group uses [name] as its own title, rather than only as another member's name. */
        val sameTitle: Boolean,
        val kept: GroupFacts,
        val others: List<GroupFacts>,
        /** Others that are merged by default. */
        val ticked: Set<String>,
        /** Others that hold a title marked "Not the same manga" as a title in the kept group or a ticked group. */
        val blocked: Set<String>,
    )

    fun setKey(groupIds: Collection<String>): String = groupIds.sorted().joinToString(",")

    internal fun sharedNames(groups: List<GroupFacts>): Map<String, Set<String>> {
        val byName = HashMap<String, MutableSet<String>>()
        for (group in groups) {
            for (raw in group.names) {
                val name = LibraryGroupSuggestionPlanner.normalize(raw)
                if (name.isNotEmpty()) byName.getOrPut(name) { LinkedHashSet() } += group.groupId
            }
        }
        return byName.filterValues { it.size >= 2 }
    }

    /** Best group to keep: most rated versions, then most versions, then the oldest. */
    val keepOrder: Comparator<GroupFacts> = compareByDescending<GroupFacts> { it.ratedVersions }
        .thenByDescending { it.versions }
        .thenBy { it.createdAt }
        .thenBy { it.groupId }

    /**
     * @param rejected the pairs the user marked "Not the same manga" (canonical pairs).
     * @param keptApart set keys the user chose to keep apart; they are returned by [keptApart].
     * @param keepOverride a kept group the user chose for a set, by set key.
     */
    fun plan(
        groups: List<GroupFacts>,
        rejected: Set<CrossSourceIdentityPair>,
        keptApart: Set<String> = emptySet(),
        keepOverride: Map<String, String> = emptyMap(),
        selectedBySet: Map<String, Set<String>> = emptyMap(),
    ): Plan {
        val byName = sharedNames(groups)
        val facts = groups.associateBy { it.groupId }
        // one set per distinct group set, found by any of the names its groups share
        val namesByKey = LinkedHashMap<String, MutableList<String>>()
        val idsByKey = HashMap<String, Set<String>>()
        byName.toSortedMap().forEach { (name, ids) ->
            val key = setKey(ids)
            namesByKey.getOrPut(key) { mutableListOf() } += name
            idsByKey[key] = ids
        }
        val planned = namesByKey.map { (key, names) ->
            val members = idsByKey.getValue(key).map(facts::getValue)
            val labels = members.map { LibraryGroupSuggestionPlanner.normalize(it.label) }
            // the name shown is a group's own title when one of the shared names is
            val name = names.firstOrNull { it in labels } ?: names.first()
            val kept = keepOverride[key]?.let(facts::get)?.takeIf { it in members } ?: members.sortedWith(keepOrder).first()
            val others = members.filter { it != kept }.sortedWith(keepOrder)
            val ticked = LinkedHashSet<String>()
            val requested = selectedBySet[key]
            val joined = kept.members.toMutableSet()
            others.forEach { other ->
                if ((requested == null || other.groupId in requested) && !conflicts(other.members, joined, rejected)) {
                    ticked += other.groupId
                    joined += other.members
                }
            }
            val blocked = others.filter { it.groupId !in ticked && conflicts(it.members, joined, rejected) }
                .mapTo(LinkedHashSet()) { it.groupId }
            val shown = members.map { it.label }.firstOrNull { LibraryGroupSuggestionPlanner.normalize(it) == name }
                ?: members.flatMap { it.names }.first { LibraryGroupSuggestionPlanner.normalize(it) == name }
            SameNameSet(
                key = key,
                name = shown,
                sameTitle = members.all { LibraryGroupSuggestionPlanner.normalize(it.label) == name },
                kept = kept,
                others = others,
                ticked = ticked,
                blocked = blocked,
            )
        }.sortedWith(compareByDescending<SameNameSet> { it.sameTitle }.thenBy { it.name.lowercase(Locale.ROOT) })
        val (apart, open) = planned.partition { it.key in keptApart }
        return Plan(open, apart)
    }

    data class Plan(val sets: List<SameNameSet>, val keptApart: List<SameNameSet>) {
        /** Keep the original sets and their saved Keep apart keys intact when opened from a picker. */
        fun forPicker(candidateIds: Set<String>): Plan {
            fun relevant(set: SameNameSet): Boolean =
                set.kept.groupId in candidateIds && set.others.all { it.groupId in candidateIds }
            return Plan(sets.filter(::relevant), keptApart.filter(::relevant))
        }
    }

    /** True when the user marked a title in [joining] as not the same manga as a title in [existing]. */
    fun conflicts(
        joining: Collection<CrossSourceRecordKey>,
        existing: Collection<CrossSourceRecordKey>,
        rejected: Set<CrossSourceIdentityPair>,
    ): Boolean {
        if (rejected.isEmpty()) return false
        return joining.any { a -> existing.any { b -> a != b && CrossSourceIdentityDecisionPolicy.canonicalPair(a, b) in rejected } }
    }
}
// KMK <--
