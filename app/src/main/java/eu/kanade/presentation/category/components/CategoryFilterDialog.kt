package eu.kanade.presentation.category.components

import androidx.compose.runtime.Composable
import eu.kanade.presentation.category.visualName
import eu.kanade.presentation.more.settings.widget.TriStateListDialog
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.category.model.Category
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource

// KMK -->
/** Chooses the categories a list shows and leaves out. Used by the filters of Library and History. */
@Composable
internal fun CategoryFilterDialog(
    categories: List<Category>,
    include: Preference<Set<String>>,
    exclude: Preference<Set<String>>,
    onDismissRequest: () -> Unit,
) {
    val included = include.get()
    val excluded = exclude.get()
    TriStateListDialog(
        title = stringResource(MR.strings.categories),
        message = stringResource(KMR.strings.pref_library_filter_categories_details),
        items = categories,
        initialChecked = categories.filter { it.id.toString() in included },
        initialInversed = categories.filter { it.id.toString() in excluded },
        itemLabel = { it.visualName },
        parentOf = { sub -> categories.find { it.id == sub.parentId } },
        onDismissRequest = onDismissRequest,
        onValueChanged = { newIncluded, newExcluded ->
            include.set(newIncluded.map { it.id.toString() }.toSet())
            exclude.set(newExcluded.map { it.id.toString() }.toSet())
            onDismissRequest()
        },
    )
}
// KMK <--
