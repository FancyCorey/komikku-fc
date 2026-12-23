package eu.kanade.tachiyomi.data.download

import app.cash.sqldelight.Query
import tachiyomi.data.Database
import tachiyomi.domain.manga.model.Manga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.atomic.AtomicLong

// KMK -->

/**
 * Tells of each committed write to chapter rows, such as a refresh adding a chapter, or to a title's categories, such
 * as a move into one excluded from removal, until closed.
 */
fun interface ChapterWrites {
    fun watch(onWrite: () -> Unit): AutoCloseable

    companion object {
        /** The SQLDelight table listener: called after the writing transaction commits. */
        val Database = ChapterWrites { onWrite ->
            // The queries listen to their tables whatever their parameters.
            val database = Injekt.get<Database>()
            val queries = listOf(
                database.chaptersQueries.getChaptersByMangaId(0L, 0L, 0L, 0L),
                database.categoriesQueries.getCategoriesByMangaId(0L),
            )
            val listener = Query.Listener { onWrite() }
            queries.forEach { it.addListener(listener) }
            AutoCloseable { queries.forEach { it.removeListener(listener) } }
        }
    }
}

/**
 * The folder names each chapter of a title answers to, read again only once a chapter write has committed since
 * they were last read. A cleanup checks each folder just before removing it without reading the whole title again
 * for every chapter, and still sees a chapter a refresh added meanwhile.
 */
internal class QueuedFolderClaims(private val load: suspend (Manga) -> Map<String, Set<Long>>?) {
    private val revision = AtomicLong()
    private val cached = HashMap<Long, Pair<Long, Map<String, Set<Long>>>>()

    fun changed() {
        revision.incrementAndGet()
    }

    /** Moves on with each chapter write committed while watched. */
    fun revision(): Long = revision.get()

    /** Null when the chapters couldn't be read, or kept changing while they were read. */
    suspend fun current(manga: Manga): Map<String, Set<Long>>? {
        repeat(MAX_READS) {
            val at = revision.get()
            cached[manga.id]?.let { (readAt, claims) -> if (readAt == at) return claims }
            val claims = load(manga) ?: return null
            // A write during the read may or may not be in it: read again.
            if (revision.get() == at) {
                cached[manga.id] = at to claims
                return claims
            }
        }
        return null
    }

    private companion object {
        const val MAX_READS = 3
    }
}

// KMK <--
