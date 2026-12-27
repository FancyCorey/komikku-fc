package exh.recs.links

import tachiyomi.domain.manga.model.Manga
import java.text.Normalizer
import java.util.Locale

// KMK v0.8.25 -->
/**
 * Pure planner for "Group library automatically". For every library title that is not in a group yet it finds the group it
 * most likely belongs to, the way Migrate finds the equivalent of a title: same name first, then any other name used by a
 * member of a group, then close names for the user to choose from. It decides nothing by itself; every suggestion is applied
 * only after the user accepts it.
 */
object LibraryGroupSuggestionPlanner {

    private val combiningMarks = Regex("\\p{Mn}+")
    private val nonLettersOrNumbers = Regex("[^\\p{L}\\p{N}]+")

    /** Every name a group is known by: its members' titles as saved in the link and as they are in the library. */
    data class GroupNames(val groupId: String, val label: String, val names: Set<String>)

    enum class Confidence { EXACT, POSSIBLE }

    sealed interface Target {
        data class Group(val groupId: String, val label: String) : Target

        /** Several ungrouped titles with the same name; [clusterKey] is that normalized name. */
        data class NewGroup(val clusterKey: String, val partnerTitles: List<String>) : Target
    }

    data class Suggestion(
        val manga: Manga,
        val confidence: Confidence,
        /** What is pre-selected. Null when there are several equally good groups and the user has to choose. */
        val target: Target?,
        /** Other groups worth offering in "Change", best first. */
        val alternatives: List<Target.Group>,
    )

    fun normalize(title: String): String {
        val folded = Normalizer.normalize(title.lowercase(Locale.ROOT), Normalizer.Form.NFKD)
            .replace(combiningMarks, "")
        return folded.replace(nonLettersOrNumbers, " ").trim().removePrefix("the ").trim()
    }

    private fun tokens(normalized: String): Set<String> = normalized.split(' ').filter { it.length > 1 }.toSet()

    private val numberPattern = Regex("\\p{N}+")

    /** A normalized name with its numbers and words worked out once, so comparing many names stays quick. */
    internal class NameFeatures(val text: String) {
        val numbers: Set<String> = numberPattern.findAll(text).map { it.value.trimStart('0').ifEmpty { "0" } }.toSet()
        val tokens: Set<String> = tokens(text)
    }

    internal fun close(a: String, b: String): Boolean = close(NameFeatures(a), NameFeatures(b))

    private fun close(a: NameFeatures, b: NameFeatures): Boolean {
        if (a.text.isEmpty() || b.text.isEmpty() || a.text == b.text) return false
        // KMK v0.9.0: when both names carry numbers, different numbers mean different works ("Manga 0" and "Manga 11",
        // "Volume 3" and "Volume 5"). A name without a number can still be a possible match for a numbered one.
        if (a.numbers.isNotEmpty() && b.numbers.isNotEmpty() && a.numbers != b.numbers) return false
        if (minOf(a.text.length, b.text.length) >= PART && (a.text.contains(b.text) || b.text.contains(a.text))) return true
        if (a.tokens.size < 2 || b.tokens.size < 2) return false
        val shared = a.tokens.count { it in b.tokens }
        return shared.toDouble() / (a.tokens.size + b.tokens.size - shared) >= 0.6
    }

    /**
     * Finds the names that can be close to a given one, so a large library isn't compared with every group name. Two names
     * are only close when they share a word or when one holds the other, and then it also holds its first letters.
     */
    private class CloseNames(private val names: List<NameFeatures>) {
        private val byWord = HashMap<String, MutableList<Int>>()
        private val byStart = HashMap<Int, MutableList<Int>>()
        private val byPart = HashMap<Int, MutableList<Int>>()

        init {
            names.forEachIndexed { index, name ->
                name.tokens.forEach { byWord.getOrPut(it) { mutableListOf() } += index }
                val parts = parts(name.text)
                parts.firstOrNull()?.let { byStart.getOrPut(it) { mutableListOf() } += index }
                parts.toHashSet().forEach { byPart.getOrPut(it) { mutableListOf() } += index }
            }
        }

        /** Every run of [PART] letters as a number. Different runs may get the same one, so [close] still decides. */
        private fun parts(text: String): List<Int> = (0..text.length - PART).map { start ->
            var hash = 0
            for (i in start until start + PART) hash = hash * 31 + text[i].code
            hash
        }

        fun closeTo(name: NameFeatures): Set<Int> {
            val parts = parts(name.text)
            val possible = HashSet<Int>()
            name.tokens.forEach { possible += byWord[it].orEmpty() }
            parts.forEach { possible += byStart[it].orEmpty() }
            parts.firstOrNull()?.let { possible += byPart[it].orEmpty() }
            return possible.filterTo(HashSet()) { close(name, names[it]) }
        }
    }

    /** The shortest name that counts as part of another one. */
    private const val PART = 6

    fun plan(candidates: List<Manga>, groups: List<GroupNames>): List<Suggestion> {
        // KMK v0.9.0: names are prepared once and exact names are looked up, instead of re-reading every group name for
        // every library title; the matching rules are unchanged
        val normalizedGroups = groups.map { group ->
            group to group.names.map(::normalize).filter { it.isNotEmpty() }.distinct().map(::NameFeatures)
        }
        val groupsByExactName = HashMap<String, MutableList<GroupNames>>()
        normalizedGroups.forEach { (group, known) ->
            known.forEach { name -> groupsByExactName.getOrPut(name.text) { mutableListOf() }.let { if (group !in it) it += group } }
        }
        val groupOfName = normalizedGroups.flatMapIndexed { index, (_, known) -> known.map { index } }
        val closeNames = CloseNames(normalizedGroups.flatMap { it.second })
        val clusters = candidates.groupBy { normalize(it.title) }.filterKeys { it.isNotEmpty() }
        val suggestions = candidates.mapNotNull { manga ->
            val names = setOf(normalize(manga.title), normalize(manga.ogTitle)).filter { it.isNotEmpty() }
            if (names.isEmpty()) return@mapNotNull null
            val exactIds = names.flatMap { groupsByExactName[it].orEmpty() }.mapTo(HashSet()) { it.groupId }
            // in group order, as before
            val exactGroups = if (exactIds.isEmpty()) emptyList() else normalizedGroups.map { it.first }.filter { it.groupId in exactIds }
            val cluster = clusters[normalize(manga.title)].orEmpty()
            val closeGroups = names.flatMapTo(sortedSetOf()) { name -> closeNames.closeTo(NameFeatures(name)).map(groupOfName::get) }
                .asSequence()
                .map { normalizedGroups[it].first }
                .filter { it.groupId !in exactIds }
                .take(4)
                .toList()
            fun asTarget(group: GroupNames) = Target.Group(group.groupId, group.label)
            when {
                exactGroups.size == 1 -> Suggestion(
                    manga,
                    Confidence.EXACT,
                    asTarget(exactGroups.single()),
                    closeGroups.take(3).map(::asTarget),
                )
                exactGroups.size > 1 -> Suggestion(
                    manga,
                    Confidence.POSSIBLE,
                    null,
                    (exactGroups + closeGroups).take(4).map(::asTarget),
                )
                cluster.size >= 2 -> Suggestion(
                    manga,
                    Confidence.EXACT,
                    Target.NewGroup(normalize(manga.title), cluster.filter { it !== manga }.map { it.title }),
                    closeGroups.take(3).map(::asTarget),
                )
                closeGroups.isNotEmpty() -> Suggestion(manga, Confidence.POSSIBLE, null, closeGroups.take(4).map(::asTarget))
                else -> null
            }
        }
        return suggestions.sortedWith(
            compareBy<Suggestion> { it.confidence }.thenBy { it.manga.title.lowercase(Locale.ROOT) },
        )
    }
}
// KMK <--
