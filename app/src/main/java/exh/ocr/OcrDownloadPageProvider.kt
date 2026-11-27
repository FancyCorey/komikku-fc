package exh.ocr

import android.content.Context
import com.hippo.unifile.UniFile
import eu.kanade.domain.chapter.model.toSChapter
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.all.MergedSource
import eu.kanade.tachiyomi.util.lang.compareToCaseInsensitiveNaturalOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import mihon.core.archive.ArchiveEntry
import mihon.core.archive.archiveReader
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.LocalSource
import tachiyomi.source.local.io.Format
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.Closeable
import java.io.FileNotFoundException
import java.io.FilterInputStream
import java.io.InputStream
import java.util.PriorityQueue

// KMK --> OCR v0.1.0

data class OcrPageRef(
    val manga: Manga,
    val chapter: Chapter,
    val pageIndex: Int,
    val pageIdentity: String,
    val pageModifiedAt: Long?,
    val pageSize: Long?,
    val streamProvider: () -> InputStream?,
    val openIfUnchanged: (() -> InputStream?)? = null,
)

internal fun ownedArchiveEntryStream(
    reader: Closeable,
    entryStream: InputStream,
): InputStream = object : FilterInputStream(entryStream) {
    private var closed = false

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        reader.use { super.close() }
    }
}

internal fun selectArchiveImageNames(
    entries: Sequence<ArchiveEntry>,
    isImage: (String) -> Boolean,
    maxPages: Int,
): List<String> {
    fun compareNames(first: String, second: String): Int =
        first.compareToCaseInsensitiveNaturalOrder(second)

    if (maxPages <= 0) {
        return entries
            .filter { it.isFile && isImage(it.name) }
            .map { it.name }
            .sortedWith(::compareNames)
            .toList()
    }

    // Keep only the largest selected name as the eviction candidate while the archive is read.
    // The reader's stable sort keeps archive order when two names compare equal.
    val order = Comparator<IndexedValue<String>> { first, second ->
        compareNames(first.value, second.value).takeIf { it != 0 } ?: first.index.compareTo(second.index)
    }
    val selected = PriorityQueue(order.reversed())
    entries.forEachIndexed { index, entry ->
        if (!entry.isFile || !isImage(entry.name)) return@forEachIndexed
        val name = IndexedValue(index, entry.name)
        if (selected.size < maxPages) {
            selected.add(name)
        } else if (order.compare(name, checkNotNull(selected.peek())) < 0) {
            selected.poll()
            selected.add(name)
        }
    }
    return selected.sortedWith(order).map { it.value }
}

sealed interface OcrScope {
    data class SingleManga(val mangaId: Long) : OcrScope
    data object AllDownloaded : OcrScope
}

data class OcrPageEnumeration(
    val pages: List<OcrPageRef>,
    val unreadableChapters: Int,
)

class OcrDownloadPageProvider(
    private val context: Context,
    private val downloadManager: DownloadManager = Injekt.get(),
    private val downloadProvider: DownloadProvider = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val getLibraryManga: GetLibraryManga = Injekt.get(),
    private val getChaptersByMangaId: GetChaptersByMangaId = Injekt.get(),
) {

    private fun openArchiveEntryStream(
        chapterDir: UniFile,
        entryName: String,
    ): InputStream? {
        val reader = chapterDir.archiveReader(context)
        val stream = try {
            reader.getInputStream(entryName)?.let { entry ->
                try {
                    ownedArchiveEntryStream(reader, entry)
                } catch (error: Throwable) {
                    entry.use { throw error }
                }
            }
        } catch (error: Throwable) {
            reader.use { throw error }
        }
        if (stream == null) reader.close()
        return stream
    }

    suspend fun enumeratePages(scope: OcrScope, maxPages: Int = 0): OcrPageEnumeration {
        val mangaList = getLibraryManga.await().asSequence().map { it.manga }.filter { manga ->
            scope !is OcrScope.SingleManga || manga.id == scope.mangaId
        }
        val coroutine = currentCoroutineContext()
        val pages = mutableListOf<OcrPageRef>()
        var unreadableChapters = 0

        for (manga in mangaList) {
            coroutine.ensureActive()
            if (maxPages > 0 && pages.size >= maxPages) break
            val source = sourceManager.getOrStub(manga.source)
            // A merged reader route resolves each chapter through its original manga.
            if (source is MergedSource) continue
            for (chapter in getChaptersByMangaId.await(manga.id, applyFilter = false)) {
                coroutine.ensureActive()
                if (maxPages > 0 && pages.size >= maxPages) break
                val remaining = if (maxPages > 0) maxPages - pages.size else 0
                try {
                    // The cache also lets us report a known download that disappeared.
                    if (source !is LocalSource && !downloadManager.isChapterDownloaded(
                            chapter.name,
                            chapter.scanlator,
                            chapter.url,
                            manga.ogTitle,
                            manga.source,
                        )
                    ) {
                        continue
                    }
                    val chapterPages = pagesForChapter(manga, chapter, source, remaining)
                    if (chapterPages == null && source !is LocalSource) throw FileNotFoundException()
                    pages.addAll(chapterPages.orEmpty())
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    coroutine.ensureActive()
                    unreadableChapters++
                }
            }
        }
        coroutine.ensureActive()
        return OcrPageEnumeration(pages, unreadableChapters)
    }

    internal suspend fun pagesForChapter(
        manga: Manga,
        chapter: Chapter,
        source: Source = sourceManager.getOrStub(manga.source),
        maxPages: Int = 0,
    ): List<OcrPageRef>? {
        val coroutine = currentCoroutineContext()
        coroutine.ensureActive()
        if (chapter.mangaId != manga.id || source is MergedSource) return null
        val download = downloadProvider.findChapterDir(
            chapter.name,
            chapter.scanlator,
            chapter.url,
            manga.ogTitle,
            source,
        )
        val pages = when {
            download?.isFile == true -> archivePages(manga, chapter, download, maxPages)
            download != null -> {
                downloadManager.buildPageList(source, manga, chapter).asSequence()
                    .take(if (maxPages > 0) maxPages else Int.MAX_VALUE)
                    .map { page ->
                        coroutine.ensureActive()
                        val uri = page.uri ?: throw FileNotFoundException()
                        val file = UniFile.fromUri(context, uri)
                        pageRef(manga, chapter, page.index, uri.toString(), file) {
                            context.contentResolver.openInputStream(uri)
                        }
                    }.toList()
            }
            source is LocalSource -> when (val format = source.getFormat(chapter.toSChapter())) {
                is Format.Archive -> archivePages(manga, chapter, format.file, maxPages)
                is Format.Directory -> format.file.listFiles().orEmpty().asSequence()
                    .onEach { coroutine.ensureActive() }
                    .filter { !it.isDirectory && ImageUtil.isImage(it.name) { it.openInputStream() } }
                    .sortedWith { first, second ->
                        first.name.orEmpty().compareToCaseInsensitiveNaturalOrder(second.name.orEmpty())
                    }
                    .take(if (maxPages > 0) maxPages else Int.MAX_VALUE)
                    .mapIndexed { index, file ->
                        pageRef(manga, chapter, index, file.uri.toString(), file) { file.openInputStream() }
                    }.toList()
                is Format.Epub -> return null
            }
            else -> return null
        }
        coroutine.ensureActive()
        if (pages.isEmpty()) throw FileNotFoundException()
        return pages
    }

    private suspend fun archivePages(
        manga: Manga,
        chapter: Chapter,
        file: UniFile,
        maxPages: Int,
    ): List<OcrPageRef> {
        val coroutine = currentCoroutineContext()
        val modifiedAt = file.lastModified().takeIf { it > 0 }
        val size = file.length().takeIf { it > 0 }
        val entryNames = file.archiveReader(context).use { reader ->
            if (reader.wrongPassword == true) throw FileNotFoundException()
            reader.useEntries { entries ->
                selectArchiveImageNames(
                    entries = entries.onEach { coroutine.ensureActive() },
                    isImage = { name -> ImageUtil.isImage(name) { reader.getInputStream(name)!! } },
                    maxPages = maxPages,
                )
            }
        }
        val archiveUri = file.uri
        return entryNames.mapIndexed { index, name ->
            coroutine.ensureActive()
            pageRef(manga, chapter, index, "$archiveUri!$name", file, modifiedAt, size) {
                openArchiveEntryStream(file, name)
            }
        }
    }

    private fun pageRef(
        manga: Manga,
        chapter: Chapter,
        index: Int,
        identity: String,
        file: UniFile?,
        modifiedAt: Long? = file?.lastModified()?.takeIf { it > 0 },
        size: Long? = file?.length()?.takeIf { it > 0 },
        stream: () -> InputStream?,
    ): OcrPageRef =
        OcrPageRef(
            manga,
            chapter,
            index,
            identity,
            modifiedAt,
            size,
            streamProvider = stream,
            openIfUnchanged = {
                fun matches() = file != null && modifiedAt != null && size != null &&
                    file.lastModified() == modifiedAt && file.length() == size

                if (!matches()) {
                    null
                } else {
                    stream()?.let { input ->
                        // A storage provider can resolve the same URI to new contents during open.
                        val stillMatches = try {
                            matches()
                        } catch (e: Throwable) {
                            try {
                                input.close()
                            } catch (closeError: Throwable) {
                                e.addSuppressed(closeError)
                            }
                            throw e
                        }
                        if (stillMatches) {
                            input
                        } else {
                            input.close()
                            null
                        }
                    }
                }
            },
        )
}

// KMK <--
