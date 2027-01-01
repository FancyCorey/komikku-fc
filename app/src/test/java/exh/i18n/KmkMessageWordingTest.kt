package exh.i18n

import exh.recs.KmkRecsReleaseNotes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

// KMK v0.9.0: messages say what went wrong and what to do next, in one consistent wording
class KmkMessageWordingTest {

    @Test
    fun `reviewed messages use plain consistent wording`() {
        val strings = values("../i18n-kmk/src/commonMain/moko-resources/base/strings.xml", "string").mapValues { it.value.single() }
        val plurals = values("../i18n-kmk/src/commonMain/moko-resources/base/plurals.xml", "item", parentName = true)
        val reviewed = reviewedStrings.map { it to strings.getValue(it) } +
            reviewedPlurals.flatMap { name -> plurals.getValue(name).map { name to it } }
        val banned = listOf("could not", "failed to", "unable to", " -- ", "please ")
        reviewed.forEach { (name, value) ->
            banned.forEach { phrase -> assertTrue(phrase !in value.lowercase(), "$name: $value") }
            assertTrue("Not Interested" !in value, "$name keeps one spelling of Not interested: $value")
        }
        assertEquals("Couldn’t load in the last refresh", strings["rec_source_status_error"])
        assertEquals("Not reached in the last refresh", strings["rec_source_status_not_searched_limit"])
        assertEquals("Not interested", strings["not_interested_manga_title"])
        assertEquals("Couldn’t update %1\$d manga. Try again.", strings["rec_for_you_action_all_failed"])
        assertEquals("Couldn’t save the change. Try again.", strings["link_group_management_operation_failed"])
        assertEquals("Lower repeated picks", strings["rec_exposure_window"])
        assertEquals("Reset the recheck reminder", strings["reset_ratings_baseline_title"])
        assertEquals(
            "Clear the reminder until a source check completes again.",
            values("src/main/res/values/kmk_followup_4.xml", "string").getValue("kmk_suggestion_reset_summary").single(),
        )
        assertEquals("Skip sources that find nothing", strings["rec_auto_recheck_apply"])
        assertTrue(strings.getValue("rec_hub_skipped_row_summary").contains("Skip sources that find nothing"))
        assertTrue(strings.getValue("rec_hub_skipped_row_summary").contains("Automatic checks"))
    }

    @Test
    fun `What's New and the release notes describe the clearer messages and settings`() {
        val current = KmkRecsReleaseNotes.MARKDOWN.substringBefore("## KMK-Recs v0.8.25")
        assertTrue(current.contains("**Clearer messages:**"))
        assertTrue(current.contains("**Clearer settings:**"))
        listOf("../docs/kmk/release-notes.md", "../docs/kmk/releases/v0.9.0.md").forEach {
            val text = File(it).readText()
            assertTrue(text.contains("says so instead of **Error**"), it)
            assertTrue(text.contains("**Reset the recheck reminder**"), it)
        }
    }

    private fun values(file: String, tag: String, parentName: Boolean = false): Map<String, List<String>> {
        val factory = DocumentBuilderFactory.newInstance()
            .apply { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        val document = factory.newDocumentBuilder().parse(File(file))
        val nodes = document.getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
            .groupBy(
                { if (parentName) (it.parentNode as Element).getAttribute("name") else it.getAttribute("name") },
                { it.textContent },
            )
    }

    private val reviewedStrings = listOf(
        "rec_source_status_error",
        "rec_source_status_not_searched_limit",
        "rec_source_status_duplicate_hidden",
        "rec_source_status_disabled",
        "taste_settings_tag_prefs",
        "taste_settings_tag_dialog_title",
        "taste_settings_sources",
        "taste_settings_rated_visibility",
        "rec_settings_index_for_you_sources",
        "rec_settings_index_taste_filters",
        "source_evaluation_options",
        "source_evaluation_skip_evaluated",
        "source_evaluation_include_explicit",
        "source_evaluation_unsafe_sources_title",
        "source_evaluation_blocked_packages_title",
        "source_evaluation_crash_recovery_marked_unsafe",
        "source_evaluation_crash_recovery_stale_cleared",
        "rec_for_you_action_success",
        "rec_for_you_action_partial_failure",
        "rec_for_you_action_all_failed",
        "rec_bulk_action_undo_partial_failure",
        "eval_undo_conflict_single",
        "eval_undo_not_undoable",
        "migration_dialog_not_started",
        "chapter_completion_action_failed",
        "migration_list_item_failed_retryable",
        "source_evaluation_reassess_button",
        "source_evaluation_verdict_strong_fit",
        "source_evaluation_verdict_worth_trying",
        "source_evaluation_verdict_poor_search",
        "loved_manga_title",
        "liked_manga_title",
        "disliked_manga_title",
        "not_interested_manga_title",
        "not_interested_manga_empty",
        "loved_manga_error",
        "liked_manga_error",
        "disliked_manga_error",
        "not_interested_manga_error",
        "loved_manga_group_toggle",
        "loved_manga_no_clear_duplicates",
        "rec_match_applying_favorite",
        "rec_match_mode_invalid",
        "rec_bundle_import_title",
        "rec_bundle_import_state_resolving",
        "rec_bundle_export_loved_manga",
        "rec_bundle_export_liked_manga",
        "rec_bundle_export_disliked_manga",
        "rec_bundle_export_failure",
        "rec_bundle_load_error_file_too_large",
        "rec_bundle_load_error_malformed_json",
        "rec_bundle_load_error_malformed_json_unknown",
        "source_evaluation_rec_quality_no_tags",
        "source_evaluation_rec_quality_outdated",
        "source_evaluation_rec_quality_section_title",
        "rec_source_fit_often_errors",
        "rec_source_fit_deduplicated",
        "rec_reset_discovery_history_confirm",
        "source_evaluation_job_conflict_evaluation_running",
        "source_evaluation_offline_error",
        "identity_review_legacy",
        "identity_review_conflict_notice",
        "best_version_no_candidates",
        "best_version_chapter_match_nearest",
        "best_version_migrate_not_undoable",
        "best_version_error_origin_missing",
        "best_version_preview_page_failed",
        "ocr_pages_failed",
        "rec_error_network",
        "extension_store_operation_failed",
        "rec_error_file_access",
        "rec_error_extension_incompatible",
        "rec_error_internal",
        "reader_page_load_error",
        "rec_error_authentication",
        "rec_bundle_load_error_file_open_failed",
        "source_evaluation_outdated_reassess_needed",
        "source_evaluation_outdated_excluded_here",
        "source_evaluation_metadata_sparse",
        "source_evaluation_verdict_review_explanation",
        "rec_source_metadata_tag_diagnostics_filter_sparse",
        "source_evaluation_error_candidate_load_failed",
        "source_evaluation_error_candidate_load_failed_unknown",
        "source_evaluation_connectivity_lost",
        "source_evaluation_no_actionable_work",
        "source_evaluation_blocked_package_newer_available",
        "rec_for_you_focus_match_all",
        "rec_for_you_focus_match_any",
        "rec_for_you_source_evaluated_candidates",
        "rec_settings_focus_header",
        "quality_signal_history_title",
        "link_group_management_operation_failed",
        "reader_presets_load_retry",
        "bulk_group_partial",
        "source_evaluation_rec_error_kind",
        "source_evaluation_rec_error_kind_no_taste_evidence",
        "source_evaluation_rec_error_kind_install_failed",
        "source_evaluation_rec_error_kind_ext_did_not_load",
        "source_evaluation_rec_error_kind_source_ambiguous",
        "source_evaluation_rec_error_kind_no_genre_metadata",
        "source_evaluation_probe_error_network",
        "source_evaluation_probe_error_extension_incompatible",
        "source_evaluation_probe_error_internal",
        "rated_manga_group_undo_failed",
        "linked_version_list_primary_hint",
        "source_evaluation_runtime_health_disable_confirm_body",
        "source_evaluation_runtime_health_retry",
        "extension_export_failed",
        "extension_export_source_missing",
        "extension_export_cleanup_failed",
        "extension_export_cleanup_incomplete_body",
        "library_export_failed",
        "local_tracking_date_order_error",
        "local_tracking_group_rating_failed",
        "tracking_sync_failed",
        "tracking_sync_partial",
        "local_tracking_no_metadata",
        "tracking_remote_remove_unconfirmed",
        "error_source_internal",
        "error_load_internal",
        "same_name_groups_working",
        "same_name_groups_unsaved",
        "automatic_exact_name_group_join_undo_pending",
        "same_name_groups_failed",
        "rec_why_this_no_tags",
        "download_failed_offline",
        "download_folder_unavailable",
        "reading_schedule_activity_unavailable",
        "accessibility_expand_link_group",
        "accessibility_collapse_link_group",
    )

    private val reviewedPlurals = listOf(
        "rec_bulk_action_rated_all_failed",
        "rec_bulk_action_not_interested_success",
        "rec_bulk_action_not_interested_all_failed",
        "rec_bulk_action_clear_rating_all_failed",
        "rec_bulk_action_not_interested_manga_fragment",
        "eval_undo_summary_not_interested",
        "eval_undo_restored_partial_single",
        "eval_undo_conflict_group",
        "eval_undo_unresolved_item_fragment",
        "source_evaluation_stale_reassess_complete_partial",
        "source_evaluation_reconciliation_failed_warning",
        "ocr_unreadable_chapters",
        "rec_match_apply_favorite",
        "source_evaluation_cleanup_prompt_required_warning",
        "source_evaluation_cleanup_failed_warning",
        "source_evaluation_detail_enriched_count",
        "source_evaluation_detail_enrichment_failed_count",
        "source_evaluation_error_count",
        "source_evaluation_candidates_evaluated_hidden",
        "source_evaluation_candidates_explicit_hidden",
        "source_evaluation_candidates_unsafe_hidden",
        "source_evaluation_candidates_unassessed_remaining",
    )
}
