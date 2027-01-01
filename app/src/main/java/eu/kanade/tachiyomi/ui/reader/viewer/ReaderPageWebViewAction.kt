package eu.kanade.tachiyomi.ui.reader.viewer

import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import eu.kanade.presentation.webview.isAllowedWebUrl
import eu.kanade.tachiyomi.source.baseUrlOrNull
import eu.kanade.tachiyomi.source.getHomeUrlOrNull
import eu.kanade.tachiyomi.ui.reader.loader.HttpPageLoader
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.webview.WebViewActivity
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR

internal fun TextView.bindPageWebViewAction(page: ReaderPage?, siteCheck: Boolean, defaultSourceId: Long?) {
    // The page can belong to a different source in a merged title or to the next chapter in a continuous viewer.
    val chapter = page?.chapter
    val source = (chapter?.pageLoader as? HttpPageLoader)?.source
    val url = resolvePageWebViewUrl(
        imageUrl = page?.imageUrl,
        siteCheck = siteCheck,
        chapterUrl = {
            if (source == null || chapter == null) {
                null
            } else {
                runCatching { source.getChapterUrl(chapter.chapter) }.getOrNull()
            }
        },
        sourceUrl = {
            source?.getHomeUrlOrNull()?.takeIf(::isAllowedWebUrl) ?: source?.baseUrlOrNull()
        },
    )
    val sourceId = source?.id ?: defaultSourceId
    isVisible = url != null
    setOnClickListener(
        url?.let { target ->
            View.OnClickListener {
                context.startActivity(WebViewActivity.newIntent(context, target, sourceId))
            }
        },
    )
    text = context.stringResource(if (siteCheck) KMR.strings.site_check_open else MR.strings.action_open_in_web_view)
}

internal fun resolvePageWebViewUrl(
    imageUrl: String?,
    siteCheck: Boolean,
    chapterUrl: () -> String?,
    sourceUrl: () -> String?,
): String? {
    imageUrl?.takeIf(::isAllowedWebUrl)?.let { return it }
    if (!siteCheck) return null
    return chapterUrl()?.takeIf(::isAllowedWebUrl) ?: sourceUrl()?.takeIf(::isAllowedWebUrl)
}
