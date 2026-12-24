package eu.kanade.tachiyomi.ui.reader

import exh.util.GroupUndoOutcome
import exh.util.GroupUndoResult
import kotlinx.coroutines.CancellationException

enum class ReaderMainSourceSaveResult {
    SAVED,
    SAVED_LIBRARY_ADD_FAILED,
    FAILED,
}

/** What Undo needs after Use as main. [addedMangaId] is set only when that action added the manga to the library. */
data class ReaderMainSourceUndo(val entryId: String, val addedMangaId: Long?)

enum class ReaderMainSourceUndoResult {
    UNDONE,
    UNDONE_LIBRARY_REMOVE_FAILED,
    CHANGED,
    FAILED,
}

internal suspend fun undoReaderMainSource(
    restoreMain: suspend () -> GroupUndoOutcome,
    restoreLibrary: suspend () -> Boolean,
): ReaderMainSourceUndoResult {
    val outcome = restoreMain()
    if (!outcome.result.membershipRestored) {
        // Without an action type, the entry was already undone or cleared. Trying again can't help.
        val retry = outcome.result == GroupUndoResult.FAILED && outcome.actionType != null
        return if (retry) ReaderMainSourceUndoResult.FAILED else ReaderMainSourceUndoResult.CHANGED
    }
    val libraryRestored = try {
        restoreLibrary()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
    return if (libraryRestored) ReaderMainSourceUndoResult.UNDONE else ReaderMainSourceUndoResult.UNDONE_LIBRARY_REMOVE_FAILED
}

internal suspend fun saveReaderMainSource(
    savePrimary: suspend () -> Boolean,
    updateLibrary: suspend () -> Boolean,
): ReaderMainSourceSaveResult {
    var primarySaved = false
    return try {
        primarySaved = savePrimary()
        when {
            !primarySaved -> ReaderMainSourceSaveResult.FAILED
            updateLibrary() -> ReaderMainSourceSaveResult.SAVED
            else -> ReaderMainSourceSaveResult.SAVED_LIBRARY_ADD_FAILED
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        if (primarySaved) ReaderMainSourceSaveResult.SAVED_LIBRARY_ADD_FAILED else ReaderMainSourceSaveResult.FAILED
    }
}
