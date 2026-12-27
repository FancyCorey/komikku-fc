package tachiyomi.domain.category.model

import tachiyomi.core.common.preference.Preference

/** KMK: choices made per category are kept as one set of category IDs per option. */
internal fun <T> Map<T, Preference<Set<String>>>.chosenBy(categoryId: Long): T? =
    entries.find { categoryId.toString() in it.value.get() }?.key

/** Null takes the choice back. */
internal fun <T> Map<T, Preference<Set<String>>>.choose(categoryId: Long, chosen: T?) {
    val id = categoryId.toString()
    forEach { (option, preference) ->
        val ids = preference.get()
        val updated = if (option == chosen) ids + id else ids - id
        if (updated != ids) preference.set(updated)
    }
}
