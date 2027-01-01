package exh.recs

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Only gate new screen work. Downloads, explicit checks and in-flight source deadlines stay independent. */
internal class ForYouVisibility {
    private val visible = MutableStateFlow(true)

    val isVisible: Boolean get() = visible.value

    fun setVisible(value: Boolean) {
        visible.value = value
    }

    suspend fun awaitVisible() {
        visible.first { it }
    }

    suspend inline fun <T> withVisibleSlot(slots: Semaphore, block: () -> T): T {
        while (true) {
            awaitVisible()
            slots.withPermit {
                // The app may have stopped while queued. Never park holding a slot needed by enrichment.
                if (isVisible) return block()
            }
        }
    }

    companion object {
        val process = ForYouVisibility()
    }
}
