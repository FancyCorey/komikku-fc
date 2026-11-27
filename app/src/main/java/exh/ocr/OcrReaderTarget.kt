package exh.ocr

import android.content.Context
import android.content.Intent
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.loader.PageLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.IOException
import java.io.InputStream

data class OcrPageFingerprint(val identity: String, val modifiedAt: Long, val size: Long) {
    internal fun matches(page: OcrPageRef): Boolean =
        identity == page.pageIdentity && modifiedAt == page.pageModifiedAt && size == page.pageSize
}

data class OcrReaderTarget(
    val sourceId: Long,
    val chapterId: Long,
    val pageIndex: Int,
    val fingerprint: OcrPageFingerprint,
) {
    internal fun writeTo(intent: Intent) {
        intent.putExtra(IDENTITY, fingerprint.identity)
        intent.putExtra(MODIFIED_AT, fingerprint.modifiedAt)
        intent.putExtra(SIZE, fingerprint.size)
        intent.putExtra(SOURCE_ID, sourceId)
        intent.putExtra(PAGE, pageIndex)
    }

    companion object {
        private const val IDENTITY = "kmk.ocr.identity"
        private const val MODIFIED_AT = "kmk.ocr.modifiedAt"
        private const val SIZE = "kmk.ocr.size"
        private const val SOURCE_ID = "kmk.ocr.source"
        private const val PAGE = "kmk.ocr.page"

        internal fun fromIntent(intent: Intent, chapterId: Long): OcrReaderTarget? {
            val identity = intent.getStringExtra(IDENTITY) ?: return null
            return OcrReaderTarget(
                sourceId = intent.getLongExtra(SOURCE_ID, -1),
                chapterId = chapterId,
                pageIndex = intent.getIntExtra(PAGE, -1),
                fingerprint = OcrPageFingerprint(
                    identity,
                    intent.getLongExtra(MODIFIED_AT, -1),
                    intent.getLongExtra(SIZE, -1),
                ),
            )
        }
    }
}

internal class OcrPageUnavailableException : IOException()

internal class OcrResultPageValidator(
    context: Context,
    private val getManga: suspend (Long) -> Manga? = { Injekt.get<GetManga>().await(it) },
    private val getChapter: suspend (Long) -> Chapter? = { Injekt.get<GetChapter>().await(it) },
    private val chapterPages: suspend (Manga, Chapter, Int) -> List<OcrPageRef>? = { manga, chapter, maxPages ->
        OcrDownloadPageProvider(context).pagesForChapter(manga, chapter, maxPages = maxPages)
    },
) {
    suspend fun validate(mangaId: Long, target: OcrReaderTarget) {
        val manga = getManga(mangaId) ?: throw OcrPageUnavailableException()
        val chapter = getChapter(target.chapterId) ?: throw OcrPageUnavailableException()
        checkedPages(manga, chapter, target, maxPages = target.pageIndex + 1)
    }

    /**
     * Refresh only the requested hit when a filter initially excludes it. A fresh process has no
     * shared-download proof yet. Reapply the same filters after validation.
     */
    suspend fun filteredReaderChapters(
        mangaId: Long,
        target: OcrReaderTarget,
        loadFiltered: suspend () -> List<Chapter>,
    ): List<Chapter> {
        val initial = loadFiltered()
        if (initial.any { it.id == target.chapterId }) return initial
        withContext(Dispatchers.IO) { validate(mangaId, target) }
        return loadFiltered().also { chapters ->
            if (chapters.none { it.id == target.chapterId }) throw OcrPageUnavailableException()
        }
    }

    fun pageLoader(manga: Manga, chapter: Chapter, target: OcrReaderTarget): PageLoader =
        object : PageLoader() {
            override var isLocal = true

            override suspend fun getPages(): List<ReaderPage> =
                checkedPages(manga, chapter, target).map { page ->
                    val stream = if (page.pageIndex == target.pageIndex) {
                        { openCheckedPage(page) }
                    } else {
                        { page.streamProvider() ?: throw OcrPageUnavailableException() }
                    }
                    ReaderPage(page.pageIndex, stream = stream).apply { status = Page.State.Ready }
                }
        }

    private suspend fun checkedPages(
        manga: Manga,
        chapter: Chapter,
        target: OcrReaderTarget,
        maxPages: Int = 0,
    ): List<OcrPageRef> {
        val coroutine = currentCoroutineContext()
        coroutine.ensureActive()
        if (
            manga.source != target.sourceId ||
            chapter.mangaId != manga.id ||
            chapter.id != target.chapterId ||
            target.pageIndex !in 0 until Int.MAX_VALUE
        ) {
            throw OcrPageUnavailableException()
        }
        try {
            val pages = chapterPages(manga, chapter, maxPages) ?: throw OcrPageUnavailableException()
            val selected = pages.getOrNull(target.pageIndex)?.takeIf {
                it.pageIndex == target.pageIndex && target.fingerprint.matches(it)
            } ?: throw OcrPageUnavailableException()
            openCheckedPage(selected).use {
                if (it.read() == -1) throw OcrPageUnavailableException()
            }
            coroutine.ensureActive()
            return pages
        } catch (e: CancellationException) {
            throw e
        } catch (e: OcrPageUnavailableException) {
            throw e
        } catch (_: Exception) {
            coroutine.ensureActive()
            throw OcrPageUnavailableException()
        }
    }

    private fun openCheckedPage(page: OcrPageRef): InputStream =
        page.openIfUnchanged?.invoke() ?: throw OcrPageUnavailableException()
}
