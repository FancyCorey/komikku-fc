package exh.recs.matching

import android.content.Context
import tachiyomi.core.common.i18n.pluralStringResource
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.kmk.KMR

// KMK v0.9.0 -->
/** The one message Track it on other sources shows as it returns to the manga: what was tracked and what was left alone. */
internal object AutomaticTrackSummaryText {
    fun format(context: Context, summary: CrossExtensionMatchScreenModel.AutomaticTrackSummary): String =
        lines(context, summary).joinToString(" ")

    fun lines(context: Context, summary: CrossExtensionMatchScreenModel.AutomaticTrackSummary): List<String> = buildList {
        when {
            summary.alreadyTracked -> add(context.stringResource(KMR.strings.rec_match_auto_already_tracked))
            summary.added > 0 -> add(context.pluralStringResource(KMR.plurals.rec_match_auto_added, summary.added, summary.added))
            else -> add(context.stringResource(KMR.strings.rec_match_auto_nothing_added))
        }
        if (summary.otherGroup > 0) {
            add(context.pluralStringResource(KMR.plurals.rec_match_auto_other_group, summary.otherGroup, summary.otherGroup))
        }
        if (summary.notSame > 0) {
            add(context.pluralStringResource(KMR.plurals.rec_match_auto_not_same, summary.notSame, summary.notSame))
        }
        if (summary.leftOut > 0) {
            add(context.pluralStringResource(KMR.plurals.rec_match_auto_left_out, summary.leftOut, summary.leftOut))
        }
        if (!summary.sharingComplete) add(context.stringResource(KMR.strings.rec_match_auto_sharing_incomplete))
    }
}
// KMK <--
