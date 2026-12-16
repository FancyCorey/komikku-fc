package eu.kanade.tachiyomi.data.download

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hippo.unifile.UniFile
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.spyk
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.core.common.util.system.ImageUtil
import java.io.IOException
import java.nio.file.FileAlreadyExistsException

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30])
class DownloadPublicationTest {
    @Test
    fun ordinaryPageKeepsOriginalWithoutScanningForPieces() {
        val page = temp.newFile("001.png")
        val bitmap = Bitmap.createBitmap(48, 72, Bitmap.Config.ARGB_8888)
        try {
            page.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
        val dir = mockk<UniFile>()
        val original = requireNotNull(UniFile.fromFile(page))
        // The animation probe uses an Android native library unavailable on the host.
        mockkObject(ImageUtil)
        try {
            for (animated in listOf(false, true)) {
                every { ImageUtil.isAnimatedAndSupported(any()) } returns animated
                assertEquals(ImageUtil.SplitResult.UNCHANGED, ImageUtil.splitTallImage(dir, original, "001"))
            }
        } finally {
            unmockkObject(ImageUtil)
        }
        verify(exactly = 0) { dir.listFiles() }
        assertEquals(listOf("001.png"), temp.root.list()?.toList())
    }

    @Test
    fun retryUsesOriginalAfterInterruptedSplitAndKeepsOtherPages() = runBlocking {
        val dir = requireNotNull(UniFile.fromFile(temp.root))
        fun page(name: String) = temp.newFile(name).apply { writeText("page") }
        for (n in 1..18) {
            val prefix = n.toString().padStart(3, '0')
            page("${prefix}__001.jpg")
            page("${prefix}__002.jpg")
            if (n <= 7) page("$prefix.jpg")
        }
        assertThrows(java.io.IOException::class.java) { DownloadPublication.completedFiles(dir, 18) }
        for (n in 1..18) {
            val prefix = n.toString().padStart(3, '0')
            val expected = if (n <= 7) "$prefix.jpg" else "${prefix}__001.jpg"
            repeat(2) { assertEquals(expected, DownloadWorkDirs.savedPage(dir, prefix)?.name) }
        }
        assertEquals(29, DownloadPublication.completedFiles(dir, 18).size)
    }

    @Test
    fun missingSplitPartRequiresRedownloadWithoutTouchingOtherPrefixes() {
        val dir = requireNotNull(UniFile.fromFile(temp.root))
        listOf("0001__001.jpg", "0001__003.jpg", "0001.tmp", "00010.jpg").forEach {
            temp.newFile(it).writeText("page")
        }
        assertEquals(null, DownloadWorkDirs.savedPage(dir, "0001"))
        assertEquals(setOf("00010.jpg", "0001.tmp"), temp.root.list()!!.toSet())
    }

    @get:Rule
    val temp = TemporaryFolder()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun interruptedFolderCopyPreservesLegacyTmpAndRetries() {
        val parent = requireNotNull(UniFile.fromFile(temp.root))
        val legacy = temp.newFolder("chapter_tmp").resolve("user.jpg").apply { writeText("user") }
        val publisher = DownloadPublication(context)
        assertThrows(CancellationException::class.java) {
            runBlocking {
                publisher.publish(parent, "chapter", archive = false) { stage ->
                    publisher.createNew(stage, "001.jpg", directory = false)
                    throw CancellationException()
                }
            }
        }
        assertEquals(listOf("chapter_tmp"), temp.root.list()!!.toList())
        runBlocking {
            publisher.publish(parent, "chapter", archive = false) { stage ->
                publisher.createNew(stage, "001.jpg", directory = false).openOutputStream().use { it.write(42) }
            }
        }
        assertEquals(42, temp.root.resolve("chapter/001.jpg").readBytes().single().toInt())
        assertEquals("user", legacy.readText())
    }

    @Test
    fun cbzFinalAndTmpCollisionsPreserveUserBytes() {
        val parent = requireNotNull(UniFile.fromFile(temp.root))
        val final = temp.newFile("chapter.cbz").apply { writeText("original") }
        val legacy = temp.newFile("chapter.cbz_tmp").apply { writeText("legacy") }
        val publisher = DownloadPublication(context)
        assertThrows(FileAlreadyExistsException::class.java) {
            runBlocking { publisher.publish(parent, "chapter", archive = true) { error("Opened existing archive") } }
        }
        assertEquals("original", final.readText())
        final.delete()
        assertThrows(FileAlreadyExistsException::class.java) {
            runBlocking {
                publisher.publish(parent, "chapter", archive = true) { stage ->
                    stage.openOutputStream().use { it.write(42) }
                    final.writeText("created during copy")
                }
            }
        }
        assertEquals("created during copy", final.readText())
        assertEquals("legacy", legacy.readText())
    }

    @Test
    fun invalidatedDestinationCannotPromoteTheStagingArchive() {
        val parent = requireNotNull(UniFile.fromFile(temp.root))
        var current = true
        assertThrows(IOException::class.java) {
            runBlocking {
                DownloadPublication(context).publish(
                    parent,
                    "chapter",
                    archive = true,
                    withDestination = { write ->
                        if (!current) throw IOException("Destination changed")
                        write()
                    },
                ) { stage ->
                    stage.openOutputStream().use { it.write(42) }
                    current = false
                }
            }
        }
        assertEquals(emptyList<String>(), temp.root.list()!!.toList())
    }

    @Test
    fun rawCbzPublishesOnlyAfterWriterCloses() {
        val parent = requireNotNull(UniFile.fromFile(temp.root))
        val final = temp.root.resolve("chapter.cbz")
        runBlocking {
            DownloadPublication(context).publish(parent, "chapter", archive = true) { stage ->
                stage.openOutputStream().use { it.write(42) }
                assertEquals(false, final.exists())
            }
        }
        assertEquals(listOf("chapter.cbz"), temp.root.list()!!.toList())
        assertEquals(42, final.readBytes().single().toInt())
    }

    @Test
    fun safRenameRefusalFailsBothFormatsAndRetainsPrivatePages() {
        val parent = mockk<UniFile>()
        every { parent.findFile(any()) } returns null
        every { parent.uri } returns Uri.parse("content://test/tree/manga")
        val page = temp.newFile("001.jpg").apply { writeText("page") }
        for (archive in listOf(false, true)) {
            val publisher = spyk(DownloadPublication(context))
            val stage = mockk<UniFile>()
            every { publisher.createNew(parent, any(), !archive) } returns stage
            every { stage.renameTo(any()) } returns false
            every { stage.delete() } returns true
            assertThrows(IOException::class.java) {
                runBlocking { publisher.publish(parent, "chapter", archive) { assertEquals("page", page.readText()) } }
            }
            verify(exactly = 1) { stage.delete() }
            assertEquals("page", page.readText())
        }
    }

    @Test
    fun safUniquifiedFinalNameFailsPublication() {
        val parent = mockk<UniFile>()
        every { parent.findFile(any()) } returns null
        every { parent.uri } returns Uri.parse("content://test/tree/manga")
        val publisher = spyk(DownloadPublication(context))
        val stage = mockk<UniFile>()
        every { publisher.createNew(parent, any(), false) } returns stage
        every { stage.renameTo("chapter.cbz") } returns true
        every { stage.name } returns "chapter (1).cbz"
        every { stage.delete() } returns true

        assertThrows(IOException::class.java) {
            runBlocking { publisher.publish(parent, "chapter", archive = true) {} }
        }
        verify(exactly = 1) { stage.delete() }
    }

    @Test
    fun unreadableEmptyAndMetadataOnlyListingsFailPublication() {
        val work = mockk<UniFile>()
        val metadata = requireNotNull(UniFile.fromFile(temp.newFile("ComicInfo.xml")))
        for (listing in listOf(null, emptyArray<UniFile>(), arrayOf(metadata))) {
            every { work.listFiles() } returns listing
            assertThrows(IOException::class.java) { DownloadPublication.completedFiles(work, 1) }
        }
    }

    @Test
    fun bothFormatsUseValidatedSplitPagesAndExcludeTmp() {
        val names = listOf("001__001.jpg", "001__002.jpg", "002.png", "ComicInfo.xml")
        (names + "003.tmp").forEach { temp.newFile(it) }
        val files = DownloadPublication.completedFiles(requireNotNull(UniFile.fromFile(temp.root)), 2)
        assertEquals(names.toSet(), files.map { it.name }.toSet())
    }
}
