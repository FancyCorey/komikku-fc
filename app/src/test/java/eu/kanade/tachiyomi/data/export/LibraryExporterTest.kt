package eu.kanade.tachiyomi.data.export

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import java.io.ByteArrayOutputStream

// KMK -->
// Direct coverage for the real defect
// this pass fixed -- `exportToCsv` previously called its `onExportComplete` success callback
// unconditionally, including when `openOutputStream` returned null (a genuine destination-open
// failure), reporting "library exported" for a write that never happened. Now returns a typed
// ExportOutcome the caller must inspect instead.
class LibraryExporterTest {

    private fun manga(title: String, artistName: String? = null, mangaId: Long = 1L) = mockk<Manga> {
        every { id } returns mangaId
        every { this@mockk.title } returns title
        every { author } returns "Unselected author"
        every { artist } returns artistName
    }

    private fun options() = LibraryExporter.ExportOptions(includeTitle = true, includeAuthor = false, includeArtist = false)

    @Test
    fun `an empty selection returns empty before touching the destination`() = runTest {
        val context = mockk<Context>()
        val uri = mockk<Uri>()
        assertSame(LibraryExporter.ExportOutcome.Empty, LibraryExporter.exportToCsv(context, uri, emptyList(), options()))
        assertSame(
            LibraryExporter.ExportOutcome.Empty,
            LibraryExporter.exportToCsv(context, uri, listOf(manga("Test")), LibraryExporter.ExportOptions(false, false, false)),
        )
    }

    @Test
    fun `a successful export writes escaped UTF-8 fields in selected column order`() = runTest {
        val context = mockk<Context>()
        val resolver = mockk<ContentResolver>()
        val uri = mockk<Uri>()
        val out = ByteArrayOutputStream()
        every { context.contentResolver } returns resolver
        every { resolver.openOutputStream(uri) } returns out

        val favorites = listOf(
            manga("星, \"夜\"", artistName = "Zoë\r\n李"),
            manga("次の巻"),
        )
        val options = LibraryExporter.ExportOptions(includeTitle = true, includeAuthor = false, includeArtist = true)

        val result = LibraryExporter.exportToCsv(context, uri, favorites, options)

        assertSame(LibraryExporter.ExportOutcome.Success, result)
        val expected = "\"星, \"\"夜\"\"\",\"Zoë\r\n李\"\r\n次の巻,"
        assertArrayEquals(expected.toByteArray(Charsets.UTF_8), out.toByteArray())
    }

    @Test
    fun `a destination-open failure reports WriteFailed, not Success`() = runTest {
        // This is the exact bug this pass fixed: previously the caller's success callback fired
        // unconditionally even when openOutputStream(uri) returned null.
        val context = mockk<Context>()
        val resolver = mockk<ContentResolver>()
        val uri = mockk<Uri>()
        every { context.contentResolver } returns resolver
        every { resolver.openOutputStream(uri) } returns null

        val result = LibraryExporter.exportToCsv(context, uri, listOf(manga("Test")), options())

        assertSame(LibraryExporter.ExportOutcome.WriteFailed, result)
    }

    @Test
    fun `a mid-stream write exception reports WriteFailed, not a crash`() = runTest {
        val context = mockk<Context>()
        val resolver = mockk<ContentResolver>()
        val uri = mockk<Uri>()
        val throwingStream = object : ByteArrayOutputStream() {
            override fun write(b: ByteArray, off: Int, len: Int) {
                throw java.io.IOException("disk full")
            }
        }
        every { context.contentResolver } returns resolver
        every { resolver.openOutputStream(uri) } returns throwingStream

        val result = LibraryExporter.exportToCsv(context, uri, listOf(manga("Test")), options())

        assertSame(LibraryExporter.ExportOutcome.WriteFailed, result)
    }

    @Test
    fun `cancellation propagates instead of being reported as an outcome`() = runTest {
        val context = mockk<Context>()
        val resolver = mockk<ContentResolver>()
        val uri = mockk<Uri>()
        every { context.contentResolver } returns resolver
        every { resolver.openOutputStream(uri) } throws CancellationException("scope cancelled")

        var thrown: CancellationException? = null
        try {
            LibraryExporter.exportToCsv(context, uri, listOf(manga("Test")), options())
        } catch (e: CancellationException) {
            thrown = e
        }

        assertTrue(thrown != null, "a cancelled CSV export must propagate CancellationException, not report a result")
    }

    @Test
    fun `category scope includes the selected category and its nested categories`() = runTest {
        val context = mockk<Context>()
        val resolver = mockk<ContentResolver>()
        val uri = mockk<Uri>()
        val out = ByteArrayOutputStream()
        every { context.contentResolver } returns resolver
        every { resolver.openOutputStream(uri) } returns out

        val filtered = LibraryExporter.filterFavorites(
            favorites = listOf(manga("parent", mangaId = 1), manga("child", mangaId = 2), manga("other", mangaId = 3)),
            scope = LibraryExporter.ExportScope.Category(setOf(10L, 11L)),
            categoriesByManga = mapOf(1L to setOf(10L), 2L to setOf(11L), 3L to setOf(12L)),
        )
        val result = LibraryExporter.exportToCsv(
            context,
            uri,
            filtered,
            options(),
        )

        assertSame(LibraryExporter.ExportOutcome.Success, result)
        assertArrayEquals("parent\r\nchild".toByteArray(), out.toByteArray())
    }

    @Test
    fun `uncategorized scope exports only manga without category membership`() = runTest {
        val context = mockk<Context>()
        val resolver = mockk<ContentResolver>()
        val uri = mockk<Uri>()
        val out = ByteArrayOutputStream()
        every { context.contentResolver } returns resolver
        every { resolver.openOutputStream(uri) } returns out

        val filtered = LibraryExporter.filterFavorites(
            favorites = listOf(
                manga("categorized", mangaId = 1),
                manga("uncategorized", mangaId = 2),
                manga("membership unknown", mangaId = 3),
            ),
            scope = LibraryExporter.ExportScope.Uncategorized,
            categoriesByManga = mapOf(1L to setOf(10L), 2L to emptySet()),
        )
        val result = LibraryExporter.exportToCsv(
            context,
            uri,
            filtered,
            options(),
        )

        assertSame(LibraryExporter.ExportOutcome.Success, result)
        assertArrayEquals("uncategorized".toByteArray(), out.toByteArray())
    }
}
// KMK <--
