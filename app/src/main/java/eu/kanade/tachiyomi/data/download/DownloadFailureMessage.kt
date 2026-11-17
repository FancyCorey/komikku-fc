package eu.kanade.tachiyomi.data.download

import android.content.Context
import eu.kanade.tachiyomi.network.HttpException
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import java.net.SocketTimeoutException
import java.net.UnknownHostException

// KMK v0.9.0 -->
/**
 * The reason shown when a chapter or page fails to download. Only the app's own wording is shown: a site's HTTP status, a
 * timeout, no connection, no pages. Anything else, including a source's own error text, stays "unexpected error".
 */
internal object DownloadFailureMessage {
    enum class Kind { HTTP, TIMEOUT, OFFLINE, NO_PAGES, UNKNOWN }

    fun kind(error: Throwable, noPagesMessage: String): Pair<Kind, Int?> {
        val cause = generateSequence(error) { it.cause }.take(5)
        cause.firstNotNullOfOrNull { it as? HttpException }?.let { return Kind.HTTP to it.code }
        if (cause.any { it is SocketTimeoutException }) return Kind.TIMEOUT to null
        if (cause.any { it is UnknownHostException }) return Kind.OFFLINE to null
        if (error.message == noPagesMessage) return Kind.NO_PAGES to null
        return Kind.UNKNOWN to null
    }

    fun of(context: Context, error: Throwable): String {
        val noPages = context.stringResource(MR.strings.page_list_empty_error)
        val (kind, code) = kind(error, noPages)
        return when (kind) {
            Kind.HTTP -> context.stringResource(KMR.strings.download_failed_http, code ?: 0)
            Kind.TIMEOUT -> context.stringResource(KMR.strings.download_failed_timeout)
            Kind.OFFLINE -> context.stringResource(KMR.strings.download_failed_offline)
            Kind.NO_PAGES -> noPages
            Kind.UNKNOWN -> context.stringResource(MR.strings.download_notifier_unknown_error)
        }
    }
}
// KMK <--
