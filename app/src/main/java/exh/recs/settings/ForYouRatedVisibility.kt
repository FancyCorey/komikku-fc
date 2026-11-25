package exh.recs.settings

import tachiyomi.domain.taste.model.RatedMangaVisibility

internal enum class ForYouRatedVisibility(private val preferenceValue: RatedMangaVisibility) {
    ALLOW_LIKED_AND_LOVED(RatedMangaVisibility.HIDE_DISLIKED_ONLY),
    HIDE_ALL_RATED(RatedMangaVisibility.HIDE_ALL_RATED),
    ;

    // Preserve the value seen by other consumers if the user taps the current choice.
    fun preferenceChange(current: RatedMangaVisibility): RatedMangaVisibility? =
        if (this == fromPreference(current)) null else preferenceValue

    companion object {
        fun fromPreference(value: RatedMangaVisibility): ForYouRatedVisibility = when (value) {
            RatedMangaVisibility.SHOW_ALL_RATED,
            RatedMangaVisibility.HIDE_DISLIKED_ONLY,
            -> ALLOW_LIKED_AND_LOVED
            RatedMangaVisibility.HIDE_ALL_RATED -> HIDE_ALL_RATED
        }
    }
}
