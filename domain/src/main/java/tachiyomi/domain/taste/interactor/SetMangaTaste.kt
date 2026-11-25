package tachiyomi.domain.taste.interactor

import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.MangaTaste
import tachiyomi.domain.taste.model.MangaTasteUndoReceipt
import tachiyomi.domain.taste.repository.TasteRepository

// KMK -->
class SetMangaTaste(
    private val repository: TasteRepository,
) {
    suspend fun await(mangaId: Long, source: Long, url: String, title: String, rating: MangaRating) {
        repository.upsertMangaTaste(newMangaTaste(mangaId, source, url, title, rating))
    }

    suspend fun awaitWithUndo(mangaId: Long, source: Long, url: String, title: String, rating: MangaRating): MangaTasteUndoReceipt? =
        repository.writeMangaTasteWithUndo(newMangaTaste(mangaId, source, url, title, rating))

    suspend fun undo(receipt: MangaTasteUndoReceipt): Boolean = repository.undoMangaTaste(receipt)
}

internal fun newMangaTaste(
    mangaId: Long,
    source: Long,
    url: String,
    title: String,
    rating: MangaRating,
    now: Long = System.currentTimeMillis(),
): MangaTaste = MangaTaste(mangaId, source, url, title, rating.value, now, now)
// KMK <--
