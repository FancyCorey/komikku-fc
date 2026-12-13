package exh.recs

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

// KMK v0.9.4
/**
 * One-time request to open the Focus dialog on For You, sent by Settings › For You › Focus modes right before it
 * switches to the For You tab. It holds at most one request, which the For You page consumes when it is shown.
 * Callers check that the For You tab is visible first, so a request isn't left waiting for a page that doesn't exist.
 */
internal object ForYouFocusRequest {
    private val channel = Channel<Unit>(1, BufferOverflow.DROP_OLDEST)

    val requests: Flow<Unit> = channel.receiveAsFlow()

    fun request() {
        channel.trySend(Unit)
    }
}
