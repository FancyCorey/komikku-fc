package mihon.core.archive

import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class ArchiveInputStreamBulkReadDeviceTest {

    @get:Rule
    val cache = TemporaryFolder.builder()
        .parentFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
        .assureDeletion()
        .build()

    @Test
    fun bulkReadsRespectOffsetsLengthsAndEof() {
        val file = cache.newFile("entry.zip")
        val entryName = "note.txt"
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(entryName))
            zip.write("hello".encodeToByteArray())
            zip.closeEntry()
        }

        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            ArchiveReader(descriptor).use { reader ->
                checkNotNull(reader.getInputStream(entryName)).use { input ->
                    assertTrue(input is ArchiveInputStream)
                    val bytes = "________".encodeToByteArray()

                    assertEquals(2, input.read(bytes, 2, 2))
                    assertArrayEquals("__he____".encodeToByteArray(), bytes)
                    assertEquals(0, input.read(bytes, 5, 0))
                    assertArrayEquals("__he____".encodeToByteArray(), bytes)

                    assertEquals(3, input.read(bytes, 4, 4))
                    assertArrayEquals("__hello_".encodeToByteArray(), bytes)
                    assertEquals(-1, input.read(bytes, 1, 2))
                    assertEquals(0, input.read(bytes, bytes.size, 0))
                    assertArrayEquals("__hello_".encodeToByteArray(), bytes)
                }
            }
        }
    }
}
