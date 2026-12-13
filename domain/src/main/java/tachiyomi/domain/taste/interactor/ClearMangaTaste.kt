package tachiyomi.domain.taste.interactor

import tachiyomi.domain.taste.model.MangaTasteClearReceipt
import tachiyomi.domain.taste.repository.TasteRepository

// KMK -->
class ClearMangaTaste(
    private val repository: TasteRepository,
) {
    suspend fun await(mangaId: Long) = repository.deleteMangaTaste(mangaId)

    suspend fun await(source: Long, url: String) = repository.deleteMangaTaste(source, url)

    suspend fun awaitWithUndo(source: Long, url: String) = repository.deleteMangaTasteWithUndo(source, url)

    suspend fun undo(receipt: MangaTasteClearReceipt) = repository.undoMangaTasteClear(receipt)
}
// KMK <--
