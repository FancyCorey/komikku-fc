package exh.recs.sources

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import tachiyomi.domain.taste.interactor.resolveRecommendationTagGroup
import tachiyomi.domain.taste.model.normalizeTag

// KMK -->
/**
 * Maps a list of genre strings to a source's [FilterList], enabling the closest matching
 * filter entries and returning any unmatched genres as a plain-text query fallback.
 *
 * Matching priority per genre:
 * 1. [Filter.Group] children of type [Filter.TriState] (set to STATE_INCLUDE)
 * 2. [Filter.Group] children of type [Filter.CheckBox] (set to true)
 * 3. [Filter.Select] values (set to matching index)
 * 4. [Filter.AutoComplete] values (appended to state list)
 * 5. Unmatched → appended to [SearchParams.textQuery], space-separated
 *
 * With an effective alias map, source labels are matched by their canonical scoring group.
 * Callers using the default map retain the existing positive search hints.
 *
 * When [forceTextOnly] is true, no filters are mutated and the genres (plus first alias) become
 * the text query — useful for text-only query strategy plans.
 *
 * Normalization: lowercased, non-alphanumeric chars replaced with spaces, consecutive spaces
 * collapsed. "Sci-Fi" and "sci fi" are treated as identical.
 */
internal object GenreFilterMapper {

    // Select filters are also commonly used for status, ordering, language, and format. Only
    // selectors whose own label identifies a genre-like field may be changed here; an unknown
    // label remains eligible for the text-query fallback instead of being guessed as a genre.
    private val genreSelectNames = setOf(
        "genre",
        "genres",
        "tag",
        "tags",
        "category",
        "categories",
        "theme",
        "themes",
    )

    data class SearchParams(
        val filters: FilterList,
        val textQuery: String,
        val matchedGenres: List<String> = emptyList(),
    )

    /**
     * Small universal synonym map: normalizedGroupKey -> candidate label strings.
     * Keep this list short and universal — do not add source-specific aliases here.
     */
    // Keys must be in normalizeTag() form (lowercase, underscores/dashes → spaces).
    // "girls_love".normalizeTag() == "girls love", so keys here use spaces not underscores.
    val BUILT_IN_SYNONYMS: Map<String, List<String>> = mapOf(
        "girls love" to listOf("Girls Love", "Yuri", "GL", "Shoujo Ai"),
        "boys love" to listOf("Boys Love", "Yaoi", "BL", "Shounen Ai"),
        "sci fi" to listOf("Sci-Fi", "Sci Fi", "Science Fiction"),
        "isekai" to listOf("Isekai", "Another World"),
        "martial arts" to listOf("Martial Arts", "Wuxia", "Murim"),
        // Common source spelling variant; keep the canonical focus group as "fantasy".
        "fantasy" to listOf("Fantasy", "Fantacy"),
        "reincarnation" to listOf("Reincarnation", "Reborn"),
        "regression" to listOf("Regression", "Second Chance", "Returner"),
    )

    /**
     * @param aliasCandidates alternate search labels by group key.
     * @param aliasMap effective scoring aliases from buildRecommendationTagAliasMap.
     * @param forceTextOnly skip filter mutation and return a text-only query.
     * @param blockedGenres genres to push as TriState STATE_EXCLUDE when a source supports it.
     *   Post-fetch filtering always remains as the fallback — this is query-time best-effort only.
     */
    // KMK --> v0.7.0: Phase 7 — blockedGenres
    fun buildSearch(
        filterList: FilterList,
        desiredGenres: List<String>,
        aliasCandidates: Map<String, List<String>> = emptyMap(),
        forceTextOnly: Boolean = false,
        blockedGenres: List<String> = emptyList(),
        aliasMap: Map<String, String> = emptyMap(),
        // Manga and group suggestions only. For You and source evaluation retain mixed searches.
        suggestionLimit: Int? = null,
    ): SearchParams {
        val legacyHints = aliasMap.isEmpty()
        val canonicalKeys = aliasMap.values.toSet()

        // Profile group keys can be opaque. Source labels always go through the raw-tag resolver.
        fun groupKey(tag: String): String? =
            if (tag.isNotBlank() && tag in canonicalKeys) tag else resolveRecommendationTagGroup(tag, aliasMap)

        fun hints(group: String): List<String> = aliasCandidates[group].orEmpty() + BUILT_IN_SYNONYMS[group].orEmpty()

        val blockedKeys = blockedGenres.mapNotNull(::groupKey).toSet()
        val desiredGroups = desiredGenres.mapNotNull { genre ->
            val group = groupKey(genre)
            if (group == null || group in blockedKeys) null else genre to group
        }
        if (forceTextOnly) {
            val text = desiredGroups.flatMap { (genre, group) ->
                val hintKey = if (legacyHints) genre.normalize() else group
                val extra = hints(hintKey).firstOrNull()?.takeIf { label ->
                    val labelGroup = resolveRecommendationTagGroup(label, aliasMap)
                    labelGroup != null && labelGroup !in blockedKeys && (legacyHints || labelGroup == group)
                }
                listOfNotNull(genre, extra)
            }.distinct().take(6).joinToString(" ")
            return SearchParams(filters = filterList, textQuery = text)
        }

        val unmapped = mutableListOf<String>()

        val included = mutableListOf<String>()
        val usedFilters = mutableListOf<Filter<*>>()
        tags@ for ((genre, group) in desiredGroups) {
            if (suggestionLimit != null && included.size >= suggestionLimit) break
            val hintLabels = if (legacyHints) hints(genre.normalize()).map { it.normalize() }.toSet() else emptySet()
            fun matches(label: String): Boolean {
                val labelGroup = resolveRecommendationTagGroup(label, aliasMap) ?: return false
                return labelGroup !in blockedKeys && (labelGroup == group || label.normalize() in hintLabels)
            }

            var matched = false

            outer@ for (filter in filterList) {
                when (filter) {
                    is Filter.Group<*> -> {
                        for (child in filter.state) {
                            if (suggestionLimit != null && usedFilters.any { it === child }) continue
                            when (child) {
                                is Filter.TriState -> if (matches(child.name)) {
                                    if (child.state == Filter.TriState.STATE_EXCLUDE) {
                                        if (suggestionLimit != null) continue@tags
                                        matched = true
                                        break@outer
                                    }
                                    child.state = Filter.TriState.STATE_INCLUDE
                                    if (suggestionLimit != null) usedFilters.add(child)
                                    matched = true
                                    break@outer
                                }
                                is Filter.CheckBox -> if (matches(child.name)) {
                                    child.state = true
                                    if (suggestionLimit != null) usedFilters.add(child)
                                    matched = true
                                    break@outer
                                }
                            }
                        }
                    }
                    is Filter.Select<*> -> {
                        if (suggestionLimit != null && usedFilters.any { it === filter }) continue
                        val selectName = filter.name.normalize()
                        if (selectName.split(" ").any { it in genreSelectNames }) {
                            val idx = filter.values.indexOfFirst { matches(it.toString()) }
                            if (idx >= 0) {
                                filter.state = idx
                                if (suggestionLimit != null) usedFilters.add(filter)
                                matched = true
                                break@outer
                            }
                        }
                    }
                    is Filter.AutoComplete -> {
                        val matchedValue = filter.values.firstOrNull { matches(it) }
                        if (matchedValue != null && matchedValue !in filter.state) {
                            filter.state = filter.state + matchedValue
                            matched = true
                            break@outer
                        }
                    }
                    else -> {}
                }
            }

            if (!matched) {
                unmapped.add(genre)
            } else if (suggestionLimit != null) {
                included.add(genre)
            }
        }

        // KMK --> v0.7.0: Phase 7 — push blocked genres as exclusion filters where safe
        for (blocked in blockedKeys) {
            outer@ for (filter in filterList) {
                if (filter is Filter.Group<*>) {
                    for (child in filter.state) {
                        if (child is Filter.TriState && resolveRecommendationTagGroup(child.name, aliasMap) == blocked) {
                            child.state = Filter.TriState.STATE_EXCLUDE
                            break@outer
                        }
                    }
                }
            }
        }
        // KMK <--

        return SearchParams(
            filters = filterList,
            textQuery = when {
                suggestionLimit == null -> unmapped.joinToString(" ")
                included.isNotEmpty() -> ""
                else -> unmapped.firstOrNull().orEmpty()
            },
            matchedGenres = included,
        )
    }

    // Delegates to the shared normalizeTag() in tachiyomi.domain.taste.model so all normalization
    // in genre filter mapping, scoring, and cache-key generation is identical.
    internal fun String.normalize(): String = normalizeTag()
}
// KMK <--
