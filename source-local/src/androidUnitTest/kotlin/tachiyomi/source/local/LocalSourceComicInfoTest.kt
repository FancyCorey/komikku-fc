package tachiyomi.source.local

import android.net.Uri
import android.util.Log
import com.hippo.unifile.UniFile
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import nl.adaptivity.xmlutil.core.KtXmlReader
import nl.adaptivity.xmlutil.serialization.XML
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.core.metadata.comicinfo.COMIC_INFO_FILE
import tachiyomi.core.metadata.comicinfo.ComicInfo
import java.io.File
import java.io.IOException

class LocalSourceComicInfoTest {
    @BeforeEach
    fun mockAndroidLogging() {
        mockkStatic(Log::class)
        every { Log.println(any(), any(), any()) } returns 0
        every { Log.getStackTraceString(any()) } returns ""
    }

    @AfterEach
    fun restoreAndroidLogging() {
        unmockkStatic(Log::class)
    }

    @Test
    fun `a failed staging write preserves existing metadata and removes the partial file`(@TempDir directory: File) {
        val folder = requireNotNull(UniFile.fromFile(directory))
        val original = File(directory, COMIC_INFO_FILE).apply { writeText("<ComicInfo/>") }

        val failure = assertThrows(IOException::class.java) {
            publishLocalComicInfo(folder, COMIC_INFO_FILE, replaceExisting = true) { stage ->
                stage.openOutputStream().use { it.write("partial".toByteArray()) }
                throw IOException("Simulated write failure")
            }
        }

        assertEquals("Simulated write failure", failure.message)
        assertEquals("<ComicInfo/>", original.readText())
        assertEquals(listOf(COMIC_INFO_FILE), directory.list()?.toList())
    }

    @Test
    fun `a failed document publication restores the original name and deletes only the stage`() {
        val folder = mockk<UniFile>()
        val stage = mockk<UniFile>()
        val original = mockk<UniFile>()
        var stageName = ""
        var originalName = COMIC_INFO_FILE
        every { folder.uri } returns mockk<Uri> { every { scheme } returns "content" }
        every { folder.createFile(any()) } answers {
            stageName = firstArg()
            stage
        }
        every { folder.findFile(COMIC_INFO_FILE) } returns original
        every { stage.name } answers { stageName }
        every { stage.renameTo(COMIC_INFO_FILE) } returns false
        every { stage.delete() } returns true
        every { original.isFile } returns true
        every { original.name } answers { originalName }
        every { original.renameTo(any()) } answers {
            originalName = firstArg()
            true
        }

        assertThrows(IOException::class.java) {
            publishLocalComicInfo(folder, COMIC_INFO_FILE, replaceExisting = true) { }
        }

        assertEquals(COMIC_INFO_FILE, originalName)
        verify(exactly = 1) { original.renameTo(match { it.endsWith(".bak") }) }
        verify(exactly = 1) { original.renameTo(COMIC_INFO_FILE) }
        verify(exactly = 0) { original.delete() }
        verify(exactly = 1) { stage.delete() }
    }

    @Test
    fun `malformed embedded metadata is recorded and scanning continues to the next valid archive`() {
        val broken = mockk<UniFile> { every { name } returns "broken.cbz" }
        val valid = mockk<UniFile> { every { name } returns "valid.cbz" }
        val validBytes = "<ComicInfo><Series>Valid</Series></ComicInfo>".toByteArray()
        val xml = XML {
            defaultPolicy { ignoreUnknownChildren() }
        }
        val (result, unreadable) = findEmbeddedComicInfo(
            chapters = listOf(broken, valid),
            parse = { stream ->
                KtXmlReader(stream.reader(), false).use { reader ->
                    xml.decodeFromReader(ComicInfo.serializer(), reader)
                }
            },
        ) { chapter ->
            if (chapter === broken) "<ComicInfo".toByteArray() to false else validBytes to true
        }

        val embedded = requireNotNull(result)
        assertArrayEquals(validBytes, embedded.bytes)
        assertEquals("Valid", embedded.metadata.series?.value)
        assertTrue(embedded.encrypted)
        assertEquals(listOf("broken.cbz"), unreadable)
    }

    @Test
    fun `archive scan propagates cancellation`() {
        val chapter = mockk<UniFile>()

        assertThrows(CancellationException::class.java) {
            findEmbeddedComicInfo(listOf(chapter), parse = { error("Parsing should never start") }) {
                throw CancellationException()
            }
        }
    }
}
