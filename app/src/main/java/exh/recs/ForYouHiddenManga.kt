package exh.recs

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import tachiyomi.core.common.preference.Preference

/**
 * Manga the reader passed on in For You. This is not a rating: it changes no tag, score or list, and only leaves the manga
 * out of For You. Each row is the source id, the time and the address, kept by source identity like ratings.
 */
internal class ForYouHiddenManga(private val preference: Preference<Set<String>>) {

    data class Entry(val source: Long, val url: String, val hiddenAt: Long) {
        val key: MangaTasteKey get() = MangaTasteKey(source, url)
    }

    fun entries(): List<Entry> = preference.get().mapNotNull(::decode)

    fun changes(): Flow<Set<MangaTasteKey>> = preference.changes().map { rows -> rows.mapNotNullTo(HashSet()) { decode(it)?.key } }

    /** Returns the manga that were not hidden before, so Undo never shows one hidden earlier. */
    fun hide(keys: Collection<MangaTasteKey>, now: Long): Set<MangaTasteKey> = synchronized(lock) {
        val rows = preference.get()
        val added = keys.toSet() - rows.mapNotNullTo(HashSet()) { decode(it)?.key }
        if (added.isNotEmpty()) preference.set(rows + added.map { "${it.source}|$now|${it.url}" })
        added
    }

    fun show(keys: Set<MangaTasteKey>) = synchronized(lock) {
        val rows = preference.get()
        val kept = rows.filterNotTo(HashSet()) { decode(it)?.key in keys }
        if (kept.size != rows.size) preference.set(kept)
    }

    /** Puts rows back with their original time after Undo. */
    fun restore(entries: List<Entry>) = synchronized(lock) {
        val present = preference.get()
        val keys = present.mapNotNullTo(HashSet()) { decode(it)?.key }
        val missing = entries.filter { it.key !in keys }
        if (missing.isNotEmpty()) preference.set(present + missing.map { "${it.source}|${it.hiddenAt}|${it.url}" })
    }

    private fun decode(row: String): Entry? {
        val parts = row.split('|', limit = 3)
        if (parts.size != 3 || parts[2].isEmpty()) return null
        return Entry(parts[0].toLongOrNull() ?: return null, parts[2], parts[1].toLongOrNull() ?: return null)
    }

    private companion object {
        val lock = Any()
    }
}
