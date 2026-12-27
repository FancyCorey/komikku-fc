package eu.kanade.tachiyomi.data.backup.restore.restorers

import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.matchCategories
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.orderUpdates
import tachiyomi.domain.library.service.LibraryPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class CategoriesRestorer(
    private val handler: DatabaseHandler = Injekt.get(),
    private val getCategories: GetCategories = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    // KMK -->
    private val isSync: Boolean = false,
    // KMK <--
) {

    suspend operator fun invoke(backupCategories: List<BackupCategory>) {
        if (backupCategories.isNotEmpty()) {
            val dbCategories = getCategories.await()
            var nextOrder = dbCategories.maxOfOrNull { it.order }?.plus(1) ?: 0

            // KMK -->
            val matches = matchCategories(backupCategories, dbCategories, isSync)
            val restoredMains = mutableMapOf<String, Category>()
            // Main categories first, so that their sub-categories have somewhere to go
            val categories = backupCategories
                .sortedWith(compareBy({ !it.parent.isNullOrEmpty() }, { it.order }))
                .map { backupCategory ->
                    val main = backupCategory.parent?.takeIf { it.isNotEmpty() }?.let(restoredMains::get)
                        // Two levels only
                        ?.takeIf { it.parentId == null }
                    val dbCategory = matches[backupCategory]
                    val category = if (dbCategory != null) {
                        val parentId = when {
                            main != null -> main.id
                            // Only a merge with this device can say that it is a main category now
                            isSync && backupCategory.parent?.isEmpty() == true -> null
                            else -> dbCategory.parentId
                        }
                        if (parentId != dbCategory.parentId) {
                            handler.await {
                                categoriesQueries.update(
                                    categoryId = dbCategory.id,
                                    name = null,
                                    order = null,
                                    flags = null,
                                    hidden = null,
                                    parentId = parentId ?: Category.NO_PARENT,
                                )
                            }
                        }
                        dbCategory.copy(parentId = parentId)
                    } else {
                        val order = nextOrder++
                        handler.awaitOneExecutable(inTransaction = true) {
                            categoriesQueries.insert(
                                backupCategory.name,
                                order,
                                backupCategory.flags,
                                hidden = if (backupCategory.hidden) 1L else 0L,
                                parentId = main?.id ?: Category.NO_PARENT,
                            )
                            categoriesQueries.selectLastInsertedRowId()
                        }
                            .let { id -> backupCategory.toCategory(id).copy(order = order, parentId = main?.id) }
                    }
                    if (backupCategory.parent.isNullOrEmpty()) restoredMains[backupCategory.name] = category
                    category
                }

            // A new sub-category goes right after its main category, not at the end of the list.
            val arranged = getCategories.await()
            if (arranged.any { it.parentId != null }) {
                handler.await(inTransaction = true) {
                    arranged.orderUpdates().forEach { update ->
                        categoriesQueries.update(
                            categoryId = update.id,
                            name = null,
                            order = update.order,
                            flags = null,
                            hidden = null,
                            parentId = null,
                        )
                    }
                }
            }
            // KMK <--

            libraryPreferences.categorizedDisplaySettings.set(
                (dbCategories + categories)
                    // KMK: a sub-category uses the settings of its main category
                    .filter { it.parentId == null }
                    .distinctBy { it.flags }
                    .size > 1,
            )
        }
    }
}
