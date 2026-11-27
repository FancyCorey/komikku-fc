package eu.kanade.tachiyomi.data.download

import app.cash.sqldelight.db.SqlDriver
import eu.kanade.tachiyomi.util.storage.DiskUtil
import tachiyomi.data.Database
import java.util.TreeMap

/**
 * Only sources with a shared legacy candidate are loaded. The SQLDelight table listener
 * invalidates cached rows when a manga write commits, including a search result insert.
 */
internal class SharedDownloadTitleClaims(
    database: Database,
    private val driver: SqlDriver,
    onChange: () -> Unit,
) {
    private val queries = database.mangasQueries
    private val lock = Any()
    private var revision = 0L
    private var cachedFilenameMode: Boolean? = null
    private val bySource = mutableMapOf<Long, Map<String, Set<String>>>()

    init {
        // The query listens to the mangas table regardless of the source parameter.
        queries.getBySource(0L).addListener {
            synchronized(lock) {
                revision++
                bySource.clear()
            }
            onChange()
        }
    }

    fun urlsBySource(sourceIds: Set<Long>, title: String, disallowNonAscii: Boolean): Map<Long, Set<String>> {
        // A caller on the writer's thread must never publish uncommitted rows to the cache.
        check(driver.currentTransaction() == null)
        val (atRevision, cached) = synchronized(lock) {
            if (cachedFilenameMode != disallowNonAscii) {
                cachedFilenameMode = disallowNonAscii
                revision++
                bySource.clear()
            }
            revision to sourceIds.mapNotNull { id -> bySource[id]?.let { id to it } }.toMap()
        }
        val missing = (sourceIds - cached.keys).associateWith { id ->
            val titles = TreeMap<String, MutableSet<String>>(String.CASE_INSENSITIVE_ORDER)
            queries.getBySource(id).executeAsList().forEach { row ->
                val folder = DiskUtil.buildValidFilename(row.title, disallowNonAscii = disallowNonAscii)
                titles.getOrPut(folder, ::mutableSetOf).add(row.url)
            }
            titles
        }
        return synchronized(lock) {
            // A commit during a load invalidated the whole read. Let the next caller retry.
            check(atRevision == revision)
            bySource.putAll(missing)
            sourceIds.associateWith { id -> bySource.getValue(id)[title].orEmpty() }
        }
    }
}
