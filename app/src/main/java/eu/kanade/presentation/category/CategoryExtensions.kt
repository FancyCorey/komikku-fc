package eu.kanade.presentation.category

import android.content.Context
import androidx.compose.runtime.Composable
import eu.kanade.tachiyomi.R
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.domain.category.model.Category
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

val Category.visualName: String
    @Composable
    get() = when {
        isSystemCategory -> stringResource(MR.strings.label_default)
        else -> name
    }

// KMK -->
/** "Manga › Reading" for a sub-category, for lists that can't set it in under its main category. */
fun Category.pathName(categories: List<Category>, context: Context): String {
    val main = categories.find { it.id == parentId } ?: return visualName(context)
    return context.getString(R.string.sub_categories_path, main.visualName(context), name)
}
// KMK <--

fun Category.visualName(context: Context): String =
    when {
        isSystemCategory -> context.stringResource(MR.strings.label_default)
        else -> name
    }
