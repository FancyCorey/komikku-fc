package exh.recs.links

import eu.kanade.domain.source.service.SourcePreferences
import kotlinx.coroutines.CancellationException
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK v0.9.0 -->
/**
 * What the "Tidy up" card on Manga groups offers: library manga that match a group by name, and names used by more than one group.
 * Uses the same matching rules as the review screens, so the numbers agree with what they list.
 */
internal data class ManageGroupTidyCounts(
    /** Ungrouped library manga with exactly one group of the same name. */
    val sureMatches: Int,
    /** Ungrouped library manga with a similar name, or several groups of the same name. */
    val possibleMatches: Int,
    /** Sets of groups that share a name, not counting the sets the user kept apart. */
    val sameNameSets: Int,
) {
    val libraryMatches: Int get() = sureMatches + possibleMatches
    val isEmpty: Boolean get() = libraryMatches == 0 && sameNameSets == 0
}

internal class ManageGroupTidyCountsLoader(
    private val links: GetCrossSourceMangaLinks = Injekt.get(),
    private val mangas: MangaRepository = Injekt.get(),
    private val preferences: SourcePreferences = Injekt.get(),
) {
    suspend fun load(): ManageGroupTidyCounts = withIOContext {
        val all = links.awaitAll()
        if (all.isEmpty()) return@withIOContext ManageGroupTidyCounts(0, 0, 0)
        val wanted = all.mapTo(HashSet()) { it.source to it.url }
        val members = HashMap<Pair<Long, String>, Manga>()
        for (source in all.map { it.source }.distinct()) {
            try {
                mangas.getMangaBySourceId(source).forEach { manga ->
                    val key = manga.source to manga.url
                    if (key in wanted) members[key] = manga
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A source whose rows cannot be read still counts by its saved link titles.
            }
        }
        val byGroup = all.groupBy { it.groupId }
        val names = byGroup.map { (groupId, groupLinks) ->
            val titles = groupLinks.flatMap { link ->
                val manga = members[link.source to link.url]
                listOfNotNull(link.title, manga?.title, manga?.ogTitle)
            }.filter { it.isNotBlank() }.toSet()
            LibraryGroupSuggestionPlanner.GroupNames(groupId, titles.firstOrNull() ?: groupId, titles)
        }
        val candidates = mangas.getFavorites().filterNot { (it.source to it.url) in wanted }
        val suggestions = LibraryGroupSuggestionPlanner.plan(candidates, names)
        val sure = suggestions.count {
            it.confidence == LibraryGroupSuggestionPlanner.Confidence.EXACT && it.target is LibraryGroupSuggestionPlanner.Target.Group
        }
        val namesById = names.associateBy { it.groupId }
        val sets = countSameNameSets(byGroup, namesById, preferences)
        ManageGroupTidyCounts(sure, suggestions.size - sure, sets)
    }
}

/** Sets of groups that share a name, without the sets the user kept apart. */
internal fun countSameNameSets(
    linksByGroup: Map<String, List<CrossSourceMangaLink>>,
    namesByGroup: Map<String, LibraryGroupSuggestionPlanner.GroupNames>,
    preferences: SourcePreferences,
): Int {
    val facts = linksByGroup.map { (groupId, groupLinks) ->
        val known = namesByGroup.getValue(groupId)
        SameNameGroupPlanner.GroupFacts(
            groupId = groupId,
            label = known.label,
            names = known.names,
            members = groupLinks.map { CrossSourceRecordKey(it.source, it.url) },
            ratedVersions = 0,
            tracked = false,
            createdAt = groupLinks.minOf { it.createdAt },
        )
    }
    return SameNameGroupPlanner.plan(facts, emptySet(), preferences.sameNameGroupsKeptApart().get()).sets.size
}
// KMK <--
