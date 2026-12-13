package exh.recs.settings

// KMK v0.9.4
/**
 * Static row keys of [RecommendationDiagnosticsSettingsScreen], in the order the screen declares them. Search
 * scrolls by index into this list (see [resolveAnchorIndex]), so a missing or misplaced key sends the reader to the
 * wrong row. [visibleKeys] inserts the source diagnostics and reset rows at their actual positions.
 */
internal object RecommendationDiagnosticsAnchorOrder {
    val KEYS = listOf(
        "data_saving_header",
        "data_saving_content",
        "display_performance_header",
        "refresh_hint",
        "result_budget",
        "versions_quality_header",
        "same_manga_results_per_source",
        "same_manga_preselect",
        "chapter_completion_rating_prompt",
        "rated_manga_action_placement",
        "chapter_completion_rating_other_versions_prompt",
        "confirmed_tracked_version_rating_propagation",
        "confirmed_tracked_version_local_tracking_propagation",
        "automatic_exact_name_group_join",
        "automatic_local_tracking_status_inference",
        "automatic_rated_group_primary",
        "tracking_settings_link",
        "manage_link_groups",
        "identity_review",
        "best_version_header",
        "best_version_sample_size",
        "best_version_avoid_first_pages",
        "group_preview_budget",
        "source_diagnostics_header",
        "auto_check_skipped_sources",
        "reset_and_clear_header",
        "management_header",
        "quality_signal_history_entry",
        "discovery_cache_header",
        "enrichment_cap",
        "discovery_effort_header",
        "discovery_effort_content",
        "discovery_candidate_budget",
        "clear_discovery_history",
        "focus_header",
        "focus_open_on_for_you",
        "focus_explanation",
        "focus_saved_modes",
        "taste_diagnostics_header",
        "taste_diagnostics_content",
        "source_metadata_tag_diagnostics_header",
        "source_metadata_tag_diagnostics_content",
    )

    fun visibleKeys(
        section: RecommendationDiagnosticsSection,
        diagnosticsRows: List<String>?,
        hasSkippedSources: Boolean,
    ): List<String> = buildList {
        for (key in KEYS) {
            if (!section.includes(key)) continue
            when (key) {
                "source_diagnostics_header" -> if (diagnosticsRows != null) {
                    add(key)
                    addAll(diagnosticsRows)
                }
                "reset_and_clear_header" -> {
                    add(key)
                    ResetAndClearActions.Action.entries.forEach { add(resetActionKey(it)) }
                }
                "auto_check_skipped_sources" -> if (hasSkippedSources) add(key)
                "management_header" -> if (section == RecommendationDiagnosticsSection.ALL) add(key)
                else -> add(key)
            }
        }
    }

    fun resetActionKey(action: ResetAndClearActions.Action): String = "reset_and_clear_${action.name}"
}
