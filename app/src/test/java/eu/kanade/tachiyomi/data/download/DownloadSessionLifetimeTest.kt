package eu.kanade.tachiyomi.data.download

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DownloadSessionLifetimeTest {
    @Test
    fun observerEndsWithItsSessionOrWorker() = runBlocking {
        withTimeout(5000) {
            for (finish in listOf("complete", "pause", "cancel worker")) {
                val session = Job()
                val ready = CompletableDeferred<Unit>()
                var released = false
                val worker = async {
                    monitorDownloadSession(session, { it.cancel() }) {
                        try {
                            ready.complete(Unit)
                            awaitCancellation()
                        } finally {
                            released = true
                        }
                    }
                }
                ready.await()
                when (finish) {
                    "complete" -> session.complete()
                    "pause" -> session.cancel()
                    else -> worker.cancelAndJoin()
                }
                worker.join()
                assertTrue(released)
                assertTrue(!session.isActive)
            }
        }
    }
}
