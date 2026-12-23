package exh.i18n

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class KmkSettingsPlainLanguageCopyTest {
    private val strings = DocumentBuilderFactory.newInstance()
        .apply { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        .newDocumentBuilder()
        .parse(File("../i18n-kmk/src/commonMain/moko-resources/base/strings.xml"))
        .getElementsByTagName("string")
        .let { nodes ->
            (0 until nodes.length).map { nodes.item(it) as Element }
                .associate { it.getAttribute("name") to it.textContent }
        }

    @Test
    fun `manga actions keep a short label separate from the browse setting`() {
        assertEquals("Suggestions", strings.getValue("pref_source_related_mangas"))
        assertEquals("Show suggestions from the source", strings.getValue("pref_source_related_mangas_settings"))
    }

    @Test
    fun `short manga weighting explains the selected threshold and distinguishes filtering`() {
        val summary = strings.getValue("rec_recent_reading_min_chapters_summary").format(5)
        assertTrue(summary.contains("fewer than 5 chapters") && summary.contains("still appear"))
        assertTrue(strings.getValue("rec_short_manga_full_weight").contains("just as much"))
    }

    @Test
    fun `version search limits and initial selection explain separate choices`() {
        val limit = strings.getValue("same_manga_match_results_per_source_summary")
        assertTrue(limit.contains("search by title") && limit.contains("group versions") && limit.contains("best version"))
        val selected = strings.getValue("same_manga_match_preselect_summary")
        assertTrue(selected.contains("exact title matches") && selected.contains("before confirming"))
    }

    @Test
    fun `one copy explains team preference and skips across translations`() {
        val summary = strings.getValue("pref_download_one_copy_summary")
        assertTrue(summary.contains("prefer the team you last read"))
        assertTrue(summary.contains("skip chapters already read, downloaded or queued in another translation"))
        assertTrue(summary.contains("Download next") && summary.contains("Download unread"))
    }

    @Test
    fun `automatic grouping explains confirmation and what can be shared`() {
        val summary = strings.getValue("automatic_exact_name_group_join_summary")
        assertTrue(summary.contains("Confirm exact title matches without review"))
        assertTrue(summary.contains("Share ratings, progress and tracking according to your settings"))
    }

    @Test
    fun `download index help keeps the manual scan route and localized labels`() {
        val summary = strings.getValue("download_cache_renew_interval_summary")
        val arguments = Regex("%[1-9]" + Regex.escape("$") + "s").findAll(summary).map { it.value }.toList()
        assertEquals(listOf("%1\$s", "%2\$s", "%3\$s"), arguments)
        assertTrue(summary.contains("doesn’t check for downloaded chapters on its own"))
    }

    @Test
    fun `alternate reading and OCR keep return privacy and file consequences`() {
        val intro = strings.getValue("alternate_source_intro_message")
        assertTrue(intro.contains("Back to original source") && intro.contains("top bar"))

        val scan = strings.getValue("ocr_index_all_confirm_message")
        assertTrue(scan.contains("Page text stays on this device"))
        assertTrue(scan.contains("may send usage data"))

        listOf("index", "chapter", "manga").forEach { scope ->
            val key = "ocr_clear_${scope}_confirm_message"
            assertEquals("Your chapter files stay on this device.", strings.getValue(key))
        }
    }
}
