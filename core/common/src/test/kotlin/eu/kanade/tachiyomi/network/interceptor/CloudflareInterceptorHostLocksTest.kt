package eu.kanade.tachiyomi.network.interceptor

import android.content.Context
import androidx.core.content.ContextCompat
import eu.kanade.tachiyomi.network.AndroidCookieJar
import io.kotest.matchers.maps.shouldBeEmpty
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import okhttp3.Cookie
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantReadWriteLock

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

    @Test
    fun `a nested request on another thread can obtain exclusive access while the outer request waits`() {
        val cookies = mockk<AndroidCookieJar>()
        val interceptor = CloudflareInterceptor(mockk<Context>(relaxed = true), cookies) { "" }
        val request = Request.Builder().url("https://nested.example/").build()
        val cleared = Cookie.Builder().name("cf_clearance").value("sample").hostOnlyDomain(request.url.host).build()
        val lock = ReentrantReadWriteLock()
        hostLocks(interceptor)[request.url.host] = lock
        val executor = Executors.newSingleThreadExecutor()
        val reply = chainAnswering(request)
        val outer = chainAnswering(request)
        val nested = chainAnswering(request)
        val updated = java.util.concurrent.atomic.AtomicBoolean()
        every { cookies.get(request.url) } answers { if (updated.get()) listOf(cleared) else emptyList() }
        every { nested.proceed(any()) } answers {
            val response = reply.proceed(request)
            if (updated.compareAndSet(false, true)) {
                response.newBuilder().code(403).header("cf-mitigated", "challenge").header("Server", "cloudflare").build()
            } else {
                response
            }
        }
        every { outer.proceed(any()) } answers {
            // Bound the wait so a regression releases the outer read lock and the worker can exit.
            executor.submit<Int> {
                interceptor.intercept(nested).use { it.code }
            }.get(5, TimeUnit.SECONDS).also { check(it == 200) }
            reply.proceed(request)
        }
        try {
            interceptor.intercept(outer).close()
            check(updated.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `a pending request still waits for exclusive work on that host`() = checkWait(registerDuringLookup = false)

    @Test
    fun `a host registered during the first lookup also waits for active work`() = checkWait(registerDuringLookup = true)

    private fun checkWait(registerDuringLookup: Boolean) {
        val cookies = mockk<AndroidCookieJar>()
        val interceptor = CloudflareInterceptor(mockk<Context>(relaxed = true), cookies) { "" }
        val request = Request.Builder().url("https://busy.example/").build()
        val lock = ReentrantReadWriteLock()
        val locks = hostLocks(interceptor)
        if (!registerDuringLookup) locks[request.url.host] = lock
        every { cookies.get(request.url) } answers {
            if (registerDuringLookup) locks.putIfAbsent(request.url.host, lock)
            emptyList()
        }
        val executor = Executors.newSingleThreadExecutor()
        val started = CountDownLatch(1)
        val chain = chainAnswering(request)
        try {
            lock.writeLock().lock()
            val pending = try {
                val result = executor.submit {
                    started.countDown()
                    interceptor.intercept(chain).close()
                }
                check(started.await(5, TimeUnit.SECONDS))
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                while (!lock.hasQueuedThreads() && !result.isDone && System.nanoTime() < deadline) {
                    Thread.sleep(5)
                }
                check(lock.hasQueuedThreads())
                result
            } finally {
                lock.writeLock().unlock()
            }
            pending.get(5, TimeUnit.SECONDS)
        } finally {
            executor.shutdownNow()
        }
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
    private fun hostLocks(interceptor: CloudflareInterceptor): ConcurrentHashMap<String, ReentrantReadWriteLock> =
        CloudflareInterceptor::class.java.getDeclaredField("hostLocks")
            .apply { isAccessible = true }
            .get(interceptor) as ConcurrentHashMap<String, ReentrantReadWriteLock>
}
