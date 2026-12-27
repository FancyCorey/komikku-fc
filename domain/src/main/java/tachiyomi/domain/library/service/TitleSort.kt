package tachiyomi.domain.library.service

private val ARTICLES = listOf("the ", "an ", "a ")

/** KMK: this lowercase title without "the", "a" or "an" in front. A title that is only an article stays as it is. */
fun String.withoutLeadingArticle(): String {
    val article = ARTICLES.find { startsWith(it) } ?: return this
    return drop(article.length).trimStart().ifEmpty { this }
}
