package tachiyomi.domain.category.interactor

import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.choose
import tachiyomi.domain.category.model.chosenBy
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences

/**
 * KMK: a sub-category that made no choice of its own follows its main category. When it becomes a main category
 * itself, write down the choice it was following, so its manga keep updating and downloading as before.
 */
internal class FollowedCategoryChoices(
    private val libraryPreferences: LibraryPreferences,
    private val downloadPreferences: DownloadPreferences,
) {
    fun keep(main: Category, subCategories: List<Category>) {
        val ids = subCategories.map { it.id.toString() }
        keep(main, ids, libraryPreferences.updateCategories, libraryPreferences.updateCategoriesExclude)
        keep(
            main,
            ids,
            downloadPreferences.downloadNewChapterCategories,
            downloadPreferences.downloadNewChapterCategoriesExclude,
        )
        keep(main, ids, null, downloadPreferences.removeExcludeCategories)
        keep(main, ids, libraryPreferences.historyCategoriesInclude, libraryPreferences.historyCategoriesExclude)
        // The library filter shows what is in every included category at once, so only its exclusions carry over.
        keep(main, ids, null, libraryPreferences.filterCategoriesExclude, libraryPreferences.filterCategoriesInclude)
        keep(main, subCategories, libraryPreferences.categoriesByUpdateInterval)
        keep(main, subCategories, libraryPreferences.categoriesByReadingMode)
    }

    private fun <T : Any> keep(main: Category, subCategories: List<Category>, options: Map<T, Preference<Set<String>>>) {
        val chosen = options.chosenBy(main.id) ?: return
        subCategories.filter { options.chosenBy(it.id) == null }.forEach { options.choose(it.id, chosen) }
    }

    private fun keep(
        main: Category,
        subCategoryIds: List<String>,
        include: Preference<Set<String>>?,
        exclude: Preference<Set<String>>,
        otherChoice: Preference<Set<String>>? = include,
    ) {
        val chosen = exclude.get() + otherChoice?.get().orEmpty()
        val followers = subCategoryIds.filter { it !in chosen }
        if (followers.isEmpty()) return
        listOfNotNull(include, exclude).forEach { preference ->
            val ids = preference.get()
            if (main.id.toString() in ids) preference.set(ids + followers)
        }
    }
}
