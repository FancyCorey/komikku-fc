package eu.kanade.tachiyomi.data.cache

import android.content.Context
import android.text.format.Formatter
import com.jakewharton.disklrucache.DiskLruCache
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.ReaderEffectiveResourcePolicy
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.util.storage.DiskUtil
import eu.kanade.tachiyomi.util.storage.saveTo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.json.Json
import logcat.LogPriority
import okhttp3.Response
import okio.buffer
import okio.sink
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.model.Chapter
import java.io.File
import java.io.IOException

/**
 * Class used to create chapter cache
 * For each image in a chapter a file is created
 * For each chapter a Json list is created and converted to a file.
 * The files are in format *md5key*.0
 *
 * @param context the application context.
 */
class ChapterCache(
    private val context: Context,
    private val json: Json,
    // SY -->
    readerPreferences: ReaderPreferences,
    // SY <--
) {

    // --> EH
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Cache class used for cache management.  */
    private val diskCache = setupDiskCache(
        ReaderEffectiveResourcePolicy.effectiveCacheSizeBytes(readerPreferences.cacheSize.get()),
    )

    init {
        readerPreferences.cacheSize.changes()
            .drop(1)
            .onEach { rawCacheSizeMb ->
                when (ChapterCacheCapacityPolicy.apply(rawCacheSizeMb, diskCache::setMaxSize)) {
                    is ChapterCacheCapacityUpdate.Applied -> Unit
                    is ChapterCacheCapacityUpdate.Failed -> {
                        logcat(LogPriority.WARN) { "Failed to update chapter cache capacity" }
                    }
                }
            }
            .launchIn(scope)
    }
    // <-- EH

    /**
     * Returns directory of cache.
     */
    private val cacheDir: File = diskCache.directory

    /**
     * Returns real size of directory.
     */
    private val realSize: Long
        get() = DiskUtil.getDirectorySize(cacheDir)

    /**
     * Returns real size of directory in human readable format.
     */
    val readableSize: String
        get() = Formatter.formatFileSize(context, realSize)

    // --> EH
    private fun setupDiskCache(cacheSizeBytes: Long): DiskLruCache {
        return DiskLruCache.open(
            File(context.cacheDir, "chapter_disk_cache"),
            PARAMETER_APP_VERSION,
            PARAMETER_VALUE_COUNT,
            cacheSizeBytes,
        )
    }
    // <-- EH

    /**
     * Get page list from cache.
     *
     * @param chapter the chapter.
     * @return the list of pages.
     */
    fun getPageListFromCache(chapter: Chapter): List<Page> {
        // Get the key for the chapter.
        val key = DiskUtil.hashKeyForDisk(getKey(chapter))

        // Convert JSON string to list of objects. Throws an exception if snapshot is null
        return diskCache.get(key).use {
            json.decodeFromString<List<Page>>(it.getString(0))
        }
            // KMK: an empty list is a failed fetch, not a chapter. Treat it as a miss so Retry asks the source again.
            .ifEmpty { throw IOException("Empty cached page list") }
    }

    /**
     * Add page list to disk cache.
     *
     * @param chapter the chapter.
     * @param pages list of pages.
     */
    fun putPageListToCache(chapter: Chapter, pages: List<Page>) {
        // KMK: never store an empty page list; it would replay the failure on every later open.
        if (pages.isEmpty()) return
        // Convert list of pages to json string.
        val cachedValue = json.encodeToString(pages)

        // Initialize the editor (edits the values for an entry).
        var editor: DiskLruCache.Editor? = null

        try {
            // Get editor from md5 key.
            val key = DiskUtil.hashKeyForDisk(getKey(chapter))
            editor = diskCache.edit(key) ?: return

            // Write chapter urls to cache.
            editor.newOutputStream(0).sink().buffer().use {
                it.write(cachedValue.toByteArray())
                it.flush()
            }

            diskCache.flush()
            editor.commit()
            editor.abortUnlessCommitted()
        } catch (_: Exception) {
            logcat(LogPriority.WARN) { "Failed to put page list to cache" }
            // Ignore.
        } finally {
            editor?.abortUnlessCommitted()
        }
    }

    // KMK -->
    /** Persists a detached page-list snapshot after the reader has released its loader. */
    internal fun savePageListOnRecycle(chapter: Chapter, pages: List<Page>) {
        scope.launchIO { putPageListToCache(chapter, pages) }
    }
    // KMK <--

    /**
     * Returns true if image is in cache.
     *
     * @param imageUrl url of image.
     * @return true if in cache otherwise false.
     */
    fun isImageInCache(imageUrl: String): Boolean {
        return try {
            diskCache.get(DiskUtil.hashKeyForDisk(imageUrl)).use { it != null }
        } catch (_: IOException) {
            false
        }
    }

    /**
     * Get image file from url.
     *
     * @param imageUrl url of image.
     * @return path of image.
     */
    fun getImageFile(imageUrl: String): File {
        // Get file from md5 key.
        val imageName = DiskUtil.hashKeyForDisk(imageUrl) + ".0"
        return File(diskCache.directory, imageName)
    }

    // KMK -->
    /**
     * Add image to cache.
     *
     * @param imageUrl url of image.
     * @param response http response from page.
     * @param requireWrite whether this request must replace any existing image.
     * @throws IOException image error.
     */
    @Throws(IOException::class)
    fun putImageToCache(imageUrl: String, response: Response, requireWrite: Boolean = false) {
        response.use {
            val editor = diskCache.edit(DiskUtil.hashKeyForDisk(imageUrl))
            if (editor == null) {
                if (requireWrite || !isImageInCache(imageUrl)) {
                    throw IOException("Chapter image cache entry is busy")
                }
                return
            }

            try {
                response.body.source().saveTo(editor.newOutputStream(0))
                diskCache.flush()
                editor.commit()
            } finally {
                editor.abortUnlessCommitted()
            }
        }
    }
    // KMK <--

    fun clear(): Int = clearWithResult().deleted

    internal fun clearWithResult(): CacheClearResult = clearCacheEntries(cacheDir.list(), diskCache::remove)

    private fun getKey(chapter: Chapter): String {
        return "${chapter.mangaId}${chapter.url}"
    }
}

internal data class CacheClearResult(val deleted: Int, val incomplete: Boolean)

// Both reader caches store one committed value per MD5 key. Leave journals and in-progress edits alone.
private val cacheEntryName = Regex("[0-9a-f]{32}[.]0")

internal fun clearCacheEntries(names: Array<String>?, remove: (String) -> Boolean): CacheClearResult {
    if (names == null) return CacheClearResult(deleted = 0, incomplete = true)
    var deleted = 0
    var incomplete = false
    for (name in names) {
        if (!cacheEntryName.matches(name)) continue
        val removed = try {
            remove(name.removeSuffix(".0"))
        } catch (e: Exception) {
            e.logcat(LogPriority.WARN) { "Failed to remove file from cache" }
            false
        }
        if (removed) deleted++ else incomplete = true
    }
    return CacheClearResult(deleted, incomplete)
}

/** Application cache version.  */
private const val PARAMETER_APP_VERSION = 1

/** The number of values per cache entry. Must be positive.  */
private const val PARAMETER_VALUE_COUNT = 1
