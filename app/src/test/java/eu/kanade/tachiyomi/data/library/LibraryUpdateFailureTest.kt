package eu.kanade.tachiyomi.data.library

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException

class LibraryUpdateFailureTest {
    @Test
    fun `source cancellation and ordinary failure allow the next title`() = runTest {
        checkLibraryUpdateFailure(CancellationException("Extension cancelled its request"))
        checkLibraryUpdateFailure(IOException("Extension request failed"))
    }

    @Test
    fun `worker cancellation still propagates`() = runTest {
        var propagated = false
        launch {
            cancel()
            propagated = runCatching { checkLibraryUpdateFailure(IOException()) }.exceptionOrNull() is CancellationException
        }.join()
        assertTrue(propagated)
    }

    @Test
    fun `fatal errors still propagate`() = runTest {
        val fatal = OutOfMemoryError()
        assertTrue(runCatching { checkLibraryUpdateFailure(fatal) }.exceptionOrNull() === fatal)
    }
}
