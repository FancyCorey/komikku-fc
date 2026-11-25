package exh.ocr

import android.content.Context
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import java.io.ByteArrayInputStream

class OcrReaderTargetTest {
    private val manga = Manga.create().copy(id = 1, source = 7)
    private val chapter = Chapter.create().copy(id = 21, mangaId = manga.id)
    private val fingerprint = OcrPageFingerprint("page2.jpg", 42, 100)
    private val target = OcrReaderTarget(manga.source, chapter.id, 1, fingerprint)

    @Test
    fun `validation resolves only the tapped chapter and opens only the indexed page`() = runTest {
        val requests = mutableListOf<Triple<Long, Long, Int>>()
        var probes = 0
        val validator = validator { selectedManga, selectedChapter, maxPages ->
            requests += Triple(selectedManga.id, selectedChapter.id, maxPages)
            listOf(
                page(0, fingerprint.copy(identity = "page1.jpg")) { fail("Opened an unrelated page") },
                page(1) {
                    probes++
                    ByteArrayInputStream(byteArrayOf(42))
                },
            )
        }

        validator.validate(manga.id, target)

        assertEquals(listOf(Triple(manga.id, chapter.id, 2)), requests)
        assertEquals(1, probes)
    }

    @Test
    fun `missing download missing slot and replaced page all block opening`() = runTest {
        val differentIdentity = page(1, fingerprint.copy(identity = "replacement.jpg"))
        val differentModifiedTime = page(1, fingerprint.copy(modifiedAt = 43))
        val differentSize = page(1, fingerprint.copy(size = 120))
        val inaccessible = page(1)
        val first = page(0)
        val cases = listOf(
            null,
            listOf(first),
            listOf(first, differentIdentity),
            listOf(first, differentModifiedTime),
            listOf(first, differentSize),
            listOf(first, inaccessible),
        )
        cases.forEach { refs ->
            expectUnavailable { validator { _, _, _ -> refs }.validate(manga.id, target) }
        }
    }

    @Test
    fun `reader loads the same local list and refuses a page that disappears after validation`() = runTest {
        var available = true
        val validator = validator { _, _, _ ->
            listOf(
                page(0),
                page(1) {
                    if (available) ByteArrayInputStream(byteArrayOf(42)) else null
                },
            )
        }
        validator.validate(manga.id, target)
        val loader = validator.pageLoader(manga, chapter, target)
        assertTrue(loader.isLocal)
        val pages = loader.getPages()
        assertEquals(42, pages[1].stream!!().use { it.read() })

        available = false
        expectUnavailable { pages[1].stream!!.invoke() }
        expectUnavailable { validator.pageLoader(manga, chapter, target).getPages() }
    }

    @Test
    fun `wrong chapter owner is rejected before storage is touched`() = runTest {
        val validator = OcrResultPageValidator(
            context = mockk(),
            getManga = { manga },
            getChapter = { chapter.copy(mangaId = 2) },
            chapterPages = { _, _, _ -> fail("Read an unrelated chapter") },
        )
        expectUnavailable { validator.validate(manga.id, target) }
    }

    @Test
    fun `cancellation is propagated unchanged`() = runTest {
        val cancelled = CancellationException("cancelled")
        val validator = validator { _, _, _ -> throw cancelled }
        try {
            validator.validate(manga.id, target)
            fail<Unit>("Expected cancellation")
        } catch (e: CancellationException) {
            assertTrue(e === cancelled)
        }
    }

    private fun validator(pages: suspend (Manga, Chapter, Int) -> List<OcrPageRef>?) =
        OcrResultPageValidator(
            context = mockk<Context>(),
            getManga = { id -> manga.also { assertEquals(it.id, id) } },
            getChapter = { id -> chapter.also { assertEquals(it.id, id) } },
            chapterPages = pages,
        )

    private fun page(
        index: Int,
        fingerprint: OcrPageFingerprint = this.fingerprint,
        stream: () -> ByteArrayInputStream? = { null },
    ) = OcrPageRef(
        manga,
        chapter,
        index,
        fingerprint.identity,
        fingerprint.modifiedAt,
        fingerprint.size,
        streamProvider = stream,
        openIfUnchanged = stream,
    )

    private suspend fun expectUnavailable(block: suspend () -> Unit) {
        try {
            block()
            fail<Unit>("Expected the indexed page to be unavailable")
        } catch (_: OcrPageUnavailableException) {
            // The result remains on screen with recovery instructions.
        }
    }
}
