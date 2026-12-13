package eu.kanade.tachiyomi.network.interceptor

import android.content.Context
import androidx.core.content.ContextCompat
import eu.kanade.tachiyomi.network.AndroidCookieJar
import io.kotest.matchers.maps.shouldBeEmpty
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentHashMap

class CloudflareInterceptorHostLocksTest {

    @BeforeEach
    fun setUp() {
        mockkStatic(ContextCompat::class)
        every { ContextCompat.getMainExecutor(any()) } returns mockk(relaxed = true)
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(ContextCompat::class)
    }

    @Test
    fun `hosts that never return a challenge keep no lock`() {
        val interceptor = CloudflareInterceptor(mockk<Context>(relaxed = true), mockk<AndroidCookieJar>(relaxed = true)) { "" }

        listOf("a.example", "b.example", "cdn.example").forEach { host ->
            interceptor.intercept(chainAnswering(Request.Builder().url("https://$host/").build())).close()
        }

        hostLocks(interceptor).shouldBeEmpty()
    }

    private fun chainAnswering(request: Request): Interceptor.Chain = mockk {
        every { request() } returns request
        every { proceed(any()) } answers {
            Response.Builder()
                .request(firstArg())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("".toResponseBody())
                .build()
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun hostLocks(interceptor: CloudflareInterceptor): Map<String, Any> =
        CloudflareInterceptor::class.java.getDeclaredField("hostLocks")
            .apply { isAccessible = true }
            .get(interceptor) as ConcurrentHashMap<String, Any>
}
