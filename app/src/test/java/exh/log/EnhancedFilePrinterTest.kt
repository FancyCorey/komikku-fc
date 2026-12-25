package exh.log

import com.elvishew.xlog.LogLevel
import com.elvishew.xlog.printer.file.naming.FileNameGenerator
import com.hippo.unifile.UniFile
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * A log file left open in the storage folder makes Android kill the app in the background together with the storage
 * provider, so the printer must let go of the file when it has nothing to write.
 */
class EnhancedFilePrinterTest {

    @TempDir
    lateinit var directory: File

    private val open = AtomicInteger()
    private val opened = AtomicInteger()

    private fun document(target: File) = mockk<UniFile> {
        every { name } returns target.name
        every { openOutputStream(any()) } answers {
            stream(target, firstArg())
        }
        every { openOutputStream() } answers { stream(target, false) }
    }

    private fun stream(target: File, append: Boolean): FileOutputStream {
        val result = object : FileOutputStream(target, append) {
            private var closed = false
            override fun close() {
                if (!closed) open.decrementAndGet()
                closed = true
                super.close()
            }
        }
        open.incrementAndGet()
        opened.incrementAndGet()
        return result
    }

    private fun printer(folder: UniFile) = EnhancedFilePrinter.Builder(folder) {
        fileNameGenerator = object : FileNameGenerator {
            override fun isFileNameChangeable() = true
            override fun generateFileName(logLevel: Int, timestamp: Long) = "today.txt"
        }
        flattener { _, _, _, message -> message }
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000L
        while (!condition()) {
            assertTrue(System.nanoTime() < end, "timed out waiting until $what")
            Thread.sleep(20)
        }
    }

    @Test
    fun `the log file is closed when idle and continued afterwards`() {
        val target = File(directory, "today.txt").apply { writeText("earlier launch\n") }
        val folder = mockk<UniFile> {
            every { listFiles() } returns emptyArray()
            every { createFile("today.txt") } returns document(target)
        }
        val printer = printer(folder)

        printer.println(LogLevel.WARN, "tag", "first")
        printer.println(LogLevel.WARN, "tag", "second")
        waitUntil("both lines are written") { target.readLines().size == 3 }
        waitUntil("the file is closed") { open.get() == 0 }
        val before = opened.get()

        printer.println(LogLevel.WARN, "tag", "third")
        waitUntil("the third line is written") { target.readLines().size == 4 }
        waitUntil("the file is closed again") { open.get() == 0 }

        assertEquals(listOf("earlier launch", "first", "second", "third"), target.readLines())
        assertEquals(before + 1, opened.get())
        verify(exactly = 1) { folder.createFile(any()) }
    }

    @Test
    fun `a log file that can no longer be opened is created again`() {
        val target = File(directory, "today.txt")
        val removed = mockk<UniFile> {
            every { name } returns "today.txt"
            every { openOutputStream(any()) } answers { stream(target, firstArg()) } andThenAnswer
                { throw IOException("the file is gone") }
        }
        val folder = mockk<UniFile> {
            every { listFiles() } returns emptyArray()
            every { createFile("today.txt") } returnsMany listOf(removed, document(target))
        }
        val printer = printer(folder)

        printer.println(LogLevel.WARN, "tag", "first")
        waitUntil("the file is closed") { opened.get() == 1 && open.get() == 0 }
        printer.println(LogLevel.WARN, "tag", "second")
        waitUntil("the second line is written") { target.readLines() == listOf("first", "second") }
        waitUntil("the new file is closed") { open.get() == 0 }

        verify(exactly = 2) { folder.createFile(any()) }
    }
}
