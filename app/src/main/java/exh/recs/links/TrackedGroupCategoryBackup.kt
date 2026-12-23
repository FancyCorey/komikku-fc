package exh.recs.links

import android.content.Context
import eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceMangaLink
import eu.kanade.tachiyomi.data.backup.models.BackupGroupCategory
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks

internal object TrackedGroupCategoryBackup {
    fun capture(state: TrackedGroupCategories, links: List<BackupCrossSourceMangaLink>): List<BackupGroupCategory> {
        val included = links.mapTo(hashSetOf()) { it.groupId }
        val assignments = state.effectiveMembership
        return state.categories.map { category ->
            BackupGroupCategory(category.name, included.filter { category.id in assignments[it].orEmpty() }.sorted())
        }
    }

    suspend fun restore(
        context: Context,
        links: List<BackupCrossSourceMangaLink>,
        categories: List<BackupGroupCategory>,
        lookup: GetCrossSourceMangaLinks,
    ) {
        val current = lookup.awaitAll().associate { (it.source to it.url) to it.groupId }
        val store = TrackedGroupCategoryStore(TrackedGroupCategoryStore.preferences(context))
        store.update { merge(it, links, categories, current) }
    }

    fun merge(
        local: TrackedGroupCategories,
        links: List<BackupCrossSourceMangaLink>,
        categories: List<BackupGroupCategory>,
        current: Map<Pair<Long, String>, String>,
    ): TrackedGroupCategories {
        // Only map groups whose archived members still resolve together. Never guess from titles.
        val destinations = links.groupBy { it.groupId }.mapValues { (_, rows) ->
            rows.map { current[it.source to it.url] }.distinct().singleOrNull()
        }
        return categories.fold(local) { state, category ->
            val name = category.name.trim()
            val named = state.saveName(name)
            val match = named.categories.singleOrNull { it.name.equals(name, ignoreCase = true) } ?: return@fold state
            val existing = named.effectiveMembership
            val additions = category.groupIds.mapNotNull(destinations::get).filter { match.id !in existing[it].orEmpty() }
            if (additions.isEmpty()) named else named.assign(additions, match.id, true)
        }
    }
}
