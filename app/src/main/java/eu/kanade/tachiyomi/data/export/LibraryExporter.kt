package eu.kanade.tachiyomi.data.export

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tachiyomi.domain.manga.model.Manga

object LibraryExporter {

    data class ExportOptions(
        val includeTitle: Boolean,
        val includeAuthor: Boolean,
        val includeArtist: Boolean,
        val scope: ExportScope = ExportScope.All,
    ) {
        val hasColumns: Boolean get() = includeTitle || includeAuthor || includeArtist
    }

    sealed interface ExportScope {
        data object All : ExportScope
        data object Uncategorized : ExportScope
        data class Category(val ids: Set<Long>) : ExportScope
    }

    fun filterFavorites(
        favorites: List<Manga>,
        scope: ExportScope,
        categoriesByManga: Map<Long, Set<Long>>,
    ): List<Manga> = favorites.filter { manga ->
        when (scope) {
            ExportScope.All -> true
            ExportScope.Uncategorized -> categoriesByManga[manga.id]?.isEmpty() == true
            is ExportScope.Category -> categoriesByManga[manga.id]?.any(scope.ids::contains) == true
        }
    }

    // KMK -->
    // `exportToCsv` previously called its
    // `onExportComplete` success callback unconditionally, even when `openOutputStream(uri)` returned
    // null (a real, truthful destination-open failure) -- reporting "library exported" for a write
    // that never happened. Now returns a typed result the caller must inspect instead of an
    // always-fired callback, and rethrows `CancellationException` rather than letting a cancelled
    // write silently report either outcome.
    sealed interface ExportOutcome {
        data object Success : ExportOutcome
        data object Empty : ExportOutcome
        data object WriteFailed : ExportOutcome
    }

    suspend fun exportToCsv(
        context: Context,
        uri: Uri,
        favorites: List<Manga>,
        options: ExportOptions,
    ): ExportOutcome = withContext(Dispatchers.IO) {
        if (favorites.isEmpty() || !options.hasColumns) return@withContext ExportOutcome.Empty
        try {
            val stream = context.contentResolver.openOutputStream(uri) ?: return@withContext ExportOutcome.WriteFailed
            stream.bufferedWriter(Charsets.UTF_8).use { writer ->
                favorites.forEachIndexed { index, manga ->
                    if (index > 0) writer.write("\r\n")
                    val fields = buildList {
                        if (options.includeTitle) add(manga.title)
                        if (options.includeAuthor) add(manga.author)
                        if (options.includeArtist) add(manga.artist)
                    }
                    writer.write(fields.joinToString(",") { escapeField(it) })
                }
            }
            ExportOutcome.Success
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ExportOutcome.WriteFailed
        }
    }
    // KMK <--

    private val escapeRequired = listOf("\r", "\n", "\"", ",")

    private fun escapeField(value: String?): String {
        if (value.isNullOrBlank()) return ""
        if (escapeRequired.none { it in value }) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }
}
