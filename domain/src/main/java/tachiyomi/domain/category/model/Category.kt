package tachiyomi.domain.category.model

import java.io.Serializable

data class Category(
    val id: Long,
    val name: String,
    val order: Long,
    val flags: Long,
    // KMK -->
    val hidden: Boolean,
    /** The main category this one belongs to, or null for a main category. */
    val parentId: Long? = null,
    // KMK <--
) : Serializable {

    val isSystemCategory: Boolean = id == UNCATEGORIZED_ID

    companion object {
        const val UNCATEGORIZED_ID = 0L

        // KMK -->
        /** "Default" can't hold sub-categories, so its ID is free to mean "no main category". */
        const val NO_PARENT = 0L
        // KMK <--
    }
}
