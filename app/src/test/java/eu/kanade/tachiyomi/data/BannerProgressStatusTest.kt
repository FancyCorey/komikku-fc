package eu.kanade.tachiyomi.data

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BannerProgressStatusTest {
    @Test
    fun `a new run has no amount until one is known`() = runTest {
        val status = BannerProgressStatus()
        status.start()
        assertEquals(null, status.progress.value)
        status.updateProgress(0.4f)
        assertEquals(0.4f, status.progress.value)
        status.stop()
        status.start()
        assertEquals(null, status.progress.value)
    }
}
