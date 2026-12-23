package exh.download

import tachiyomi.domain.download.service.DownloadPreferences

// KMK -->

/** Chapters saved by preloading while reading online. Only these are deleted after reading, whatever the delete settings say. */
object TemporaryPreloads {
    /** Keeps the list from growing without bound when preloaded chapters are never read. */
    const val MAX_REMEMBERED = 500

    @Synchronized
    fun add(preferences: DownloadPreferences, chapterIds: Collection<Long>) {
        if (chapterIds.isEmpty()) return
        val pref = preferences.temporaryPreloadedChapterIds
        pref.set(added(pref.get(), chapterIds))
    }

    /** Removes [chapterId] and reports whether it was a preload, so the caller deletes it once. */
    @Synchronized
    fun take(preferences: DownloadPreferences, chapterId: Long): Boolean {
        val pref = preferences.temporaryPreloadedChapterIds
        val current = pref.get()
        val key = chapterId.toString()
        if (key !in current) return false
        pref.set(current - key)
        return true
    }

    fun isMarked(preferences: DownloadPreferences, chapterId: Long): Boolean =
        chapterId.toString() in preferences.temporaryPreloadedChapterIds.get()

    /** A chapter downloaded by hand, or whose preload was cancelled, is no longer a preload: its download stays. */
    @Synchronized
    fun forget(preferences: DownloadPreferences, chapterIds: Collection<Long>) {
        if (chapterIds.isEmpty()) return
        val pref = preferences.temporaryPreloadedChapterIds
        val current = pref.get()
        val remaining = current - chapterIds.mapTo(hashSetOf()) { it.toString() }
        if (remaining.size != current.size) pref.set(remaining)
    }

    internal fun added(current: Set<String>, chapterIds: Collection<Long>): Set<String> {
        val merged = LinkedHashSet(current).apply { chapterIds.forEach { add(it.toString()) } }
        return if (merged.size <= MAX_REMEMBERED) merged else merged.toList().takeLast(MAX_REMEMBERED).toSet()
    }
}

// KMK <--
