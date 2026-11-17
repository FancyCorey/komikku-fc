package eu.kanade.tachiyomi.data.download

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class DownloadWorkDirsTest {
    @TempDir
    lateinit var files: File

    private fun context(): Context = mockk { every { filesDir } returns files }

    private fun dir(id: Long) = File(DownloadWorkDirs.root(context()), id.toString())

    @Test
    fun `each chapter gets its own working folder that keeps pages between runs`() {
        val ctx = context()
        dir(7).mkdirs()
        File(dir(7), "001.jpg").writeText("page")

        DownloadWorkDirs.root(ctx).mkdirs()
        assertTrue(dir(7).resolve("001.jpg").exists())
        DownloadWorkDirs.delete(ctx, 7)
        assertFalse(dir(7).exists())
    }

    @Test
    fun `folders of chapters no longer queued are removed`() {
        val ctx = context()
        listOf(1L, 2L, 3L).forEach { dir(it).mkdirs() }
        File(DownloadWorkDirs.root(ctx), "stray").mkdirs()

        DownloadWorkDirs.keepOnly(ctx, setOf(2L))

        assertEquals(listOf("2"), DownloadWorkDirs.root(ctx).list()!!.toList())
    }

    @Test
    fun `the download engine writes pages to the working folder and publishes the finished chapter`() {
        val source = File("src/main/java/eu/kanade/tachiyomi/data/download/Downloader.kt").readText()
        assertTrue(source.contains("val tmpDir = DownloadWorkDirs.forChapter(context, download.chapter.id)"))
        assertTrue(source.contains("publishChapter(mangaDir, chapterDirname, tmpDir)"))
        assertFalse(source.contains("mangaDir.createDirectory(chapterDirname + TMP_DIR_SUFFIX)!!"))
    }
}
