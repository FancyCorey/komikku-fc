package eu.kanade.domain.source.service

import eu.kanade.domain.source.interactor.SetMigrateSorting
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SourceFilter
import eu.kanade.tachiyomi.util.system.LocaleHelper
import exh.recs.GroupPreviewBudgetPolicy
import mihon.domain.migration.models.MigrationFlag
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum
import tachiyomi.core.common.preference.getLongArray
import tachiyomi.domain.library.model.LibraryDisplayMode
import tachiyomi.domain.taste.model.RatedMangaVisibility

internal data class RecommendationSourcePriority(
    val order: String = "",
    val automatic: Boolean = true,
    val pins: Set<String> = emptySet(),
)

class SourcePreferences(
    private val preferenceStore: PreferenceStore,
) {

    val sourceDisplayMode: Preference<LibraryDisplayMode> = preferenceStore.getObjectFromString(
        "pref_display_mode_catalogue",
        LibraryDisplayMode.default,
        LibraryDisplayMode.Serializer::serialize,
        LibraryDisplayMode.Serializer::deserialize,
    )

    val enabledLanguages: Preference<Set<String>> = preferenceStore.getStringSet(
        "source_languages",
        LocaleHelper.getDefaultEnabledLanguages(),
    )

    val disabledSources: Preference<Set<String>> = preferenceStore.getStringSet("hidden_catalogues", emptySet())

    val incognitoExtensions: Preference<Set<String>> = preferenceStore.getStringSet("incognito_extensions", emptySet())

    val pinnedSources: Preference<Set<String>> = preferenceStore.getStringSet(
        // KMK -->
        PINNED_SOURCES_PREF_KEY,
        // KMK <--
        emptySet(),
    )

    val lastUsedSource: Preference<Long> = preferenceStore.getLong(
        Preference.appStateKey("last_catalogue_source"),
        -1,
    )

    val showNsfwSource: Preference<Boolean> = preferenceStore.getBoolean("show_nsfw_source", true)

    val migrationSortingMode: Preference<SetMigrateSorting.Mode> = preferenceStore.getEnum(
        "pref_migration_sorting",
        SetMigrateSorting.Mode.ALPHABETICAL,
    )

    val migrationSortingDirection: Preference<SetMigrateSorting.Direction> = preferenceStore.getEnum(
        "pref_migration_direction",
        SetMigrateSorting.Direction.ASCENDING,
    )

    val hideInLibraryItems: Preference<Boolean> = preferenceStore.getBoolean("browse_hide_in_library_items", false)

    // KMK -->
    val hideInLibraryFeedItems: Preference<Boolean> = preferenceStore.getBoolean("feed_hide_in_library_items", false)
    // KMK <--

    @Deprecated("Use ExtensionStoreRepository instead", replaceWith = ReplaceWith("ExtensionStoreRepository.getAll()"))
    val extensionRepos: Preference<Set<String>> = preferenceStore.getStringSet("extension_repos", emptySet())

    val extensionUpdatesCount: Preference<Int> = preferenceStore.getInt("ext_updates_count", 0)

    internal fun groupPrimaryExtensionOwners() = preferenceStore.getStringSet(
        Preference.appStateKey("group_primary_extension_owners"),
        emptySet(),
    )

    // KMK v0.9.0: the main source a failover replaced, per group, so it can come back when its source returns
    // KMK v0.9.0: Manga groups shows covers in a grid, like the library; off shows the list
    fun mangaGroupsGridView() = preferenceStore.getBoolean(Preference.appStateKey("manga_groups_grid_view"), true)

    internal fun groupPrimaryDisplaced() = preferenceStore.getStringSet(
        Preference.appStateKey("group_primary_displaced"),
        emptySet(),
    )

    val trustedExtensions: Preference<Set<String>> = preferenceStore.getStringSet(
        Preference.appStateKey("trusted_extensions"),
        emptySet(),
    )

    val globalSearchFilterState: Preference<Boolean> = preferenceStore.getBoolean(
        Preference.appStateKey("has_filters_toggle_state"),
        false,
    )

    val migrationSources: Preference<List<Long>> = preferenceStore.getLongArray("migration_sources", emptyList())

    val migrationFlags: Preference<Set<MigrationFlag>> = preferenceStore.getObjectFromInt(
        key = "migration_flags",
        defaultValue = MigrationFlag.entries.toSet(),
        serializer = { MigrationFlag.toBit(it) },
        deserializer = { value: Int -> MigrationFlag.fromBit(value) },
    )

    val migrationDeepSearchMode: Preference<Boolean> = preferenceStore.getBoolean("migration_deep_search", false)

    val migrationPrioritizeByChapters: Preference<Boolean> = preferenceStore.getBoolean(
        "migration_prioritize_by_chapters",
        false,
    )

    val migrationHideUnmatched: Preference<Boolean> = preferenceStore.getBoolean("migration_hide_unmatched", false)

    val migrationHideWithoutUpdates: Preference<Boolean> = preferenceStore.getBoolean(
        "migration_hide_without_updates",
        false,
    )

    // KMK -->
    val migrationSmartSearchSingleEntry: Preference<Boolean> = preferenceStore.getBoolean("migration_smart_search_single_entry", false)

    val globalSearchPinnedState: Preference<SourceFilter> = preferenceStore.getEnum(
        Preference.appStateKey("global_search_pinned_toggle_state"),
        SourceFilter.PinnedOnly,
    )

    val disabledRepos: Preference<Set<String>> = preferenceStore.getStringSet("disabled_repos", emptySet())
    // KMK <--

    // SY -->
    val enableSourceBlacklist: Preference<Boolean> = preferenceStore.getBoolean("eh_enable_source_blacklist", true)

    val sourcesTabCategories: Preference<Set<String>> = preferenceStore.getStringSet("sources_tab_categories", mutableSetOf())

    val sourcesTabCategoriesFilter: Preference<Boolean> = preferenceStore.getBoolean("sources_tab_categories_filter", false)

    val sourcesTabSourcesInCategories: Preference<Set<String>> = preferenceStore.getStringSet("sources_tab_source_categories", mutableSetOf())

    val dataSaver: Preference<DataSaver> = preferenceStore.getEnum("data_saver", DataSaver.NONE)

    val dataSaverIgnoreJpeg: Preference<Boolean> = preferenceStore.getBoolean("ignore_jpeg", false)

    val dataSaverIgnoreGif: Preference<Boolean> = preferenceStore.getBoolean("ignore_gif", true)

    val dataSaverImageQuality: Preference<Int> = preferenceStore.getInt("data_saver_image_quality", 80)

    val dataSaverImageFormatJpeg: Preference<Boolean> = preferenceStore.getBoolean("data_saver_image_format_jpeg", false)

    val dataSaverServer: Preference<String> = preferenceStore.getString("data_saver_server", "")

    val dataSaverColorBW: Preference<Boolean> = preferenceStore.getBoolean("data_saver_color_bw", false)

    val dataSaverExcludedSources: Preference<Set<String>> = preferenceStore.getStringSet("data_saver_excluded", emptySet())

    val dataSaverDownloader: Preference<Boolean> = preferenceStore.getBoolean("data_saver_downloader", true)

    enum class DataSaver {
        NONE,
        BANDWIDTH_HERO,
        WSRV_NL,
    }

    val allowLocalSourceHiddenFolders: Preference<Boolean> = preferenceStore.getBoolean("allow_local_source_hidden_folders", false)

    val preferredMangaDexId: Preference<String> = preferenceStore.getString("preferred_mangaDex_id", "0")

    val mangadexSyncToLibraryIndexes: Preference<Set<String>> = preferenceStore.getStringSet(
        "pref_mangadex_sync_to_library_indexes",
        emptySet(),
    )

    val recommendationSearchFlags: Preference<Int> = preferenceStore.getInt("rec_search_flags", Int.MAX_VALUE)
    // SY <--

    // KMK -->
    val relatedMangas: Preference<Boolean> = preferenceStore.getBoolean("related_mangas", true)

    /**
     * When enabled, the recommendations screen searches all installed extensions by the source
     * manga's genres and adds one result row per extension (capped at 20 extensions).
     * Defaults to false (opt-in) so users with many installed extensions are not surprised by
     * a large number of network calls on first open.
     */
    fun recommendationCrossExtensionSearch() = preferenceStore.getBoolean("rec_cross_extension_search", false)

    fun recommendationRatedMangaVisibility() = preferenceStore.getEnum(
        "recommendation_rated_manga_visibility",
        RatedMangaVisibility.HIDE_DISLIKED_ONLY,
    )

    // KMK -->
    /** Languages to search for For You recommendations. Defaults to EN-only. */
    fun recommendationSourceLanguages() = preferenceStore.getStringSet("recommendation_source_languages", setOf("en"))

    internal fun forYouRetryWindows() = preferenceStore.getStringSet(
        Preference.appStateKey("for_you_retry_windows"),
        emptySet(),
    )

    internal fun forYouSourceRetryHistory() = preferenceStore.getStringSet(
        Preference.appStateKey("for_you_source_retry_history"),
        emptySet(),
    )

    /** Comma-separated source ids in priority order for For You recommendations. */
    fun recommendationSourceOrder() = preferenceStore.getString("recommendation_source_order", "")

    // KMK -->
    /** Without an explicit mode, a saved order belongs to an older manual arrangement. */
    fun recommendationSourceAutoArrange() = preferenceStore.getBoolean(
        "recommendation_source_auto_arrange",
        recommendationSourceOrder().get().isBlank(),
    )

    /** Source ids the user moved by hand. Auto-arrange never moves them. */
    fun recommendationPinnedSourceIds() = preferenceStore.getStringSet("recommendation_pinned_source_ids", emptySet())

    @Synchronized
    internal fun saveRecommendationSourceOrder(order: String) {
        // Persist the effective mode before the first ranked order can look like a legacy manual order.
        val automatic = recommendationSourceAutoArrange()
        if (!automatic.isSet()) automatic.set(automatic.get())
        recommendationSourceOrder().set(order)
    }

    @Synchronized
    internal fun recommendationSourcePriority() = RecommendationSourcePriority(
        order = recommendationSourceOrder().get(),
        automatic = recommendationSourceAutoArrange().get(),
        pins = recommendationPinnedSourceIds().get(),
    )

    @Synchronized
    internal fun setRecommendationSourcePriority(priority: RecommendationSourcePriority) {
        recommendationSourceAutoArrange().set(priority.automatic)
        recommendationPinnedSourceIds().set(priority.pins)
        recommendationSourceOrder().set(priority.order)
    }
    // KMK <--

    /** Semicolon-separated "sourceId=strategyName" pairs persisting the last-successful query strategy per source. */
    fun recommendationSourceStrategies() = preferenceStore.getString("recommendation_source_strategies", "")

    /** When true, hides manga that are already rated, in library, started, or read from For You results. */
    fun recommendationHideKnownManga() = preferenceStore.getBoolean("recommendation_hide_known_manga", true)

    // KMK v0.8.24: a source whose results all miss the taste match shows a few looser matches (exh.recs.ForYouLooserMatchPolicy)
    fun recommendationLooserMatches() = preferenceStore.getBoolean("recommendation_looser_matches", true)

    /** Compact serialized last For You source run statuses for display in Recommendation Settings. */
    fun recommendationLastSourceRunStatuses() = preferenceStore.getString("recommendation_last_source_run_statuses", "")

    // KMK --> v0.7.19: rolling source fit stats accumulated across For You runs
    /** Compact serialized rolling source fit stats for the Source Priority section in Recommendation Settings. */
    fun recommendationSourceFitStats() = preferenceStore.getString("recommendation_source_fit_stats", "")
    // KMK <--

    // KMK v0.8.14-fix1: read-only For You preview snapshot for Recommendation Settings -- see
    // exh.recs.settings.RecommendationForYouPreviewSnapshotStore.
    /** Compact serialized snapshot (Top Picks + visible source rows, capped) from the last successful For You refresh. */
    fun recommendationForYouPreviewSnapshot() = preferenceStore.getString("recommendation_for_you_preview_snapshot", "")

    // KMK --> v0.7.26: minimum chapter count filter for For You
    // the raw value stored here is only a
    // hint -- every read site resolves it through RecommendationMinChapterCountPolicy.resolve(), and
    // RecommendationsSettingsScreenModel.setMinChapterCount() refuses to persist an unsupported
    // value, so a corrupt/legacy/out-of-contract number can never reach the visibility policy or the
    // cache fingerprint as an unsupported threshold.
    /** Minimum locally-known chapter count for a manga to appear in For You. Supported: 0/5/10/20/50. 0 = no filter. */
    // KMK v0.8.24: chapter counts For You checked for picks (exh.recs.ForYouChapterCountCheck)
    fun recommendationCheckedChapterCounts() = preferenceStore.getString("recommendation_checked_chapter_counts", "")

    fun recommendationMinChapterCount() =
        preferenceStore.getInt("recommendation_min_chapter_count", exh.recs.RecommendationMinChapterCountPolicy.DEFAULT)
    // KMK <--

    // KMK --> v0.8.24 For You data saving (exh.recs.ForYouDataSaving): auto / on / off, resolved on every read.
    fun recommendationDataSaving() =
        preferenceStore.getString("recommendation_data_saving", exh.recs.ForYouDataSaving.DEFAULT.storedValue)
    // KMK <--

    // KMK --> v0.8.24 automatic source re-check (Find new sources > Automatic check). Off until the user turns it on.
    fun recommendationAutoRecheckEnabled() =
        preferenceStore.getBoolean("recommendation_auto_recheck_enabled", exh.recs.evaluation.SourceAutoRecheckPolicy.DEFAULT_ENABLED)

    fun recommendationAutoRecheckIntervalDays() =
        preferenceStore.getInt("recommendation_auto_recheck_interval_days", exh.recs.evaluation.SourceAutoRecheckPolicy.DEFAULT_INTERVAL_DAYS)

    fun recommendationAutoRecheckUnmeteredOnly() =
        preferenceStore.getBoolean("recommendation_auto_recheck_unmetered_only", exh.recs.evaluation.SourceAutoRecheckPolicy.DEFAULT_UNMETERED_ONLY)

    fun recommendationAutoRecheckBatteryGuard() =
        preferenceStore.getBoolean("recommendation_auto_recheck_battery_guard", exh.recs.evaluation.SourceAutoRecheckPolicy.DEFAULT_BATTERY_GUARD)

    fun recommendationAutoRecheckApplyToForYou() =
        preferenceStore.getBoolean("recommendation_auto_recheck_apply_to_for_you", exh.recs.evaluation.SourceAutoRecheckPolicy.DEFAULT_APPLY_TO_FOR_YOU)

    fun recommendationAutoRecheckLastRunMillis() =
        preferenceStore.getLong("recommendation_auto_recheck_last_run_millis", 0L)

    // KMK v0.8.25: how many manga were rated when the automatic check last ran, to notice a large change in taste
    fun recommendationAutoRecheckRatedCount() =
        preferenceStore.getInt("recommendation_auto_recheck_rated_count", 0)
    // KMK <--

    // KMK --> v0.8.24 recent-reading profile. Values are resolved on every read by exh.recs.RecentReadingPolicy, so a
    // stored out-of-range number can never reach the scorer or the For You cache fingerprint.
    /** Whether For You also learns from what was read recently. */
    fun recommendationRecentReadingEnabled() =
        preferenceStore.getBoolean("recommendation_recent_reading_enabled", exh.recs.RecentReadingPolicy.DEFAULT_ENABLED)

    fun recommendationRecentReadingInfluence() =
        preferenceStore.getInt("recommendation_recent_reading_influence", exh.recs.RecentReadingPolicy.BALANCED)

    /** Recent-reading window in days (1..30). */
    fun recommendationRecentReadingWindowDays() =
        preferenceStore.getInt("recommendation_recent_reading_window_days", exh.recs.RecentReadingPolicy.DEFAULT_WINDOW_DAYS)

    /** A manga is treated as at least this many chapters long when measuring how much of it was read (1..50). */
    fun recommendationRecentReadingMinChapters() =
        preferenceStore.getInt("recommendation_recent_reading_min_chapters", exh.recs.RecentReadingPolicy.DEFAULT_MIN_CHAPTERS)
    // KMK <--

    // KMK --> v0.7.34: configurable enrichment cap for For You sources
    /** Number of candidate manga per source to enrich with full metadata. Default 5; boosted sources get 2×. Max 20. */
    fun recommendationEnrichmentCap() = preferenceStore.getInt("recommendation_enrichment_cap", 5)
    // KMK <--

    // KMK v0.8.2: configurable visible-card budget per ordinary For You source row. Validated
    // against ForYouResultBudgetPolicy.SUPPORTED_VALUES at every read site; raw/corrupt values here
    // fall back to ForYouResultBudgetPolicy.DEFAULT rather than crashing.
    /** Visible manga cards per ordinary For You source row. Supported: 5/10/15/20/30. Default 10. Boosted sources use max(value, 20). */
    fun recommendationResultBudget() = preferenceStore.getInt("recommendation_result_budget", 10)

    // Both values are validated at every read site through their owning pure policy (never trusted
    // raw), exactly like recommendationResultBudget/groupPreviewResultBudget above. Enablement is
    // stored separately so disabling a feature never destroys the user's last numeric value.
    /**
     * Share of a For You refresh's attempted sources that may additionally be probed for their
     * Latest catalogue. Supported: 1-100 percent. Default 20. Use
     * [recommendationLatestExplorationEnabled] to switch the lane off without changing this value.
     */
    fun recommendationLatestExplorationPercent() =
        preferenceStore.getInt("recommendation_latest_exploration_percent", exh.recs.RecommendationLatestBudgetPolicy.DEFAULT)

    /** KMK v0.8.25: "because you loved" and "something different" cards in For You. */
    fun recommendationExplorationEnabled() = preferenceStore.getBoolean("recommendation_exploration_enabled", true)

    /** Separate Latest-lane switch; a legacy stored `0` keeps the lane disabled on first read. */
    fun recommendationLatestExplorationEnabled() = preferenceStore.getBoolean(
        "recommendation_latest_exploration_enabled",
        preferenceStore.getInt("recommendation_latest_exploration_percent", exh.recs.RecommendationLatestBudgetPolicy.DEFAULT).get() != 0,
    )

    /**
     * How many days a locally-recorded For You exposure keeps influencing display order. Supported:
     * 1-100. Default 14. Exposure history is local-only, is never included in backup/sync/export,
     * and never creates an Action History entry. It reorders candidates; [recommendationRestSkippedManga] can also rest one.
     */
    fun recommendationExposureWindowDays() =
        preferenceStore.getInt("recommendation_exposure_window_days", exh.recs.RecommendationExposurePolicy.DEFAULT_WINDOW_DAYS)

    /** Separate repeat-title cooldown switch; the previous contract had no disabled state. */
    fun recommendationExposureWindowEnabled() =
        preferenceStore.getBoolean("recommendation_exposure_window_enabled", true)

    /** Leaves out a manga For You kept showing while the reader passed it, until the exposure window ends. */
    fun recommendationRestSkippedManga() = preferenceStore.getBoolean("recommendation_rest_skipped_manga", true)

    /** Manga hidden from For You without a rating; see [exh.recs.ForYouHiddenManga]. */
    fun forYouHiddenManga() = preferenceStore.getStringSet("for_you_hidden_manga", emptySet())
    // KMK <--

    // KMK --> EC-04 2026-09-01: configurable discovery-effort policy. Raw stored value is never
    // trusted directly -- always resolved through exh.recs.memory.DiscoveryEffortLevel.resolve(),
    // exactly like sameMangaMatchPreselectionMode above, so an unknown/corrupt/blank value falls
    // back to DiscoveryEffortLevel.DEFAULT (STANDARD) rather than crashing or silently disabling
    // the feature. See DiscoveryEffortLevel's own KDoc for the real, measured justification behind
    // its three supported values.
    /** How many additional discovery pages [exh.recs.memory.RecommendationDiscoveryPlanner.planAdditionalPages] plans per source per refresh. Default: STANDARD (matches pre-existing behavior). */
    fun recommendationDiscoveryEffortLevel() = preferenceStore.getString(
        "recommendation_discovery_effort_level",
        exh.recs.memory.DiscoveryEffortLevel.DEFAULT.storedValue,
    )
    fun recommendationDiscoveryCandidateBudget() = preferenceStore.getInt(
        "recommendation_discovery_candidate_budget",
        exh.recs.memory.RecommendationDiscoveryCandidateBudgetPolicy.DEFAULT,
    )
    // KMK <--

    /** Semicolon-separated dismissal keys for non-installed source suggestions. Format: signatureHash|pkgName|sourceId */
    fun dismissedNonInstalledRecommendationSources() = preferenceStore.getString("dismissed_non_installed_rec_sources", "")

    // KMK v0.8.6: configurable initial-preview budget per extension for GROUP_PREVIEW group
    // recommendation rows only. Validated against GroupPreviewBudgetPolicy.SUPPORTED_VALUES at
    // every read site; raw/corrupt/migrated values fall back to GroupPreviewBudgetPolicy.DEFAULT.
    // Never applied to For You (recommendationResultBudget above) or to normal global search.
    /** Initial preview manga cards per extension in a group recommendation row. Supported: 5/10/15/20/30. Default 10. */
    fun groupPreviewResultBudget() = preferenceStore.getInt("recommendation_group_preview_budget", GroupPreviewBudgetPolicy.DEFAULT)
    // KMK <--

    /** Semicolon-separated liked recommendation source keys. Format: i|sourceId or a|signatureHash|pkgName[|sourceId] */
    fun likedRecommendationSourceKeys() = preferenceStore.getString("liked_recommendation_source_keys", "")

    // KMK -->
    /** Semicolon-separated loved recommendation source keys, a stronger Like. Same key format as the liked set. */
    fun lovedRecommendationSourceKeys() = preferenceStore.getString("loved_recommendation_source_keys", "")
    // KMK <--

    /** Semicolon-separated disliked recommendation source keys. Format: i|sourceId or a|signatureHash|pkgName[|sourceId] */
    fun dislikedRecommendationSourceKeys() = preferenceStore.getString("disliked_recommendation_source_keys", "")

    // KMK v0.8.1-fix4: source/library-quality preference axis -- separate from the recommendation-behavior
    // axis above. Answers "is this source itself worth showing/suggesting/evaluating?" rather than
    // "do I want this source's For You rows?" Same key format and serializer (RecommendationSourcePreferenceStore).
    /** Semicolon-separated liked source/library-quality keys. Format: i|sourceId or a|signatureHash|pkgName[|sourceId] */
    fun likedSourceQualityKeys() = preferenceStore.getString("liked_source_quality_keys", "")

    /** Semicolon-separated disliked source/library-quality keys (poor library / too explicit). Same key format. */
    fun dislikedSourceQualityKeys() = preferenceStore.getString("disliked_source_quality_keys", "")

    /** Subset of dislikedSourceQualityKeys marked specifically "too explicit" rather than generically "poor". Same key format. */
    fun explicitSourceQualityKeys() = preferenceStore.getString("explicit_source_quality_keys", "")

    /** When true, hides clearly explicit porn/hentai sources from Browse and Sources To Try. Does not affect ecchi-only sources. */
    fun blockExplicitPornHentaiSources() = preferenceStore.getBoolean("block_explicit_porn_hentai_sources", false)

    // KMK --> v0.6.20: seen manga + reassessment prefs
    /** Semicolon-separated "sourceId|url" pairs identifying recommendation manga the user has marked as seen/already read. */
    fun seenRecommendationMangaKeys() = preferenceStore.getString("seen_recommendation_manga_keys", "")

    /** Total rated manga count at the time of the last source-evaluation reassessment baseline. 0 = never set. */
    fun sourceEvaluationLastReassessmentRatingCount() = preferenceStore.getInt("source_evaluation_last_reassessment_rating_count", 0)

    // KMK v0.8.21-fix2: AUG-14 slice 3 -- saved For You focus modes
    /** JSON-serialized [exh.recs.SavedFocusMode] list -- see [exh.recs.SavedFocusModeStore]. */
    fun savedFocusModes() = preferenceStore.getString("saved_focus_modes", "")

    /** JSON-serialized currently applied For You focus criteria; separate from taste and saved modes. */
    fun activeForYouFocus() = preferenceStore.getString("active_for_you_focus", "")

    /** Epoch-ms timestamp of the last source-evaluation reassessment baseline. 0 = never set. */
    fun sourceEvaluationLastReassessmentAt() = preferenceStore.getLong("source_evaluation_last_reassessment_at", 0L)

    // KMK --> v0.7.6: continuation cursor for source evaluation batches
    /** Serialized [SourceEvaluationCursor] for continuing a paused evaluation queue. Blank = no cursor. */
    fun sourceEvaluationContinuationCursor() = preferenceStore.getString("source_evaluation_continuation_cursor", "")

    // KMK --> v0.8.1-fix3: separate cursor slot for the stale/outdated reassessment queue, so
    // switching between the normal unassessed queue and the stale-reassessment queue does not
    // discard either one's progress. See SOURCE_EVALUATION_CONTINUATION_FIX_PLAN.
    /** Serialized [SourceEvaluationCursor] for continuing a paused stale/outdated reassessment queue. Blank = no cursor. */
    fun sourceEvaluationContinuationCursorStale() = preferenceStore.getString("source_evaluation_continuation_cursor_stale", "")
    // KMK <--

    // KMK --> v0.7.11: source evaluation consent
    /** When true, the user has acknowledged the Source Evaluation pre-run warning. */
    fun sourceEvaluationConsentGiven() = preferenceStore.getBoolean("source_evaluation_consent_given", false)
    // KMK <--

    // KMK --> v0.8.19: evaluation mode (visual-only obfuscation for screen recordings/screenshots)
    /**
     * When true, every displayed source/extension name and icon, extension-repository name,
     * disliked-manga title, and preferred/blocked tag label is replaced with a generic
     * placeholder throughout the UI. Purely a display-layer relabeling -- no underlying data,
     * network behavior, or functionality is affected. Intended for capturing public evidence
     * (screenshots/screen recordings) without exposing private source/repo names or personal
     * taste signals.
     */
    fun evaluationMode() = preferenceStore.getBoolean("evaluation_mode", false)
    // KMK <--

    // KMK --> H2A0: explicit developer diagnostics opt-in. Keep this private so
    // backup/restore cannot silently re-enable diagnostic surfaces on another install.
    fun developerOptionsEnabled() =
        preferenceStore.getBoolean(Preference.privateKey("developer_options_enabled"), false)
    // KMK <--

    // KMK --> private
    // developer opt-in selecting a deterministic Source Evaluation debug fixture outcome instead of
    // running the real installer/network pipeline. Only ever read behind `BuildConfig.DEBUG` (see
    // SourceEvaluationJob.selectSourceEvaluationRunner) -- this preference alone cannot activate the
    // fixture in a release-derived build. Valid values: "off" (default, real runner),
    // "candidate_load_error", "connectivity_lost", "per_source_error" -- see
    // SourceEvaluationDebugFixtureMode.
    fun evaluationFixtureFailureMode() = preferenceStore.getString("evaluation_fixture_failure_mode", "off")
    // KMK <--

    // KMK --> Corrective pass 2026-08-03: private developer opt-in selecting a deterministic Browse
    // debug fixture outcome, intentionally SEPARATE from evaluationFixtureFailureMode() above. The
    // original Phase 1 implementation read evaluationFixtureFailureMode() from
    // BrowseSourceScreenModel.createSourcePagingSource(), which meant any non-off Source Evaluation
    // debug mode also silently activated the unrelated Browse failure fixture (and vice versa was a
    // structural risk even though not observed). This preference and BrowseDebugFixtureMode exist so
    // the two debug-only fixture systems can never cross-activate each other. Only ever read behind
    // `BuildConfig.DEBUG` (see selectBrowseSourcePagingSource) -- this preference alone cannot
    // activate the fixture in a release-derived build. Valid values: "off" (default, real paging
    // source), "source_unavailable" -- see BrowseDebugFixtureMode.
    fun browseFixtureFailureMode() = preferenceStore.getString("browse_fixture_failure_mode", "off")
    // KMK <--

    // KMK: debug-only Sources To Try fixture. The consumer also requires BuildConfig.DEBUG, so a
    // stale preference cannot activate this path in release-derived builds.
    fun sourcesToTryFixtureMode() = preferenceStore.getString("sources_to_try_fixture_mode", "off")

    // For You's synthetic fixture is available in debug and the designated benchmark build only.
    // Other release-derived builds ignore this preference when resolving recommendation inputs.
    fun forYouFixtureMode() = preferenceStore.getString(
        "for_you_fixture_mode",
        if (BuildConfig.KMK_BENCHMARK_FIXTURE) "top_picks" else "off",
    )

    // Debug-only Best Version paired-record fixture. Its consumer additionally requires the exact
    // isolated profile, Evaluation Mode, fixture signer, and both installed fixture source identities.
    fun bestVersionPairedFixtureMode() = preferenceStore.getString("best_version_paired_fixture_mode", "off")

    // Debug-only Alternate Source Reader fixture scenario. The runtime additionally requires the
    // exact isolated profiles, Evaluation Mode, signer, and installed fixture source identities.
    fun alternateSourceReaderFixtureScenario() =
        preferenceStore.getString("alternate_source_reader_fixture_scenario", "off")

    // KMK --> v0.7.31: C3 — rated count at the time evaluation was last launched (for profile-changed prompt)
    /** Total rated manga count when source evaluation was last started. -1 = never run. */
    // -2 falls back to old evaluation preferences. -1 means the reader reset the reminder.
    fun sourceEvaluationSuggestionRatingBaseline() = preferenceStore.getInt("source_evaluation_suggestion_rating_baseline", -2)

    fun sourceEvaluationLastRunRatingCount() = preferenceStore.getInt("source_evaluation_last_run_rating_count", -1)
    // KMK <--

    // KMK --> SEC-01 v0.7.16: leftover extension detection after process death
    /** Package name of a Shizuku-installed extension that was left behind by a process-death interruption. Blank = none. */
    fun sourceEvaluationLeftoverPkg() = preferenceStore.getString("source_evaluation_leftover_pkg", "")
    // KMK <-- v0.7.6
    // KMK <-- v0.6.20

    // KMK --> v0.7.8: same-manga matching and best-version comparison settings
    /** Max results per source for bounded same-manga workflows (Love/Like/Dislike/Seen/Favorite/Best-version). Valid: 1–10. Default 2. */
    fun sameMangaMatchResultsPerSource() = preferenceStore.getInt("same_manga_match_results_per_source", 2)

    /** Legacy boolean retained for reading preferences created before selection modes. */
    fun sameMangaMatchPreselectResults() = preferenceStore.getBoolean(LEGACY_PRESELECT_KEY, true)

    /**
     * Default selection mode for other-version candidates. New installs use exact-title matching;
     * existing installs retain an explicitly stored legacy boolean until the user chooses a mode.
     */
    fun sameMangaMatchPreselectionMode() = preferenceStore.getString(
        PRESELECTION_MODE_KEY,
        if (preferenceStore.getAll().containsKey(LEGACY_PRESELECT_KEY)) "" else "exact_name",
    )

    /** Whether the reader may offer the rating prompt after the latest chapter is completed. */
    fun chapterCompletionRatingPromptEnabled() = preferenceStore.getBoolean(
        "chapter_completion_rating_prompt_enabled",
        true,
    )

    /** Whether a successful completion rating may offer the other-versions follow-up. */
    fun chapterCompletionRatingOtherVersionsPromptEnabled() = preferenceStore.getBoolean(
        "chapter_completion_rating_other_versions_prompt_enabled",
        true,
    )

    /** Whether ratings may follow explicitly confirmed, already locally tracked versions. */
    fun confirmedTrackedVersionRatingPropagationEnabled() = preferenceStore.getBoolean(
        "confirmed_tracked_version_rating_propagation_enabled",
        true,
    )

    fun confirmedTrackedVersionLocalTrackingPropagationEnabled() = preferenceStore.getBoolean(
        "confirmed_tracked_version_local_tracking_propagation_enabled",
        true,
    )

    // KMK v0.9.0: sets in Groups with the same name the user chose to keep apart, each as its sorted group IDs joined by ","
    internal fun groupSafeguardsReadable(): Boolean {
        val store = preferenceStore as? eu.kanade.tachiyomi.data.preference.DatabaseBackedPreferenceStore ?: return true
        return store.isReadable(SAME_NAME_GROUPS_KEPT_APART_PREF_KEY) &&
            store.isReadable(exh.recs.matching.GroupJoinConfirmations.PREFERENCE_KEY)
    }

    fun sameNameGroupsKeptApart() = preferenceStore.getStringSet(SAME_NAME_GROUPS_KEPT_APART_PREF_KEY, emptySet())

    fun automaticExactNameGroupJoinEnabled() = preferenceStore.getBoolean("automatic_exact_name_group_join_enabled", true)

    // KMK v0.9.0: the reader hid the Get started card on an empty library
    fun getStartedCardHidden() = preferenceStore.getBoolean("kmk_get_started_card_hidden", false)

    fun automaticExactNameGroupJoinExclusions() = preferenceStore.getStringSet("automatic_exact_name_group_join_exclusions", emptySet())

    /** Whether local tracking should infer its initial status from reading facts. Defaults on. */
    fun automaticLocalTrackingStatusInferenceEnabled() = preferenceStore.getBoolean(
        "automatic_local_tracking_status_inference_enabled",
        true,
    )

    /** Derives the rated-group primary only when the user has not chosen one explicitly. */
    fun automaticRatedGroupPrimaryEnabled() = preferenceStore.getBoolean(
        "automatic_rated_group_primary_enabled",
        true,
    )

    /** Whether rated-manga actions are entered from the top-right selection affordance. */
    fun ratedMangaActionsUseSelection() = preferenceStore.getBoolean(
        RATED_MANGA_ACTIONS_USE_SELECTION_PREF,
        true,
    )

    /** Number of pages sampled per candidate chapter in Best Version preview. Valid: 2, 5, 10. Default 5. */
    fun bestVersionPreviewSampleSize() = preferenceStore.getInt("best_version_preview_sample_size", 5)

    /** When true, automatic sample skips first 1–2 pages (avoids credits/covers/ads). */
    fun bestVersionAvoidFirstPages() = preferenceStore.getBoolean("best_version_avoid_first_pages", true)
    // KMK <--
    // KMK <--

    companion object {
        const val SAME_NAME_GROUPS_KEPT_APART_PREF_KEY = "same_name_groups_kept_apart"
        const val PINNED_SOURCES_PREF_KEY = "pinned_catalogues"
        private const val LEGACY_PRESELECT_KEY = "same_manga_match_preselect_results"
        private const val PRESELECTION_MODE_KEY = "same_manga_match_preselection_mode"
        const val RATED_MANGA_ACTIONS_USE_SELECTION_PREF = "rated_manga_actions_use_selection"
    }
    // KMK <--
}
