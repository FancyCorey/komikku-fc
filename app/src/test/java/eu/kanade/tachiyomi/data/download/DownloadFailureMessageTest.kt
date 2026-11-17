package eu.kanade.tachiyomi.data.download

import eu.kanade.tachiyomi.network.HttpException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class DownloadFailureMessageTest {
    private val noPages = "No pages found"

    private fun kind(e: Throwable) = DownloadFailureMessage.kind(e, noPages)

    @Test
    fun `known failures get their own reason`() {
        assertEquals(DownloadFailureMessage.Kind.HTTP to 403, kind(HttpException(403)))
        assertEquals(DownloadFailureMessage.Kind.HTTP to 429, kind(IOException("wrapped", HttpException(429))))
        assertEquals(DownloadFailureMessage.Kind.TIMEOUT to null, kind(SocketTimeoutException("timeout")))
        assertEquals(DownloadFailureMessage.Kind.OFFLINE to null, kind(UnknownHostException("site.example")))
        assertEquals(DownloadFailureMessage.Kind.NO_PAGES to null, kind(Exception(noPages)))
    }

    @Test
    fun `a source's own error text is never shown`() {
        assertEquals(DownloadFailureMessage.Kind.UNKNOWN to null, kind(Exception("token=abc https://site.example/secret")))
    }
}
