package eu.kanade.tachiyomi.network

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

class DownloadFileWithResumeTest {

    @TempDir
    lateinit var dir: File

    private val noProgress = object : ProgressListener {
        override fun update(bytesRead: Long, contentLength: Long, done: Boolean) = Unit
    }

    private fun client(answer: (Request) -> Response) = OkHttpClient.Builder()
        .addInterceptor(Interceptor { chain -> answer(chain.request()) })
        .build()

    private fun response(
        request: Request,
        code: Int,
        body: String,
        range: String? = null,
        etag: String? = null,
        responseBody: ResponseBody = body.toResponseBody(),
    ) = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("")
        .apply {
            range?.let { header("Content-Range", it) }
            etag?.let { header("ETag", it) }
        }
        .body(responseBody)
        .build()

    private fun bodyWithUnreportedLength(text: String) = object : ResponseBody() {
        private val source = Buffer().writeUtf8(text)

        override fun contentType() = null
        override fun contentLength() = -1L
        override fun source(): BufferedSource = source
    }

    private fun download(file: File, isCancelled: () -> Boolean = { false }, answer: (Request) -> Response) =
        NetworkHelper.downloadFileWithResume(client(answer), "https://example.org/a.apk", file, noProgress, isCancelled) { 0L }

    @Test
    fun `a 206 continues after the bytes already saved`() {
        val file = File(dir, "update.apk").apply { writeText("abc") }
        download(file) { request ->
            request.header("Range") shouldBe "bytes=3-"
            response(request, 206, "def", range = "bytes 3-5/6")
        }
        file.readText() shouldBe "abcdef"
    }

    @Test
    fun `missing incorrect and incomplete ranges force a full response`() {
        listOf(null, "bytes 2-4/5", "bytes 3-5/9", "bytes 3-5/*", "bytes 3-6/7").forEach { range ->
            val file = File(dir, "update.apk").apply { writeText("abc") }
            var requests = 0
            download(file) { request ->
                if (requests++ == 0) {
                    request.header("Range") shouldBe "bytes=3-"
                    response(request, 206, "bad", range = range)
                } else {
                    request.header("Range") shouldBe null
                    file.readText() shouldBe "abc"
                    response(request, 200, "replacement")
                }
            }
            requests shouldBe 2
            file.readText() shouldBe "replacement"
        }
    }

    @Test
    fun `a short partial body retries with its validator and rejects a changed representation`() {
        val file = File(dir, "update.apk").apply { writeText("abc") }
        var requests = 0
        download(file) { request ->
            when (requests++) {
                0 -> response(
                    request,
                    206,
                    "d",
                    range = "bytes 3-5/6",
                    etag = "\"first\"",
                    responseBody = bodyWithUnreportedLength("d"),
                )
                1 -> {
                    request.header("Range") shouldBe "bytes=4-"
                    request.header("If-Range") shouldBe "\"first\""
                    response(request, 206, "xy", range = "bytes 4-5/6", etag = "\"second\"")
                }
                else -> {
                    request.header("Range") shouldBe null
                    request.header("If-Range") shouldBe null
                    file.readText() shouldBe "abcd"
                    response(request, 200, "new apk")
                }
            }
        }
        requests shouldBe 3
        file.readText() shouldBe "new apk"
    }

    @Test
    fun `a rejected resume range retries without deleting the saved bytes`() {
        val file = File(dir, "update.apk").apply { writeText("stale") }
        var requests = 0
        download(file) { request ->
            if (requests++ == 0) {
                response(request, 416, "")
            } else {
                request.header("Range") shouldBe null
                file.readText() shouldBe "stale"
                response(request, 200, "new")
            }
        }
        requests shouldBe 2
        file.readText() shouldBe "new"
    }

    @Test
    fun `a 200 to a resumed request replaces the bytes already saved`() {
        val file = File(dir, "update.apk").apply { writeText("abc") }
        download(file) { request -> response(request, 200, "abcdef") }
        file.readText() shouldBe "abcdef"
    }

    @Test
    fun `a 200 shorter than the saved part leaves no stale bytes after it`() {
        val file = File(dir, "update.apk").apply { writeText("stale partial download") }
        download(file) { request -> response(request, 200, "new") }
        file.readText() shouldBe "new"
    }

    @Test
    fun `a cancelled download stops before retrying and writes nothing more`() {
        val file = File(dir, "update.apk").apply { writeText("other download") }
        var cancelled = false
        var requests = 0
        shouldThrow<CancellationException> {
            download(file, isCancelled = { cancelled }) { request ->
                requests++
                cancelled = true
                throw IOException("network lost")
            }
        }
        requests shouldBe 1
        file.readText() shouldBe "other download"
    }

    @Test
    fun `a response that arrives after cancelling leaves the file as it is`() {
        val file = File(dir, "update.apk").apply { writeText("newer download") }
        var cancelled = false
        shouldThrow<CancellationException> {
            download(file, isCancelled = { cancelled }) { request ->
                cancelled = true
                response(request, 200, "old release")
            }
        }
        file.readText() shouldBe "newer download"
    }

    @Test
    fun `a download cancelled while reading writes none of the bytes read after it`() {
        val file = File(dir, "update.apk").apply { writeText("abc") }
        var reads = 0
        shouldThrow<CancellationException> {
            // Cancelled once the response is open, before its first read is written
            download(file, isCancelled = { reads++ >= 2 }) { request -> response(request, 206, "def", range = "bytes 3-5/6") }
        }
        file.readText() shouldBe "abc"
    }

    @Test
    fun `a success without content keeps the saved part`() {
        val file = File(dir, "update.apk").apply { writeText("abc") }
        shouldThrow<IOException> {
            download(file) { request -> response(request, 204, "") }
        }
        file.readText() shouldBe "abc"
    }
}
