package tachiyomi.domain.taste.interactor

import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.MangaTaste
import tachiyomi.domain.taste.model.MangaTasteUndoReceipt
import tachiyomi.domain.taste.repository.TasteRepository

// KMK -->
class SetMangaTasteBatch(
    private val repository: TasteRepository,
    private val mangaRepository: MangaRepository,
) {
    suspend fun await(mangas: List<Manga>, rating: MangaRating) {
        val now = System.currentTimeMillis()
        mangas.forEach { manga ->
            val persistedManga = mangaRepository.persistedTasteTarget(manga)
            repository.upsertMangaTaste(persistedManga.toTaste(rating, now))
        }
    }

    /** Delivers each successful write before attempting the next member. */
    suspend fun awaitWithUndo(
        mangas: List<Manga>,
        rating: MangaRating,
        onCommitted: (MangaTasteUndoReceipt?) -> Unit,
    ) {
        val now = System.currentTimeMillis()
        mangas.forEach { manga ->
            val persistedManga = mangaRepository.persistedTasteTarget(manga)
            onCommitted(repository.writeMangaTasteWithUndo(persistedManga.toTaste(rating, now)))
        }
    }
}

class InsertMangaTasteIfAbsent(
    private val repository: TasteRepository,
    private val mangaRepository: MangaRepository,
) {
    suspend fun await(manga: Manga, rating: MangaRating): Boolean {
        val persistedManga = mangaRepository.persistedTasteTarget(manga)
        return repository.insertMangaTasteIfAbsent(persistedManga.toTaste(rating, System.currentTimeMillis()))
    }

    suspend fun awaitWithUndo(manga: Manga, rating: MangaRating): MangaTasteUndoReceipt? {
        val persistedManga = mangaRepository.persistedTasteTarget(manga)
        return repository.writeMangaTasteWithUndo(
            persistedManga.toTaste(rating, System.currentTimeMillis()),
            onlyIfAbsent = true,
        )
    }
}

private fun Manga.toTaste(rating: MangaRating, now: Long): MangaTaste = newMangaTaste(id, source, url, title, rating, now)

private suspend fun MangaRepository.persistedTasteTarget(manga: Manga): Manga {
    require(manga.url.isNotBlank()) {
        "A MangaTaste requires a nonblank source URL identity"
    }
    val persistedManga = getMangaByUrlAndSourceId(manga.url, manga.source)
        ?: insertNetworkManga(
            listOf(manga.copy(id = 0L, favorite = false)),
            updateInfo = false,
        ).single()
    check(persistedManga.id > 0L && persistedManga.source == manga.source && persistedManga.url == manga.url) {
        "A MangaTaste requires a persisted Manga row with the same source and URL"
    }
    return persistedManga
}
// KMK <--
