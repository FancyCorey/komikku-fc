package eu.kanade.tachiyomi.data.download

import android.content.Context
import androidx.core.content.edit
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * This class is used to persist active downloads across application restarts.
 */
class DownloadStore(
    context: Context,
    private val sourceManager: SourceManager = Injekt.get(),
    private val json: Json = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val chapterRepository: ChapterRepository = Injekt.get(),
) {

    /**
     * Preference file where active downloads are stored.
     */
    private val preferences = context.getSharedPreferences("active_downloads", Context.MODE_PRIVATE)

    private var nextOrder: Long? = null

    // All store mutations are serialized by the downloader's queue lock.
    fun addAll(downloads: List<Download>) {
        if (downloads.isEmpty()) return
        var order = nextOrder ?: (snapshot().lastOrNull()?.order?.plus(1) ?: 0L)
        preferences.edit {
            downloads.forEach { download ->
                putString(download.chapter.id.toString(), encode(download, order++))
            }
        }
        nextOrder = order
    }

    fun remove(download: Download) = removeAll(listOf(download.chapter.id))

    fun removeAll(chapterIds: Collection<Long>) {
        if (chapterIds.isEmpty()) return
        preferences.edit { chapterIds.forEach { remove(it.toString()) } }
    }

    fun replaceAll(downloads: List<Download>) {
        preferences.edit {
            clear()
            downloads.forEachIndexed { index, download ->
                putString(download.chapter.id.toString(), encode(download, index.toLong()))
            }
        }
        nextOrder = downloads.size.toLong()
    }

    internal fun snapshot(): List<DownloadObject> =
        preferences.all.mapNotNull { (key, value) ->
            (value as? String)?.let(::deserialize)?.takeIf { key == it.chapterId.toString() }
        }.sortedBy { it.order }

    // The same ordered preference rows can be promoted before their chapter objects have resolved.
    fun prepend(downloads: List<Download>) {
        var order = (snapshot().firstOrNull()?.order ?: 0L) - downloads.size
        preferences.edit {
            downloads.forEach { download ->
                putString(download.chapter.id.toString(), encode(download, order++))
            }
        }
    }

    internal suspend fun restore(entries: List<DownloadObject>): List<Download> {
        // Read from the repositories so a database failure cannot be mistaken for an orphan.
        val mangas = entries.map { it.mangaId }.distinct().chunked(900)
            .flatMap { mangaRepository.getMangaByIds(it) }.associateBy { it.id }
        return entries.mapNotNull { (mangaId, chapterId) ->
            val manga = mangas[mangaId] ?: return@mapNotNull null
            val source = sourceManager.get(manga.source) as? HttpSource ?: return@mapNotNull null
            val chapter = chapterRepository.getChapterById(chapterId)?.takeIf { it.mangaId == mangaId }
                ?: return@mapNotNull null
            Download(source, manga, chapter)
        }
    }

    internal suspend fun resolve(chapterId: Long): Download? {
        val chapter = chapterRepository.getChapterById(chapterId) ?: return null
        val manga = mangaRepository.getMangaByIds(listOf(chapter.mangaId)).singleOrNull() ?: return null
        val source = sourceManager.get(manga.source) as? HttpSource ?: return null
        return Download(source, manga, chapter)
    }

    private fun encode(download: Download, order: Long): String =
        json.encodeToString(DownloadObject(download.manga.id, download.chapter.id, order))

    private fun deserialize(string: String): DownloadObject? {
        return try {
            json.decodeFromString<DownloadObject>(string)
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * Class used for download serialization
 *
 * @param mangaId the id of the manga.
 * @param chapterId the id of the chapter.
 * @param order the order of the download in the queue.
 */
@Serializable
internal data class DownloadObject(val mangaId: Long, val chapterId: Long, val order: Long)
