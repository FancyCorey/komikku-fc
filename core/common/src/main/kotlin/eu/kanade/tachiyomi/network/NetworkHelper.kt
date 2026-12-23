package eu.kanade.tachiyomi.network

import android.content.Context
import eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor
import eu.kanade.tachiyomi.network.interceptor.MangaDexUserAgentInterceptor
import eu.kanade.tachiyomi.network.interceptor.UncaughtExceptionInterceptor
import eu.kanade.tachiyomi.network.interceptor.UserAgentInterceptor
import exh.log.EHLogLevel
import logcat.LogPriority
import okhttp3.Cache
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import okio.IOException
import tachiyomi.core.common.util.system.logcat
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.pow
import kotlin.random.Random

/* SY --> */ open /* SY <-- */ class NetworkHelper(
    private val context: Context,
    private val preferences: NetworkPreferences,
) {

    /* SY --> */ open /* SY <-- */val cookieJar = AndroidCookieJar()

    /**
     * Timeout in unit of seconds.
     */
    private /* KMK --> */ fun /* KMK <-- */ clientBuilder(
        // KMK -->
        connectTimeout: Long = 30,
        readTimeout: Long = 30,
        callTimeout: Long = 120,
        // KMK <--
    ): OkHttpClient.Builder = run {
        val builder = OkHttpClient.Builder()
            .cookieJar(cookieJar)
            // KMK -->
            .connectTimeout(connectTimeout, TimeUnit.SECONDS)
            .readTimeout(readTimeout, TimeUnit.SECONDS)
            .callTimeout(callTimeout, TimeUnit.SECONDS)
            // KMK <--
            .cache(
                Cache(
                    directory = File(context.cacheDir, "network_cache"),
                    maxSize = 5L * 1024 * 1024, // 5 MiB
                ),
            )
            .addInterceptor(UncaughtExceptionInterceptor())
            // KMK -->
            .addUserAgentInterceptors(::defaultUserAgentProvider)
        // KMK <--

        // KMK -->
        if (EHLogLevel.isExtraLogging()) {
            // KMK <--
            val httpLoggingInterceptor = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.HEADERS
            }
            builder.addNetworkInterceptor(httpLoggingInterceptor)
        }

        when (preferences.dohProvider.get()) {
            PREF_DOH_CLOUDFLARE -> builder.dohCloudflare()
            PREF_DOH_GOOGLE -> builder.dohGoogle()
            PREF_DOH_ADGUARD -> builder.dohAdGuard()
            PREF_DOH_QUAD9 -> builder.dohQuad9()
            PREF_DOH_ALIDNS -> builder.dohAliDNS()
            PREF_DOH_DNSPOD -> builder.dohDNSPod()
            PREF_DOH_360 -> builder.doh360()
            PREF_DOH_QUAD101 -> builder.dohQuad101()
            PREF_DOH_MULLVAD -> builder.dohMullvad()
            PREF_DOH_CONTROLD -> builder.dohControlD()
            PREF_DOH_NJALLA -> builder.dohNajalla()
            PREF_DOH_SHECAN -> builder.dohShecan()
            else -> builder
        }
    }

    /* SY --> */ open /* SY <-- */ val client /* KMK --> */ by lazy /* KMK <-- */ {
        clientBuilder()
            .addInterceptor(
                CloudflareInterceptor(context, cookieJar, ::defaultUserAgentProvider),
            )
            .build()
    }

    // KMK -->
    /**
     * Timeout in unit of seconds.
     */
    private fun clientWithTimeOut(
        connectTimeout: Long = 30,
        readTimeout: Long = 30,
        callTimeout: Long = 120,
    ) = clientBuilder(connectTimeout, readTimeout, callTimeout)
        .addInterceptor(
            CloudflareInterceptor(context, cookieJar, ::defaultUserAgentProvider),
        )
        .build()

    fun downloadFileWithResume(url: String, outputFile: File, progressListener: ProgressListener) {
        downloadFileWithResume(url, outputFile, progressListener) { false }
    }

    /**
     * Downloads a file with retry and resume support. Checks [isCancelled] before writing each read
     * and before each retry so a cancelled attempt stops writing to [outputFile].
     */
    fun downloadFileWithResume(
        url: String,
        outputFile: File,
        progressListener: ProgressListener,
        isCancelled: () -> Boolean,
    ) {
        downloadFileWithResume(clientWithTimeOut(callTimeout = 120), url, outputFile, progressListener, isCancelled)
    }
    // KMK <--

    /**
     * @deprecated Since extension-lib 1.5
     */
    @Deprecated("The regular client handles Cloudflare by default", ReplaceWith("client"))
    @Suppress("UNUSED")
    /* SY --> */
    open /* SY <-- */val cloudflareClient: OkHttpClient
        get() = client

    fun defaultUserAgentProvider() = preferences.defaultUserAgent.get().trim()

    companion object {
        // KMK -->
        private const val MAX_RETRY = 5
        private const val BACKOFF_CHECK_INTERVAL_MS = 250L

        /** [downloadFileWithResume] with [client], so it can be tested without Android. */
        internal fun downloadFileWithResume(
            client: OkHttpClient,
            url: String,
            outputFile: File,
            progressListener: ProgressListener,
            isCancelled: () -> Boolean,
            backoff: (attempt: Int) -> Long = { calculateExponentialBackoff(it) },
        ) {
            var resumeAllowed = true
            var validator: String? = null

            repeat(MAX_RETRY) { attempt ->
                if (isCancelled()) throw CancellationException("Download cancelled")
                try {
                    val offset = if (resumeAllowed) outputFile.length() else 0L
                    val headers = Headers.Builder().add("Accept-Encoding", "identity")
                    if (offset > 0L) {
                        headers.add("Range", "bytes=$offset-")
                        validator?.let { headers.add("If-Range", it) }
                    }

                    val request = GET(url = url, headers = headers.build())
                    val call = client.newCachelessCallWithProgress(request, progressListener)
                    call.execute().use { response ->
                        if (isCancelled()) throw CancellationException("Download cancelled")
                        val bodyLength = response.body.contentLength()
                        val etag = response.header("ETag")
                        val strongEtag = etag?.takeIf { it.length >= 2 && it.first() == '"' && it.last() == '"' }
                        val expectedBytes = when (response.code) {
                            200 -> {
                                validator = strongEtag
                                resumeAllowed = true
                                bodyLength
                            }
                            206 -> {
                                val rangeLength = completeRangeLength(response.header("Content-Range"), offset)
                                if (
                                    rangeLength == null ||
                                    (bodyLength >= 0L && bodyLength != rangeLength) ||
                                    (validator != null && etag != null && etag != validator)
                                ) {
                                    resumeAllowed = false
                                    throw IOException("Invalid partial download response")
                                }
                                if (validator == null) {
                                    validator = strongEtag
                                }
                                rangeLength
                            }
                            else -> {
                                if (response.code == 416) resumeAllowed = false
                                throw IOException("Unexpected response code: ${response.code}")
                            }
                        }

                        val startPosition = if (response.code == 206) offset else 0L
                        saveResponseToFile(response, outputFile, startPosition, expectedBytes) {
                            isCancelled().also { cancelled -> if (cancelled) call.cancel() }
                        }
                        return
                    }
                } catch (e: IOException) {
                    if (isCancelled()) throw CancellationException("Download cancelled")
                    logcat(LogPriority.ERROR) { "Download interrupted: ${e.message}" }
                    if (attempt < MAX_RETRY - 1) sleepUnlessCancelled(backoff(attempt), isCancelled)
                }
            }
            throw IOException("Max retry attempts reached.")
        }

        private val contentRangePattern = Regex("""bytes (\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)

        private fun completeRangeLength(header: String?, offset: Long): Long? {
            if (offset <= 0L || header == null) return null
            val match = contentRangePattern.matchEntire(header) ?: return null
            val start = match.groupValues[1].toLongOrNull() ?: return null
            val end = match.groupValues[2].toLongOrNull() ?: return null
            val total = match.groupValues[3].toLongOrNull() ?: return null
            if (start != offset || end < start || end != total - 1L) return null
            return total - offset
        }

        // Helper function to save data incrementally
        private fun saveResponseToFile(
            response: Response,
            outputFile: File,
            startPosition: Long,
            expectedBytes: Long,
            isCancelled: () -> Boolean,
        ) {
            val body = response.body

            // Use RandomAccessFile to write from specific position
            RandomAccessFile(outputFile, "rw").use { file ->
                if (startPosition == 0L) file.setLength(0)
                file.seek(startPosition)
                body.byteStream().use { input ->
                    val buffer = ByteArray(8 * 1024)
                    var written = 0L
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        if (isCancelled()) throw CancellationException("Download cancelled")
                        if (expectedBytes >= 0L && bytesRead > expectedBytes - written) {
                            throw IOException("Download exceeded its declared length")
                        }
                        file.write(buffer, 0, bytesRead)
                        written += bytesRead
                    }
                    if (expectedBytes >= 0L && written != expectedBytes) {
                        throw IOException("Download ended before its declared length")
                    }
                }
            }
        }

        // Wait before a retry, ending early once the download is cancelled
        private fun sleepUnlessCancelled(delay: Long, isCancelled: () -> Boolean) {
            val until = System.currentTimeMillis() + delay
            while (true) {
                if (isCancelled()) throw CancellationException("Download cancelled")
                val left = until - System.currentTimeMillis()
                if (left <= 0) return
                Thread.sleep(left.coerceAtMost(BACKOFF_CHECK_INTERVAL_MS))
            }
        }

        // Helper function to calculate exponential backoff with jitter
        private fun calculateExponentialBackoff(attempt: Int, baseDelay: Long = 1000L, maxDelay: Long = 32000L): Long {
            // Calculate the exponential delay
            val delay = baseDelay * 2.0.pow(attempt).toLong()
            logcat(LogPriority.ERROR) { "Exponential backoff delay: $delay ms" }
            // Apply jitter by adding a random value to avoid synchronized retries in distributed systems
            return (delay + Random.nextLong(0, 1000)).coerceAtMost(maxDelay)
        }

        /**
         * Adds the User-Agent interceptors in the order the shared client needs: [MangaDexUserAgentInterceptor]
         * first, because MangaDex challenges the default browser User-Agent and [UserAgentInterceptor] only fills
         * in a User-Agent that is still missing.
         */
        internal fun OkHttpClient.Builder.addUserAgentInterceptors(
            defaultUserAgentProvider: () -> String,
        ): OkHttpClient.Builder = this
            .addInterceptor(MangaDexUserAgentInterceptor())
            .addInterceptor(UserAgentInterceptor(defaultUserAgentProvider))
        // KMK <--
    }
}
