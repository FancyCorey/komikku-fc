package eu.kanade.tachiyomi.data.library

import java.io.File
import java.util.UUID

/** Persists the exact selected IDs outside WorkManager's size-limited input and Android backups. */
internal class LibraryUpdateSelection(root: File, requestId: UUID) {
    private val file = File(root, "library-refresh-$requestId.ids")

    fun write(ids: Set<Long>) {
        require(ids.isNotEmpty() && ids.all { it > 0 })
        try {
            file.bufferedWriter().use { writer ->
                writer.appendLine(ids.size.toString())
                ids.forEach { writer.appendLine(it.toString()) }
            }
        } catch (error: Exception) {
            remove()
            throw error
        }
    }

    fun read(): Set<Long> = file.bufferedReader().use { reader ->
        val expected = reader.readLine()?.toIntOrNull()
        check(expected != null && expected > 0) { "Missing library refresh selection" }
        val ids = mutableSetOf<Long>()
        reader.lineSequence().forEach { line ->
            val id = line.toLongOrNull()
            check(id != null && id > 0 && ids.add(id)) { "Invalid library refresh selection" }
        }
        check(ids.size == expected) { "Incomplete library refresh selection" }
        ids
    }

    fun remove() {
        file.delete()
    }
}
