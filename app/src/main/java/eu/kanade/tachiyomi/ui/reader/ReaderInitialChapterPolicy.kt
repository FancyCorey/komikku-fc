package eu.kanade.tachiyomi.ui.reader

import tachiyomi.domain.chapter.model.Chapter

/**
 * Chooses the chapter used to start a reader session.
 *
 * A requested chapter can be hidden by a manga filter. Use the exact chapter when it still exists.
 * For a stale launch, fall back to the first visible chapter only when the caller allows it.
 */
internal object ReaderInitialChapterPolicy {
    fun selectChapter(
        visible: List<Chapter>,
        unfiltered: List<Chapter>,
        requestedId: Long,
        requireExact: Boolean,
    ): Chapter? =
        visible.firstOrNull { it.id == requestedId }
            ?: unfiltered.firstOrNull { it.id == requestedId }
            ?: visible.firstOrNull().takeUnless { requireExact }

    fun resolvePage(requestedId: Long, selectedId: Long, requestedPage: Int?, restoredPage: Int? = null): Int? {
        if (requestedId != selectedId) return null
        return restoredPage?.takeIf { it >= 0 } ?: requestedPage?.takeIf { it >= 0 }
    }

    fun resolveAlternatePage(requestedPage: Int, pageCount: Int): Int =
        requestedPage.takeIf { it in 0 until pageCount } ?: 0
}
