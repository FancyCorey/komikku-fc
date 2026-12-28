package eu.kanade.tachiyomi.ui.library

import tachiyomi.domain.category.model.Category

/** Structured predicates understood by the library search box. */
internal data class LibrarySearchQuery(
    val textQuery: String,
    val categories: List<Term> = emptyList(),
    val trackers: List<Term> = emptyList(),
    val statuses: List<Term> = emptyList(),
) {
    internal data class Term(val value: String, val excluded: Boolean)

    val requiresLocalTrackingLookup: Boolean
        get() = trackers.isNotEmpty() || statuses.isNotEmpty()

    companion object {
        private val predicate = Regex(
            "(?<!\\S)(-?)(category|cat|tracker|track|status|state):(?:\"([^\"]+)\"|(\\S+))",
            RegexOption.IGNORE_CASE,
        )

        fun parse(query: String): LibrarySearchQuery {
            val categories = mutableListOf<Term>()
            val trackers = mutableListOf<Term>()
            val statuses = mutableListOf<Term>()
            val ranges = mutableListOf<IntRange>()

            predicate.findAll(query).forEach { match ->
                val term = Term(
                    value = match.groups[3]?.value ?: match.groups[4]!!.value,
                    excluded = match.groups[1]?.value == "-",
                )
                when (match.groups[2]!!.value.lowercase()) {
                    "category", "cat" -> categories += term
                    "tracker", "track" -> trackers += term
                    "status", "state" -> statuses += term
                }
                ranges += match.range
            }

            val textQuery = ranges.asReversed().fold(query) { remaining, range ->
                remaining.removeRange(range)
            }.trim().replace(Regex("\\s+"), " ")
            return LibrarySearchQuery(textQuery, categories, trackers, statuses)
        }

        fun matchesCategories(
            terms: List<Term>,
            mangaCategoryIds: List<Long>,
            categoryPaths: Map<Long, List<String>>,
        ): Boolean = matchesTerms(terms) { term ->
            val wanted = normalize(term.value)
            mangaCategoryIds.any { categoryId ->
                val path = categoryPaths[categoryId].orEmpty()
                path.any { normalize(it) == wanted } || normalize(path.joinToString("/")) == wanted
            }
        }

        fun categoryPaths(categories: List<Category>): Map<Long, List<String>> {
            val byId = categories.associateBy { it.id }
            return categories.associate { category ->
                val names = mutableListOf<String>()
                val seen = mutableSetOf<Long>()
                var current: Category? = category
                while (current != null && seen.add(current.id)) {
                    names += current.name
                    current = current.parentId?.let(byId::get)
                }
                category.id to names.asReversed()
            }
        }

        fun matchesStatuses(
            terms: List<Term>,
            externalStatuses: Set<String>,
            localStatus: String?,
        ): Boolean = matchesTerms(terms) { term ->
            val wanted = statusAliases(term.value)
            externalStatuses.any { normalize(it) in wanted } ||
                (localStatus != null && normalize(localStatus) in wanted)
        }

        fun matchesTrackers(
            terms: List<Term>,
            externalTrackers: Set<String>,
            hasLocalTracking: Boolean,
        ): Boolean = matchesTerms(terms) { term ->
            val wanted = normalize(term.value)
            (hasLocalTracking && LOCAL_ALIASES.any { it == wanted || it.contains(wanted) }) ||
                externalTrackers.any { normalize(it).contains(wanted) }
        }

        private fun matchesTerms(terms: List<Term>, matches: (Term) -> Boolean): Boolean =
            terms.all { term -> matches(term) != term.excluded }

        private fun normalize(value: String): String = value.trim().lowercase().replace('_', '-')

        private fun statusAliases(value: String): Set<String> = when (normalize(value).replace('-', ' ')) {
            "reading", "in progress", "current" -> setOf("reading", "in-progress", "in progress", "current")
            "planned", "plan to read", "ptw" -> setOf("planned", "plan-to-read", "plan to read", "ptw")
            "completed", "complete", "finished" -> setOf("completed", "complete", "finished")
            "on hold", "hold" -> setOf("on-hold", "on hold", "hold")
            "dropped" -> setOf("dropped")
            else -> setOf(normalize(value))
        }

        private val LOCAL_ALIASES = setOf("local", "local-tracking", "localtracking", "device", "on-device")
    }
}
