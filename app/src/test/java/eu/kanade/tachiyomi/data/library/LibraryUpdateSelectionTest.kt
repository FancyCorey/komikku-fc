package eu.kanade.tachiyomi.data.library

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

class LibraryUpdateSelectionTest {
    @TempDir
    lateinit var root: File

    @Test
    fun `overlapping refresh requests survive shuffled retries cancellations and reopenings`() {
        repeat(16) { seed ->
            val random = kotlin.random.Random(seed)
            val entries = (1L..6L).associate { id ->
                UUID(seed.toLong(), id) to (1L..80L).filter { random.nextBoolean() }.toSet()
            }.toMutableMap()
            entries.forEach { (request, ids) -> LibraryUpdateSelection(root, request).write(ids) }
            for (request in entries.keys.shuffled(random)) {
                val cancelled = LibraryUpdateSelection(root, request)
                cancelled.remove()
                entries.remove(request)
                assertThrows(FileNotFoundException::class.java) { cancelled.read() }
                entries.forEach { (other, ids) ->
                    if (random.nextBoolean()) LibraryUpdateSelection(root, other).write(ids)
                    assertEquals(ids, LibraryUpdateSelection(root, other).read(), "seed=$seed cancelled=$request")
                }
            }
        }
    }

    @Test
    fun `large sparse selection survives reopening and is isolated by request ID`() {
        val request = UUID.randomUUID()
        val selected = (1L..5_000L).mapTo(mutableSetOf()) { it * 971_251_007L }
        LibraryUpdateSelection(root, request).write(selected)
        val other = LibraryUpdateSelection(root, UUID.randomUUID())
        other.write(setOf(1L))
        assertEquals(selected, LibraryUpdateSelection(root, request).read())
        assertEquals(setOf(1L), other.read())

        LibraryUpdateSelection(root, request).remove()
        assertThrows(FileNotFoundException::class.java) { LibraryUpdateSelection(root, request).read() }
        assertEquals(setOf(1L), other.read())
    }

    @Test
    fun `truncated or malformed selection fails instead of becoming a global refresh`() {
        val selection = LibraryUpdateSelection(root, UUID.randomUUID())
        selection.write(setOf(1L))
        val file = root.listFiles()!!.single()
        for (invalid in listOf("", "2\n1\n", "1\nabc\n", "2\n1\n1\n", "1\n-1\n")) {
            file.writeText(invalid)
            assertThrows(IllegalStateException::class.java) { selection.read() }
        }
    }
}
