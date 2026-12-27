package eu.kanade.tachiyomi.ui.category

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.category.CategoryScreen
import eu.kanade.presentation.category.components.CategoryDeleteDialog
import eu.kanade.presentation.category.components.CategoryDeleteWithSubsDialog
import eu.kanade.presentation.category.components.CategoryEditDialog
import eu.kanade.presentation.category.components.CategoryMoveIntoDialog
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.flow.collectLatest
import tachiyomi.core.common.i18n.pluralStringResource
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.domain.category.model.subCategoriesOf
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.screens.LoadingScreen

class CategoryScreen : Screen() {

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { CategoryScreenModel() }

        val state by screenModel.state.collectAsState()

        if (state is CategoryScreenState.Loading) {
            LoadingScreen()
            return
        }

        val successState = state as CategoryScreenState.Success
        val snackbarHostState = remember { SnackbarHostState() } // KMK

        CategoryScreen(
            state = successState,
            onClickCreate = { screenModel.showDialog(CategoryDialog.Create) },
            onClickRename = { screenModel.showDialog(CategoryDialog.Rename(it)) },
            onClickDelete = /* KMK --> */ screenModel::showDeleteDialog /* KMK <-- */,
            onChangeOrder = screenModel::changeOrder,
            // KMK -->
            onClickHide = screenModel::hideCategory,
            // KMK <--
            navigateUp = navigator::pop,
            snackbarHostState = snackbarHostState, // KMK
        )

        when (val dialog = successState.dialog) {
            null -> {}
            CategoryDialog.Create -> {
                // KMK -->
                CategoryEditDialog(
                    category = null,
                    categories = successState.categories,
                    onDismissRequest = screenModel::dismissDialog,
                    onConfirm = screenModel::createCategory,
                )
                // KMK <--
            }
            is CategoryDialog.Rename -> {
                // KMK -->
                CategoryEditDialog(
                    category = dialog.category,
                    categories = successState.categories,
                    onDismissRequest = screenModel::dismissDialog,
                    onConfirm = { name, parentId -> screenModel.editCategory(dialog.category, name, parentId) },
                    onMoveOthersIn = { screenModel.showDialog(CategoryDialog.MoveInto(dialog.category.id)) },
                    readingStatus = remember(dialog.category.id) { screenModel.readingStatusChoice(dialog.category) },
                    readingMode = remember(dialog.category.id) { screenModel.readingModeChoice(dialog.category) },
                    updateInterval = remember(dialog.category.id) { screenModel.updateIntervalChoice(dialog.category) },
                )
            }
            is CategoryDialog.MoveInto -> {
                successState.categories.find { it.id == dialog.categoryId }?.let { main ->
                    CategoryMoveIntoDialog(
                        main = main,
                        categories = successState.categories,
                        onDismissRequest = screenModel::dismissDialog,
                        onMove = { screenModel.moveInto(main, it) },
                    )
                }
                // KMK <--
            }
            is CategoryDialog.Delete -> {
                // KMK -->
                val category = dialog.category
                if (category.parentId != null || successState.categories.subCategoriesOf(category.id).isNotEmpty()) {
                    CategoryDeleteWithSubsDialog(
                        category = category,
                        categories = successState.categories,
                        mangaCount = dialog.mangaCount,
                        onDismissRequest = screenModel::dismissDialog,
                        onDelete = { screenModel.deleteCategory(category.id) },
                    )
                } else {
                    // KMK <--
                    CategoryDeleteDialog(
                        onDismissRequest = screenModel::dismissDialog,
                        onDelete = { screenModel.deleteCategory(dialog.category.id) },
                        category = dialog.category.name,
                    )
                }
            }
        }

        LaunchedEffect(Unit) {
            screenModel.events.collectLatest { event ->
                if (event is CategoryEvent.LocalizedMessage) {
                    context.toast(event.stringRes)
                }
                // KMK -->
                if (event is CategoryEvent.Filled) {
                    val result = snackbarHostState.showSnackbar(
                        message = context.pluralStringResource(KMR.plurals.category_status_added, event.count, event.count),
                        actionLabel = context.stringResource(MR.strings.action_undo),
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) event.undo()
                }
                // KMK <--
            }
        }
    }
}
