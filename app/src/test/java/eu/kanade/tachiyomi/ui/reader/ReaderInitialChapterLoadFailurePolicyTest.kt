package eu.kanade.tachiyomi.ui.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.IOException
import java.util.NoSuchElementException

class ReaderInitialChapterLoadFailurePolicyTest {
    @Test
    fun wrappedFailuresStayDistinctFromOfflineAndPrivatePayloads() {
        val policy = ReaderInitialChapterLoadFailurePolicy
        val missing = ReaderInitialChapterLoadFailurePolicy.SourceMissing("private")
        assertEquals("SOURCE_MISSING", policy.category(Exception(missing), offline = true).name)
        assertEquals("RESPONSE", policy.category(Exception(kotlinx.serialization.SerializationException("private"))).name)
        assertEquals("LIMIT", policy.category(eu.kanade.tachiyomi.network.HttpException(429)).name)
        assertEquals("OFFLINE", policy.category(java.net.UnknownHostException(), offline = true).name)
        assertEquals("TIMEOUT", policy.category(java.net.SocketTimeoutException()).name)
        assertEquals("FILE", policy.category(java.io.FileNotFoundException(), offline = true).name)
        assertEquals("SERVER", policy.category(eu.kanade.tachiyomi.network.HttpException(503)).name)
        assertEquals("EMPTY", policy.category(ReaderInitialChapterLoadFailurePolicy.EmptyChapterPages("private")).name)
    }

    @Test
    fun `missing chapter is classified without reading its message`() {
        assertEquals(
            ReaderInitialChapterLoadFailurePolicy.Category.MISSING_CHAPTER,
            ReaderInitialChapterLoadFailurePolicy.category(NoSuchElementException("private chapter URL")),
        )
    }

    @Test
    fun `io failures are bounded to the io category`() {
        assertEquals(
            ReaderInitialChapterLoadFailurePolicy.Category.IO,
            ReaderInitialChapterLoadFailurePolicy.category(IOException("private source URL")),
        )
    }

    @Test
    fun `unknown failures do not expose a payload category`() {
        assertEquals(
            ReaderInitialChapterLoadFailurePolicy.Category.UNKNOWN,
            ReaderInitialChapterLoadFailurePolicy.category(IllegalStateException("private value")),
        )
    }
}
