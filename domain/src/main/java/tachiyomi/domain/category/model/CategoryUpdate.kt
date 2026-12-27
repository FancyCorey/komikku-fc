package tachiyomi.domain.category.model

data class CategoryUpdate(
    val id: Long,
    val name: String? = null,
    val order: Long? = null,
    val flags: Long? = null,
    // KMK -->
    val hidden: Boolean? = null,
    /** [Category.NO_PARENT] makes it a main category; null leaves it where it is. */
    val parentId: Long? = null,
    // KMK <--
)
