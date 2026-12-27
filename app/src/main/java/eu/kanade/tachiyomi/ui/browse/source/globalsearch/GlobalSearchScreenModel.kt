package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import exh.recs.matching.SameMangaNames
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.GetMangaByUrlAndSourceId
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class GlobalSearchScreenModel(
    initialQuery: String = "",
    initialExtensionFilter: String? = null,
    returnSelection: Boolean = false,
    // KMK: a manga whose group's other names are searched too
    private val groupOf: Long? = null,
) : SearchScreenModel(
    initialState = State(
        searchQuery = initialQuery,
        sourceFilter = if (returnSelection) SourceFilter.All else SourceFilter.PinnedOnly,
    ),
    forceAllSources = returnSelection,
) {

    init {
        extensionFilter = initialExtensionFilter
        if (initialQuery.isNotBlank() || !initialExtensionFilter.isNullOrBlank()) {
            if (extensionFilter != null || returnSelection) {
                // we're going to use custom extension filter instead
                setSourceFilter(SourceFilter.All)
            }
            search()
        }

        // KMK -->
        shouldPinnedSourcesHidden()
        // KMK <--
    }

    // KMK -->
    /** Only for the manga's own title: a changed search looks for exactly what was typed. */
    override suspend fun otherNames(query: String): List<String> {
        val manga = groupOf?.let { Injekt.get<GetManga>().await(it) } ?: return emptyList()
        if (query != manga.title && query != manga.ogTitle) return emptyList()
        val links = Injekt.get<GetCrossSourceMangaLinks>()
        val group = links.awaitBySourceUrl(manga.source, manga.url)?.groupId ?: return emptyList()
        val getManga = Injekt.get<GetMangaByUrlAndSourceId>()
        val members = links.awaitByGroupId(group).mapNotNull { getManga.await(it.url, it.source) }
        return SameMangaNames.otherNames(manga, members).map { it.title }
    }

    private val sourceIdsByCategory: Map<String, Set<Long>> by lazy {
        Injekt.get<SourcePreferences>().sourcesTabSourcesInCategories.get()
            .mapNotNull { entry -> entry.substringBefore('|').toLongOrNull()?.let { entry.substringAfter('|') to it } }
            .groupBy({ it.first }, { it.second })
            .mapValues { it.value.toSet() }
    }

    /** The source categories with at least one source to search. None while only one extension is searched. */
    val sourceCategories: List<String> by lazy {
        if (!extensionFilter.isNullOrEmpty()) return@lazy emptyList()
        val enabled = super.getEnabledSources().mapTo(hashSetOf()) { it.id }
        sourceIdsByCategory.filterValues { ids -> ids.any { it in enabled } }.keys.sortedWith(String.CASE_INSENSITIVE_ORDER)
    }

    /** The Pinned chip stays while a source category without pinned sources is chosen. */
    override fun hasPinnedSources(): Boolean =
        if (state.value.sourceCategory == null) super.hasPinnedSources() else super.getEnabledSources().any { it.isPinned }
    // KMK <--

    override fun getEnabledSources(): List<Source> {
        // KMK -->
        state.value.sourceCategory?.let { category ->
            val ids = sourceIdsByCategory[category].orEmpty()
            return super.getEnabledSources().filter { it.id in ids }
        }
        // KMK <--
        return super.getEnabledSources()
            .filter {
                state.value.sourceFilter != SourceFilter.PinnedOnly || /* KMK --> */ it.isPinned /* KMK <-- */
            }
    }
}
