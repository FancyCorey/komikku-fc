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
        val hasUserChoice: Boolean = false,
    ) {
        val mergeIds: Set<String> get() = ticked + kept.groupId

        /** Exact displayed titles take priority over aliases in a batch. */
        val sameDisplayTitle: Boolean
            get() = sameTitle && titleKey(listOf(kept) + others) != null

        fun isKeptApart(keys: Set<String>): Boolean {
            val separation = keys.map { it.split(',').toSet() }
            return !preservesKeptApart(mergeIds, kept.groupId, separation)
        }
    }

    data class TitleSelection(val keep: String, val checked: Set<String>)

    /** A stable key across membership changes, only for groups with identical display titles. */
    fun titleKey(groups: List<GroupFacts>): String? =
        groups.map { it.label.trim().lowercase(Locale.ROOT) }.distinct().singleOrNull()?.takeIf { it.isNotEmpty() }

    fun setKey(groupIds: Collection<String>): String = groupIds.sorted().joinToString(",")

    internal fun sharedNames(groups: List<GroupFacts>): List<Pair<String, Set<String>>> {
        val byName = HashMap<String, MutableSet<String>>()
        for (group in groups) {
            for (raw in group.names) {
                val name = LibraryGroupSuggestionPlanner.normalize(raw)
                if (name.isNotEmpty()) byName.getOrPut(name) { LinkedHashSet() } += group.groupId
            }
        }
        val aliases = byName.filterValues { it.size >= 2 }.map { it.key to it.value }
        // An edition with a matching alias must not hide other groups whose displayed titles match exactly.
        val titles = groups.groupBy { it.label.trim().lowercase(Locale.ROOT) }
            .filter { (title, matches) -> matches.size >= 2 && LibraryGroupSuggestionPlanner.normalize(title).isNotEmpty() }
            .map { (title, matches) -> LibraryGroupSuggestionPlanner.normalize(title) to matches.mapTo(LinkedHashSet()) { it.groupId } }
        return (titles + aliases).distinct()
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
        titleSelections: Map<String, TitleSelection> = emptyMap(),
    ): Plan {
        val byName = sharedNames(groups)
        val facts = groups.associateBy { it.groupId }
        // one set per distinct group set, found by any of the names its groups share
        val namesByKey = LinkedHashMap<String, MutableList<String>>()
        val idsByKey = HashMap<String, Set<String>>()
        byName.sortedBy { it.first }.forEach { (name, ids) ->
            val key = setKey(ids)
            namesByKey.getOrPut(key) { mutableListOf() } += name
            idsByKey[key] = ids
        }
        val planned = namesByKey.map { (key, names) ->
            val members = idsByKey.getValue(key).map(facts::getValue)
            val labels = members.map { LibraryGroupSuggestionPlanner.normalize(it.label) }
            // the name shown is a group's own title when one of the shared names is
            val name = names.firstOrNull { it in labels } ?: names.first()
            val selection = titleKey(members)?.let(titleSelections::get)
            val kept = (selection?.keep ?: keepOverride[key])?.let(facts::get)?.takeIf { it in members } ?: members.sortedWith(keepOrder).first()
            val others = members.filter { it != kept }.sortedWith(keepOrder)
            val ticked = LinkedHashSet<String>()
            val requested = when {
                selection == null -> selectedBySet[key]
                kept.groupId == selection.keep -> selection.checked
                else -> emptySet()
            }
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
                hasUserChoice = requested != null || key in keepOverride,
            )
        }.sortedWith(compareByDescending<SameNameSet> { it.sameTitle }.thenBy { it.name.lowercase(Locale.ROOT) })
        val saved = keptApart.sorted().mapNotNull { key ->
            val ids = key.split(',').toSet()
            if (ids.size < 2 || ids.none { it in facts }) return@mapNotNull null
            // Keep the original decision actionable even when a new group enlarges its matching set.
            val context = idsByKey[key] ?: idsByKey.values.filter { it.containsAll(ids) }.minByOrNull { it.size } ?: ids
            val numbers = groupNumbers(context)
            KeptApartRecord(key, ids.sorted().map { id -> SavedGroup(id, facts[id]?.label ?: id, numbers.getValue(id)) })
        }
        return Plan(planned.filterNot { it.key in keptApart }, saved)
    }

    data class SavedGroup(val id: String, val label: String, val number: Int)

    data class KeptApartRecord(val key: String, val groups: List<SavedGroup>)

    internal fun groupNumbers(ids: Collection<String>): Map<String, Int> =
        ids.sorted().mapIndexed { index, id -> id to index + 1 }.toMap()

    data class DirectBatch(val matches: List<SameNameSet>, val deferred: List<SameNameSet>)

    data class Plan(val sets: List<SameNameSet>, val keptApart: List<KeptApartRecord>) {
        /** Matches available on the cards, after applying checkboxes and saved separations. */
        fun reviewableSets(keptApartKeys: Set<String>): List<SameNameSet> =
            sets.filter { it.ticked.isNotEmpty() && !it.isKeptApart(keptApartKeys) }

        /** Freeze one pass: a write must never turn a second alias into consent to merge another title. */
        fun directBatch(keptApartKeys: Set<String>): DirectBatch {
            val edited = sets.filter { it.hasUserChoice }
            val excluded = edited.flatMapTo(HashSet()) { set -> set.others.map { it.groupId } - set.ticked }
            val destinations = edited.mapTo(HashSet()) { it.kept.groupId }
            val matches = mutableListOf<SameNameSet>()
            val deferred = mutableListOf<SameNameSet>()
            val eligible = reviewableSets(keptApartKeys).filter { set ->
                val compatible = set.mergeIds.none { it in excluded } && set.ticked.none { it in destinations }
                if (!compatible) deferred += set
                compatible
            }
            val ranked = collapseNestedMatches(eligible).groupBy { set ->
                when {
                    set.hasUserChoice -> 0
                    set.sameDisplayTitle -> 1
                    else -> 2
                }
            }
            val seen = HashSet<Pair<String, Set<String>>>()
            val reserved = HashSet<String>()
            for (tier in ranked.toSortedMap().values) {
                val candidates = tier.filter { seen.add(it.kept.groupId to it.ticked) }.filter { set ->
                    val ids = set.mergeIds
                    val compatible = ids.none { it in reserved }
                    if (!compatible) deferred += set
                    compatible
                }
                val uses = candidates.flatMap { it.mergeIds }.groupingBy { it }.eachCount()
                for (set in candidates) {
                    if (set.mergeIds.all { uses[it] == 1 }) matches += set else deferred += set
                }
                reserved += uses.keys
            }
            return DirectBatch(matches, deferred)
        }

        /** A title pair inside a larger match for the same work can be saved as one write. */
        private fun collapseNestedMatches(eligible: List<SameNameSet>): List<SameNameSet> {
            val uses = eligible.flatMap { it.mergeIds }.groupingBy { it }.eachCount()
            val covered = HashSet<String>()
            val byTitle = eligible.groupBy { it.kept.groupId to LibraryGroupSuggestionPlanner.normalize(it.name) }
            for (cards in byTitle.values) {
                if (cards.size < 2 || cards.any { it.hasUserChoice }) continue
                val largest = cards.maxBy { it.ticked.size }
                if (!cards.all { largest.ticked.containsAll(it.ticked) }) continue
                val withinTitle = cards.flatMap { it.mergeIds }.groupingBy { it }.eachCount()
                if (withinTitle.any { (id, count) -> uses[id] != count }) continue
                for (card in cards) if (card !== largest) covered += card.key
            }
            return eligible.filterNot { it.key in covered }
        }

        /** Keep the original sets and their saved Keep apart keys intact when opened from a picker. */
        fun forPicker(candidateIds: Set<String>): Plan {
            fun relevant(set: SameNameSet): Boolean =
                set.kept.groupId in candidateIds && set.others.all { it.groupId in candidateIds }
            val saved = keptApart.filter { record -> record.groups.all { it.id in candidateIds } }
            return Plan(sets.filter(::relevant), saved)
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
