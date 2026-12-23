package eu.kanade.tachiyomi.ui.reader

import exh.ocr.OcrPageUnavailableException
import exh.recs.RecommendationErrorClassifier
import exh.recs.RecommendationErrorKind
import exh.recs.recommendationErrorMessageRes
import kotlinx.serialization.SerializationException
import tachiyomi.i18n.kmk.KMR
import java.io.IOException
import java.util.NoSuchElementException

/** Bounded categories for reader startup logging; throwable payloads are intentionally excluded. */
internal object ReaderInitialChapterLoadFailurePolicy {
    class SourceMissing(message: String) : IllegalStateException(message)
    class EmptyChapterPages(message: String) : Exception(message)

    enum class Category(val message: dev.icerock.moko.resources.StringResource) {
        SOURCE_MISSING(KMR.strings.linked_version_list_missing),
        MISSING_CHAPTER(KMR.strings.reader_open_missing),
        OCR(KMR.strings.ocr_error_result_unavailable),
        EMPTY(tachiyomi.i18n.MR.strings.page_list_empty_error),
        OFFLINE(KMR.strings.reader_open_offline),
        RESPONSE(KMR.strings.reader_open_response),
        TIMEOUT(recommendationErrorMessageRes(RecommendationErrorKind.Timeout)),
        SITE_CHECK(recommendationErrorMessageRes(RecommendationErrorKind.SiteCheck)),
        INCOMPATIBLE(recommendationErrorMessageRes(RecommendationErrorKind.ExtensionIncompatible)),
        SERVER(recommendationErrorMessageRes(RecommendationErrorKind.ServerError)),
        AUTH(recommendationErrorMessageRes(RecommendationErrorKind.Authentication)),
        LIMIT(recommendationErrorMessageRes(RecommendationErrorKind.RateLimit)),
        FILE(recommendationErrorMessageRes(RecommendationErrorKind.FileAccess)),
        IO(KMR.strings.reader_open_io),
        UNKNOWN(KMR.strings.reader_open_unknown),
    }

    // KMK: Extension wrappers can hide the HTTP or parsing failure. Never inspect or print the payload.
    fun category(error: Throwable, offline: Boolean = false): Category {
        val causes = generateSequence(error) { it.cause }.take(8).toList()
        for (cause in causes) {
            when (cause) {
                is OcrPageUnavailableException -> return Category.OCR
                is SourceMissing -> return Category.SOURCE_MISSING
                is EmptyChapterPages -> return Category.EMPTY
                is NoSuchElementException -> return Category.MISSING_CHAPTER
                is SerializationException -> return Category.RESPONSE
            }
            when (RecommendationErrorClassifier.classify(cause)) {
                RecommendationErrorKind.Timeout -> return if (offline) Category.OFFLINE else Category.TIMEOUT
                RecommendationErrorKind.SiteCheck -> return Category.SITE_CHECK
                RecommendationErrorKind.ExtensionIncompatible -> return Category.INCOMPATIBLE
                RecommendationErrorKind.ServerError -> return Category.SERVER
                RecommendationErrorKind.Authentication -> return Category.AUTH
                RecommendationErrorKind.RateLimit -> return Category.LIMIT
                RecommendationErrorKind.FileAccess -> return Category.FILE
                else -> Unit
            }
        }
        if (causes.none { it is IOException }) return Category.UNKNOWN
        return if (offline) Category.OFFLINE else Category.IO
    }
}
