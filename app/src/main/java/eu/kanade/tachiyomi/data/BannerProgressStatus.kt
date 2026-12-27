package eu.kanade.tachiyomi.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.stateIn

open class BannerProgressStatus {
    private val scope = CoroutineScope(Dispatchers.IO)

    private val _isRunning = MutableStateFlow(false)

    /** Persistence work needs the operation state before the UI debounce. */
    internal val isActive = _isRunning.asStateFlow()

    val isRunning = _isRunning
        .debounce(1000L) // Don't notify if it finishes quickly enough
        .stateIn(scope, SharingStarted.WhileSubscribed(), false)

    suspend fun start() {
        progress.emit(null)
        _isRunning.emit(true)
    }

    suspend fun stop() {
        _isRunning.emit(false)
    }

    /** Null until a real amount is known, so the banner never sits on 0%. */
    val progress = MutableStateFlow<Float?>(null)

    suspend fun updateProgress(progress: Float) {
        this.progress.emit(progress)
    }
}

class LibraryUpdateStatus : BannerProgressStatus()
class SyncStatus : BannerProgressStatus()
class BackupRestoreStatus : BannerProgressStatus()
