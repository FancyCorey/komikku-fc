package eu.kanade.tachiyomi.data.download

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Class used to keep a list of chapters for future deletion.
 *
 * @param context the application context.
 */
class DownloadPendingDeleter(
    context: Context,
    private val json: Json = Injekt.get(),
) {

    /**
     * Preferences used to store the list of chapters to delete.
     */
    private val preferences = context.getSharedPreferences("chapters_to_delete", Context.MODE_PRIVATE)

    /**
     * Last added chapter, used to avoid decoding from the preference too often.
     */
    private var lastAddedEntry: Entry? = null

    /**
     * Adds a list of chapters for future deletion.
     *
     * @param chapters the chapters to be deleted.
     * @param manga the manga of the chapters.
     * @param temporary KMK: chapters saved by preloading, deleted after reading whatever the delete settings say.
     * @param slots KMK: the "remove after read" setting they were queued under.
     */
    @Synchronized
    fun addChapters(chapters: List<Chapter>, manga: Manga, temporary: Boolean = false, slots: Int? = null) {
        val lastEntry = lastAddedEntry

        val newEntry = if (lastEntry != null && lastEntry.manga.id == manga.id) {
            // Append new chapters
            val newChapters = lastEntry.chapters.addUniqueById(chapters, temporary, slots)

            // If nothing changed, do nothing
            if (newChapters == lastEntry.chapters) return

            // Last entry matches the manga, reuse it to avoid decoding json from preferences
            lastEntry.copy(chapters = newChapters)
        } else {
            val existingEntry = preferences.getString(manga.id.toString(), null)
            if (existingEntry != null) {
                // Existing entry found on preferences, decode json and add the new chapter
                val savedEntry = json.decodeFromString<Entry>(existingEntry)

                // Append new chapters
                val newChapters = savedEntry.chapters.addUniqueById(chapters, temporary, slots)

                // If nothing changed, do nothing
                if (newChapters == savedEntry.chapters) return

                savedEntry.copy(chapters = newChapters)
            } else {
                // No entry has been found yet, create a new one
                Entry(chapters.map { it.toEntry(temporary, slots) }, manga.toEntry())
            }
        }

        // Save current state
        val json = json.encodeToString(newEntry)
        preferences.edit {
            putString(newEntry.manga.id.toString(), json)
        }
        lastAddedEntry = newEntry
    }

    /**
     * Returns the list of chapters to be deleted grouped by its manga.
     *
     * Note: the returned list of manga and chapters only contain basic information needed by the
     * downloader, so don't use them for anything else.
     */
    @Synchronized
    fun getPendingChapters(): Map<Manga, List<Chapter>> {
        return decodeAll().associate { (chapters, manga) ->
            manga.toModel() to chapters.map { it.toModel() }
        }
    }

    // KMK -->
    /** How each queued chapter was queued, by chapter id. */
    @Synchronized
    fun getQueueReasons(): Map<Long, QueueReason> =
        decodeAll().flatMap { it.chapters }.associate { it.id to it.reason() }

    /** How [chapter] is queued now, or null once it isn't (removed, or cancelled by a new download). */
    @Synchronized
    fun getQueueReason(chapter: Chapter, manga: Manga): QueueReason? {
        val value = preferences.getString(manga.id.toString(), null) ?: return null
        val entry = try {
            json.decodeFromString<Entry>(value)
        } catch (e: Exception) {
            return null
        }
        if (entry.manga.source != manga.source || entry.manga.url != manga.url) return null
        return entry.chapters.firstOrNull { it.id == chapter.id && it.url == chapter.url }?.reason()
    }

    /**
     * Acknowledges [chapter] only if it's still the queuing judged as [ifQueuedAs]: queued again differently, or
     * cancelled and queued anew meanwhile, it stays.
     */
    @Synchronized
    fun removeChapter(chapter: Chapter, manga: Manga, ifQueuedAs: QueueReason) {
        val key = manga.id.toString()
        val value = preferences.getString(key, null) ?: return
        val entry = try {
            json.decodeFromString<Entry>(value)
        } catch (e: Exception) {
            return
        }
        if (entry.manga.source != manga.source || entry.manga.url != manga.url) return
        val remaining = entry.chapters.filterNot {
            it.id == chapter.id && it.url == chapter.url && it.reason().let { now -> now == ifQueuedAs && now.token == ifQueuedAs.token }
        }
        if (remaining.size == entry.chapters.size) return
        val updated = entry.copy(chapters = remaining).takeIf { remaining.isNotEmpty() }
        preferences.edit {
            if (updated == null) remove(key) else putString(key, json.encodeToString(updated))
        }
        if (lastAddedEntry?.manga?.id == manga.id) lastAddedEntry = updated
    }

    /** [temporary]: a preload, deleted whatever the settings say; [slots]: the setting it was queued under (unknown for older entries). */
    data class QueueReason(val temporary: Boolean, val slots: Int?) {
        /** Tells this queuing from a later one of the same chapter; not part of equality. */
        var token: Long = 0L
            internal set
    }

    private fun ChapterEntry.reason() = QueueReason(temporary, slots).also { it.token = token }
    // KMK <--

    /** Acknowledge only the entries we processed. An enqueue may have added more in the meantime. */
    @Synchronized
    fun removeChapters(chapters: List<Chapter>, manga: Manga) {
        val key = manga.id.toString()
        val value = preferences.getString(key, null) ?: return
        val entry = json.decodeFromString<Entry>(value)
        if (entry.manga.source != manga.source || entry.manga.url != manga.url) return
        val processed = chapters.mapTo(hashSetOf()) { it.id to it.url }
        val remaining = entry.chapters.filterNot { (it.id to it.url) in processed }
        val updated = entry.copy(chapters = remaining).takeIf { remaining.isNotEmpty() }
        preferences.edit {
            if (updated == null) remove(key) else putString(key, json.encodeToString(updated))
        }
        if (lastAddedEntry?.manga?.id == manga.id) lastAddedEntry = updated
    }

    /**
     * Decodes all the chapters from preferences.
     */
    private fun decodeAll(): List<Entry> {
        return preferences.all.values.mapNotNull { rawEntry ->
            try {
                (rawEntry as? String)?.let { json.decodeFromString<Entry>(it) }
            } catch (e: Exception) {
                null
            }
        }
    }

    /**
     * Returns a copy of chapter entries ensuring no duplicates by chapter id.
     */
    private fun List<ChapterEntry>.addUniqueById(
        chapters: List<Chapter>,
        temporary: Boolean,
        slots: Int?,
    ): List<ChapterEntry> {
        val newList = toMutableList()
        for (chapter in chapters) {
            val index = newList.indexOfFirst { it.id == chapter.id }
            if (index == -1) {
                newList.add(chapter.toEntry(temporary, slots))
            } else {
                // KMK: queued again: a preload stays one; the latest setting counts for the rest.
                val existing = newList[index]
                newList[index] = existing.copy(
                    temporary = existing.temporary || temporary,
                    slots = if (temporary) existing.slots else slots ?: existing.slots,
                    // Now a preload's: queued by this version, which counts it only while it's still a preload.
                    token = if (temporary && !existing.temporary) nextQueueToken() else existing.token,
                )
            }
        }
        return newList
    }

    /**
     * Returns a manga entry from a manga model.
     */
    private fun Manga.toEntry() = MangaEntry(id, url, /* SY --> */ ogTitle /* SY <-- */, source)

    /**
     * Returns a chapter entry from a chapter model.
     */
    private fun Chapter.toEntry(temporary: Boolean, slots: Int?) =
        ChapterEntry(id, url, name, scanlator, temporary, slots.takeUnless { temporary }, nextQueueToken())

    /**
     * Returns a manga model from a manga entry.
     */
    private fun MangaEntry.toModel() = Manga.create().copy(
        url = url,
        // SY -->
        ogTitle = title,
        // SY <--
        source = source,
        id = id,
    )

    /**
     * Returns a chapter model from a chapter entry.
     */
    private fun ChapterEntry.toModel() = Chapter.create().copy(
        id = id,
        url = url,
        name = name,
        scanlator = scanlator,
    )

    /**
     * Class used to save an entry of chapters with their manga into preferences.
     */
    @Serializable
    private data class Entry(
        val chapters: List<ChapterEntry>,
        val manga: MangaEntry,
    )

    /**
     * Class used to save an entry for a chapter into preferences.
     */
    @Serializable
    private data class ChapterEntry(
        val id: Long,
        val url: String,
        val name: String,
        val scanlator: String? = null,
        // KMK -->
        val temporary: Boolean = false,
        val slots: Int? = null,
        val token: Long = 0L,
        // KMK <--
    )

    /**
     * Class used to save an entry for a manga into preferences.
     */
    @Serializable
    private data class MangaEntry(
        val id: Long,
        val url: String,
        val title: String,
        val source: Long,
    )
}

// KMK -->
/** Random, so one handed out after a restart can't repeat a stored one; 0 marks entries from older versions. */
private fun nextQueueToken(): Long = generateSequence { kotlin.random.Random.nextLong() }.first { it != 0L }
// KMK <--
