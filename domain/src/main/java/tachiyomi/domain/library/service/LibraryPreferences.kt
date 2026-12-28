package tachiyomi.domain.library.service

import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.TriState
import tachiyomi.core.common.preference.getEnum
import tachiyomi.domain.category.model.CategoryReadingMode
import tachiyomi.domain.category.model.CategoryReadingStatus
import tachiyomi.domain.category.model.CategoryUpdateInterval
import tachiyomi.domain.library.model.GroupLibraryMode
import tachiyomi.domain.library.model.LibraryDisplayMode
import tachiyomi.domain.library.model.LibraryGroup
import tachiyomi.domain.library.model.LibrarySort
import tachiyomi.domain.manga.model.Manga

class LibraryPreferences(
    private val preferenceStore: PreferenceStore,
) {

    val displayMode: Preference<LibraryDisplayMode> = preferenceStore.getObjectFromString(
        "pref_display_mode_library",
        LibraryDisplayMode.default,
        LibraryDisplayMode.Serializer::serialize,
        LibraryDisplayMode.Serializer::deserialize,
    )

    val sortingMode: Preference<LibrarySort> = preferenceStore.getObjectFromString(
        "library_sorting_mode",
        LibrarySort.default,
        LibrarySort.Serializer::serialize,
        LibrarySort.Serializer::deserialize,
    )

    val randomSortSeed: Preference<Int> = preferenceStore.getInt("library_random_sort_seed", 0)

    val portraitColumns: Preference<Int> = preferenceStore.getInt("pref_library_columns_portrait_key", 0)

    val landscapeColumns: Preference<Int> = preferenceStore.getInt("pref_library_columns_landscape_key", 0)

    val lastUpdatedTimestamp: Preference<Long> = preferenceStore.getLong(
        Preference.appStateKey("library_update_last_timestamp"),
        0L,
    )
    val autoUpdateInterval: Preference<Int> = preferenceStore.getInt("pref_library_update_interval_key", 0)

    // KMK -->
    val showUpdatingProgressBanner: Preference<Boolean> = preferenceStore.getBoolean(
        Preference.appStateKey("pref_show_updating_progress_banner_key"),
        true,
    )
    // KMK <--

    val coverRatios: Preference<Set<String>> = preferenceStore.getStringSet(
        Preference.appStateKey("pref_library_cover_ratios_key"),
        emptySet(),
    )

    val coverColors: Preference<Set<String>> = preferenceStore.getStringSet(
        Preference.appStateKey("pref_library_cover_colors_key"),
        emptySet(),
    )
    // KMK <--

    val autoUpdateDeviceRestrictions: Preference<Set<String>> = preferenceStore.getStringSet(
        "library_update_restriction",
        setOf(
            DEVICE_ONLY_ON_WIFI,
        ),
    )
    val autoUpdateMangaRestrictions: Preference<Set<String>> = preferenceStore.getStringSet(
        "library_update_manga_restriction",
        setOf(
            MANGA_HAS_UNREAD,
            MANGA_NON_COMPLETED,
            MANGA_NON_READ,
            MANGA_OUTSIDE_RELEASE_PERIOD,
        ),
    )

    val autoUpdateMetadata: Preference<Boolean> = preferenceStore.getBoolean("auto_update_metadata", false)

    // KMK -->
    val fetchMetadataOnAdd: Preference<Boolean> = preferenceStore.getBoolean("fetch_metadata_on_add", false)
    val fetchChaptersOnAdd: Preference<Boolean> = preferenceStore.getBoolean("fetch_chapters_on_add", false)
    // KMK <--

    val showContinueReadingButton: Preference<Boolean> = preferenceStore.getBoolean(
        "display_continue_reading_button",
        false,
    )

    val markDuplicateReadChapterAsRead: Preference<Set<String>> = preferenceStore.getStringSet(
        "mark_duplicate_read_chapter_read",
        emptySet(),
    )

    // region Filter

    val filterDownloaded: Preference<TriState> = preferenceStore.getEnum(
        "pref_filter_library_downloaded_v2",
        TriState.DISABLED,
    )

    val filterUnread: Preference<TriState> = preferenceStore.getEnum("pref_filter_library_unread_v2", TriState.DISABLED)

    val filterStarted: Preference<TriState> = preferenceStore.getEnum(
        "pref_filter_library_started_v2",
        TriState.DISABLED,
    )

    val filterBookmarked: Preference<TriState> = preferenceStore.getEnum(
        "pref_filter_library_bookmarked_v2",
        TriState.DISABLED,
    )

    val filterCompleted: Preference<TriState> = preferenceStore.getEnum(
        "pref_filter_library_completed_v2",
        TriState.DISABLED,
    )

    val filterIntervalCustom: Preference<TriState> = preferenceStore.getEnum(
        "pref_filter_library_interval_custom",
        TriState.DISABLED,
    )

    // SY -->
    val filterLewd: Preference<TriState> = preferenceStore.getEnum(
        "pref_filter_library_lewd_v2",
        TriState.DISABLED,
    )
    // SY <--

    // KMK -->
    val filterCategories: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_filter_library_categories",
        false,
    )

    val filterCategoriesInclude: Preference<Set<String>> = preferenceStore.getStringSet(FILTER_LIBRARY_CATEGORIES_INCLUDE_PREF_KEY, emptySet())

    val filterCategoriesExclude: Preference<Set<String>> = preferenceStore.getStringSet(FILTER_LIBRARY_CATEGORIES_EXCLUDE_PREF_KEY, emptySet())

    /** The categories History shows. Kept here with the other category choices, so deleting, backup and sync treat them alike. */
    val historyCategoriesInclude: Preference<Set<String>> = preferenceStore.getStringSet(FILTER_HISTORY_CATEGORIES_INCLUDE_PREF_KEY, emptySet())

    val historyCategoriesExclude: Preference<Set<String>> = preferenceStore.getStringSet(FILTER_HISTORY_CATEGORIES_EXCLUDE_PREF_KEY, emptySet())
    // KMK <--

    fun filterTracking(id: Int): Preference<TriState> = preferenceStore.getEnum(
        "pref_filter_library_tracked_${id}_v2",
        TriState.DISABLED,
    )

    // endregion

    // region Badges

    val downloadBadge: Preference<Boolean> = preferenceStore.getBoolean("display_download_badge", false)

    val unreadBadge: Preference<Boolean> = preferenceStore.getBoolean("display_unread_badge", true)

    val localBadge: Preference<Boolean> = preferenceStore.getBoolean("display_local_badge", true)

    val languageBadge: Preference<Boolean> = preferenceStore.getBoolean("display_language_badge", true)

    // KMK -->
    val sourceBadge: Preference<Boolean> = preferenceStore.getBoolean("display_source_badge", true)

    val useLangIcon: Preference<Boolean> = preferenceStore.getBoolean("display_language_text", true)
    // KMK <--

    val newShowUpdatesCount: Preference<Boolean> = preferenceStore.getBoolean("library_show_updates_count", true)
    val newUpdatesCount: Preference<Int> = preferenceStore.getInt(
        Preference.appStateKey("library_unseen_updates_count"),
        0,
    )

    // KMK: the library and gallery workers can finish at the same time.
    fun addUnseenUpdates(count: Int) = synchronized(updateBadgeLock) {
        newUpdatesCount.set(newUpdatesCount.get() + count)
    }

    fun clearUnseenUpdates() = synchronized(updateBadgeLock) {
        newUpdatesCount.set(0)
    }

    // endregion

    // region Category

    val defaultCategory: Preference<Int> = preferenceStore.getInt(DEFAULT_CATEGORY_PREF_KEY, -1)

    val lastUsedCategory: Preference<Int> = preferenceStore.getInt(Preference.appStateKey("last_used_category"), 0)

    val categoryTabs: Preference<Boolean> = preferenceStore.getBoolean("display_category_tabs", true)

    val categoryNumberOfItems: Preference<Boolean> = preferenceStore.getBoolean("display_number_of_items", false)

    val categorizedDisplaySettings: Preference<Boolean> = preferenceStore.getBoolean("categorized_display", false)

    // KMK -->
    /** The button last picked in the row under each main category, as "mainCategoryId:pick". */
    val lastUsedSubCategories: Preference<Set<String>> = preferenceStore.getStringSet(
        Preference.appStateKey("last_used_sub_categories"),
        emptySet(),
    )

    /** Whether the row of sub-categories is unfolded. Tapping the open tab changes it. */
    val showSubCategoryRow: Preference<Boolean> = preferenceStore.getBoolean(
        Preference.appStateKey("show_sub_category_row"),
        true,
    )

    val showHiddenCategories: Preference<Boolean> = preferenceStore.getBoolean("hide_hidden_categories", false)
    // KMK <--

    val sortIgnoringArticles: Preference<Boolean> = preferenceStore.getBoolean("library_sort_ignoring_articles", false) // KMK

    val updateCategories: Preference<Set<String>> = preferenceStore.getStringSet(LIBRARY_UPDATE_CATEGORIES_PREF_KEY, emptySet())

    // KMK -->
    /** The categories that chose each interval. One set each, so backups and sync translate the IDs like the others. */
    val categoriesByUpdateInterval: Map<CategoryUpdateInterval, Preference<Set<String>>> =
        CategoryUpdateInterval.entries.associateWith { preferenceStore.getStringSet(updateIntervalKey(it), emptySet()) }

    /** The categories that manga with each reading status go into by themselves. */
    val categoriesByReadingStatus: Map<CategoryReadingStatus, Preference<Set<String>>> =
        CategoryReadingStatus.entries.associateWith { preferenceStore.getStringSet(readingStatusKey(it), emptySet()) }

    /** The categories whose manga open in each reading mode. */
    val categoriesByReadingMode: Map<CategoryReadingMode, Preference<Set<String>>> =
        CategoryReadingMode.entries.associateWith { preferenceStore.getStringSet(readingModeKey(it), emptySet()) }

    /** Every choice made per category, for when a category is gone. */
    val categoryChoices: List<Preference<Set<String>>>
        get() = categoriesByUpdateInterval.values + categoriesByReadingStatus.values + categoriesByReadingMode.values

    val categoriesLastChecked: Preference<Set<String>> = preferenceStore.getStringSet(
        Preference.appStateKey("library_update_categories_last_checked"),
        emptySet(),
    )
    // KMK <--

    val updateCategoriesExclude: Preference<Set<String>> = preferenceStore.getStringSet(
        LIBRARY_UPDATE_CATEGORIES_EXCLUDE_PREF_KEY,
        emptySet(),
    )

    // endregion

    // region Chapter

    val filterChapterByRead: Preference<Long> = preferenceStore.getLong(
        "default_chapter_filter_by_read",
        Manga.SHOW_ALL,
    )

    val filterChapterByDownloaded: Preference<Long> = preferenceStore.getLong(
        "default_chapter_filter_by_downloaded",
        Manga.SHOW_ALL,
    )

    val filterChapterByBookmarked: Preference<Long> = preferenceStore.getLong(
        "default_chapter_filter_by_bookmarked",
        Manga.SHOW_ALL,
    )

    // and upload date
    val sortChapterBySourceOrNumber: Preference<Long> = preferenceStore.getLong(
        "default_chapter_sort_by_source_or_number",
        Manga.CHAPTER_SORTING_SOURCE,
    )

    val displayChapterByNameOrNumber: Preference<Long> = preferenceStore.getLong(
        "default_chapter_display_by_name_or_number",
        Manga.CHAPTER_DISPLAY_NAME,
    )

    val sortChapterByAscendingOrDescending: Preference<Long> = preferenceStore.getLong(
        "default_chapter_sort_by_ascending_or_descending",
        Manga.CHAPTER_SORT_DESC,
    )

    fun setChapterSettingsDefault(manga: Manga) {
        filterChapterByRead.set(manga.unreadFilterRaw)
        filterChapterByDownloaded.set(manga.downloadedFilterRaw)
        filterChapterByBookmarked.set(manga.bookmarkedFilterRaw)
        sortChapterBySourceOrNumber.set(manga.sorting)
        displayChapterByNameOrNumber.set(manga.displayMode)
        sortChapterByAscendingOrDescending.set(
            if (manga.sortDescending()) Manga.CHAPTER_SORT_DESC else Manga.CHAPTER_SORT_ASC,
        )
    }

    val autoClearChapterCache: Preference<Boolean> = preferenceStore.getBoolean("auto_clear_chapter_cache", false)

    val hideMissingChapters: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_hide_missing_chapter_indicators",
        false,
    )

    // KMK -->
    val showEmptyCategoriesSearch: Preference<Boolean> = preferenceStore.getBoolean("show_empty_categories_search", false)
    // KMK <--
    // endregion

    // region Swipe Actions

    val swipeToStartAction: Preference<ChapterSwipeAction> = preferenceStore.getEnum(
        "pref_chapter_swipe_end_action",
        ChapterSwipeAction.ToggleBookmark,
    )

    val swipeToEndAction: Preference<ChapterSwipeAction> = preferenceStore.getEnum(
        "pref_chapter_swipe_start_action",
        ChapterSwipeAction.ToggleRead,
    )

    val updateMangaTitles: Preference<Boolean> = preferenceStore.getBoolean("pref_update_library_manga_titles", false)

    val disallowNonAsciiFilenames: Preference<Boolean> = preferenceStore.getBoolean(
        "disallow_non_ascii_filenames",
        false,
    )

    // endregion

    enum class ChapterSwipeAction {
        ToggleRead,
        ToggleBookmark,
        Download,
        Disabled,
    }

    // SY -->

    val sortTagsForLibrary: Preference<Set<String>> = preferenceStore.getStringSet("sort_tags_for_library", mutableSetOf())

    val groupLibraryUpdateType: Preference<GroupLibraryMode> = preferenceStore.getEnum("group_library_update_type", GroupLibraryMode.GLOBAL)

    val groupLibraryBy: Preference<Int> = preferenceStore.getInt("group_library_by", LibraryGroup.BY_DEFAULT)

    // SY <--

    companion object {
        private val updateBadgeLock = Any() // KMK

        const val DEVICE_ONLY_ON_WIFI = "wifi"
        const val DEVICE_NETWORK_NOT_METERED = "network_not_metered"
        const val DEVICE_CHARGING = "ac"

        const val MANGA_NON_COMPLETED = "manga_ongoing"
        const val MANGA_HAS_UNREAD = "manga_fully_read"
        const val MANGA_NON_READ = "manga_started"
        const val MANGA_OUTSIDE_RELEASE_PERIOD = "manga_outside_release_period"

        const val MARK_DUPLICATE_CHAPTER_READ_NEW = "new"
        const val MARK_DUPLICATE_CHAPTER_READ_EXISTING = "existing"

        const val DEFAULT_CATEGORY_PREF_KEY = "default_category"
        private const val LIBRARY_UPDATE_CATEGORIES_PREF_KEY = "library_update_categories"
        private const val LIBRARY_UPDATE_CATEGORIES_EXCLUDE_PREF_KEY = "library_update_categories_exclude"

        // KMK -->
        private const val FILTER_LIBRARY_CATEGORIES_INCLUDE_PREF_KEY = "pref_filter_library_categories_include"
        private const val FILTER_LIBRARY_CATEGORIES_EXCLUDE_PREF_KEY = "pref_filter_library_categories_exclude"
        private const val FILTER_HISTORY_CATEGORIES_INCLUDE_PREF_KEY = "pref_filter_history_categories_include"
        private const val FILTER_HISTORY_CATEGORIES_EXCLUDE_PREF_KEY = "pref_filter_history_categories_exclude"
        // KMK <--

        // KMK -->
        private fun readingStatusKey(status: CategoryReadingStatus) = "categories_filled_by_status_${status.key}"

        private fun readingModeKey(mode: CategoryReadingMode) = "categories_reading_mode_${mode.key}"

        private fun updateIntervalKey(interval: CategoryUpdateInterval) = "library_update_categories_${interval.key}"
        // KMK <--

        val categoryPreferenceKeys = setOf(
            DEFAULT_CATEGORY_PREF_KEY,
            LIBRARY_UPDATE_CATEGORIES_PREF_KEY,
            LIBRARY_UPDATE_CATEGORIES_EXCLUDE_PREF_KEY,
            // KMK -->
            FILTER_LIBRARY_CATEGORIES_INCLUDE_PREF_KEY,
            FILTER_LIBRARY_CATEGORIES_EXCLUDE_PREF_KEY,
            FILTER_HISTORY_CATEGORIES_INCLUDE_PREF_KEY,
            FILTER_HISTORY_CATEGORIES_EXCLUDE_PREF_KEY,
            // KMK <--
        ) + /* KMK --> */ CategoryUpdateInterval.entries.map(::updateIntervalKey) +
            CategoryReadingStatus.entries.map(::readingStatusKey) + CategoryReadingMode.entries.map(::readingModeKey) /* KMK <-- */
    }
}
