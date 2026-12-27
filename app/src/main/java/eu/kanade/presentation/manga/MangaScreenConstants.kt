package eu.kanade.presentation.manga

enum class DownloadAction {
    NEXT_1_CHAPTER,
    NEXT_5_CHAPTERS,
    NEXT_10_CHAPTERS,
    NEXT_25_CHAPTERS,
    UNREAD_CHAPTERS,
    BOOKMARKED_CHAPTERS,

    // KMK v0.9.0: manga screen only, when the manga has several scanlators
    FROM_ONE_SCANLATOR,
}

enum class EditCoverAction {
    EDIT,
    DELETE,
}

enum class MangaScreenItem {
    INFO_BOX,
    ACTION_ROW,

    // SY -->
    METADATA_INFO,

    // SY <--
    DESCRIPTION_WITH_TAG,

    // SY -->
    INFO_BUTTONS,
    CHAPTER_PREVIEW_LOADING,
    CHAPTER_PREVIEW_ROW,
    CHAPTER_PREVIEW_MORE,

    // SY <--
    CHAPTER_HEADER,
    CHAPTER,

    // KMK -->
    RELATED_MANGAS,
    RELATED_STORIES,
    // KMK <--
}
