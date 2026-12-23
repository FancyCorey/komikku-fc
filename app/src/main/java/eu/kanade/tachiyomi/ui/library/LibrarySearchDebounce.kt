package eu.kanade.tachiyomi.ui.library

import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

// KMK -->
/**
 * Debounces typing, but lets the first value through at once. The first search value is the restored
 * query, so waiting for it only delays the first Library content.
 */
@OptIn(FlowPreview::class)
internal fun <T> Flow<T>.debounceAfterFirst(timeoutMillis: Long): Flow<T> = flow {
    var first = true
    emitAll(
        debounce {
            if (first) {
                first = false
                0L
            } else {
                timeoutMillis
            }
        },
    )
}
// KMK <--
