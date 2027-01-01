package exh.recs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// KMK v0.8.9 -->
/**
 * Tests for [KmkRecsReleaseNotes]. `MARKDOWN` remains a plain string (not a structured model) — see
 * the v0.8.9 implementation report and the in-code comment on `KmkRecsReleaseNotes.MARKDOWN` for why
 * that was the safer choice given `WhatsNewScreen`'s existing `MarkdownRender`/`GFMFlavourDescriptor`
 * renderer already fully supports the required hierarchy. These tests parse the same heading pattern
 * the renderer treats as a version boundary (`## KMK-Recs vX.Y.Z`) so regressions in history
 * ordering/completeness/duplication are still caught mechanically, without a structured data model.
 */
class KmkRecsReleaseNotesTest {

    @Test
    fun `current notes cover name hiding on linked screens without promising pause-free loading`() {
        val current = KmkRecsReleaseNotes.MARKDOWN.substringBefore("## KMK-Recs v0.8.23.1")
        assertTrue(current.contains("group management, the linked-version list and skipped-source diagnostics hide source names"))
        assertFalse(current.contains("opens without a pause"))
        assertTrue(current.contains("every locally tracked confirmed version"))
        assertFalse(current.contains("every confirmed version at once"))
        assertTrue(publicReleaseNotes.contains("every locally tracked confirmed version"))
    }

    @Test
    fun `current notes explain how to reach manga groups and act on one version`() {
        val current = KmkRecsReleaseNotes.MARKDOWN.substringBefore("## KMK-Recs v0.8.25")
        assertTrue(current.contains("Tracked manga groups in Library"))
        assertTrue(current.contains("has exactly the same title as one of your groups"))
        assertTrue(current.contains("**Check sources automatically** to test For You searches on eligible installed sources"))
        assertTrue(publicReleaseNotes.contains("**[Check sources automatically]("))
        assertTrue(current.contains("Suggested for you lets you choose which extensions to install"))
        assertTrue(current.contains("Focus keeps the edition that matches your filter"))
        assertTrue(current.contains("skips unconfirmed versions already in the group"))
        assertFalse(current.contains("Review a group while tracking"))
        assertTrue(current.contains("removes a preference or dislike"))
        assertTrue(current.contains("whether Popular returned titles, came back empty, or failed to load"))
        assertTrue(publicReleaseNotes.contains("separate **Catalogue** and **For You search** samples"))
        assertTrue(current.contains("Tap **Merge all matching groups** once to start merging"))
        assertTrue(publicReleaseNotes.contains("Tap **Merge all matching groups** once to start merging"))
        assertTrue(current.contains("cover or title to open its manga page"))
        assertTrue(current.contains("Use the three dots on a source to make it the Main source, move it or remove it"))
        assertTrue(publicReleaseNotes.contains("compare the Main covers of existing groups"))
    }

    @Test
    fun `current public and in-app notes explain missing-source covers and Main selection`() {
        val inApp = sectionBodies().first { it.first == "v0.9.0" }.second
        val public = publicReleaseNotes.substringAfter("## What changed in v0.9.0").substringBefore("\n## ")
        val coverNotes = listOf(
            "in-app" to inApp.lineSequence().first { it.contains("**Group covers:**") },
            "public" to public.lineSequence().first { it.contains("**[Missing-source covers](") },
        )
        coverNotes.forEach { (surface, note) ->
            assertTrue(note.contains("a missing source can only show a custom cover or a copy the app already saved"), surface)
            assertTrue(note.contains("another version's cover"), surface)
            assertTrue(note.contains("On other screens, the app can still try the saved image address"), surface)
        }

        listOf("in-app" to inApp, "public" to public).forEach { (surface, notes) ->
            assertTrue(notes.contains("another available version becomes Main if there is one"), surface)
            assertTrue(notes.contains("The original version stays in the group and becomes Main again when its source returns"), surface)
            assertTrue(notes.contains("unless you chose a different Main"), surface)
        }
    }

    private val recommendationStrings = File("../i18n-kmk/src/commonMain/moko-resources/base/strings.xml").readText()
    private val publicReleaseNotes = File("../docs/kmk/release-notes.md").readText().replace("\r\n", "\n")

    private val headingRegex = Regex("(?m)^\\s*## KMK-Recs (v\\S+)\\s*$")

    private fun headingMatches(): List<MatchResult> = headingRegex.findAll(KmkRecsReleaseNotes.MARKDOWN).toList()

    private fun headings(): List<String> = headingMatches().map { it.groupValues[1] }

    @Test
    fun `the current VERSION_NAME appears as the first (newest) heading`() {
        val first = headings().first()
        assertEquals(KmkRecsReleaseNotes.VERSION_NAME.removePrefix("KMK-Recs "), first)
    }

    // KMK v0.9.0: every user-visible 0.9.0 change has its line, and no speed number is promised
    @Test
    fun `the v0_9_0 entry covers every change in the release`() {
        val section = sectionBodies().first { it.first == "v0.9.0" }.second
        listOf(
            "**Track locally finds your groups:**",
            "dismissing the prompt leaves that manga unchanged",
            "Retry setup in the Trackers dialog or on that manga’s row",
            "still undo the join from the Trackers dialog",
            "**Track locally for several manga:**",
            "Tap Choose a group on a row",
            "Done takes you back",
            "**Library exports:**",
            "**Recommendation bundles:**",
            "**Download from one scanlator:**",
            "**One copy of each chapter:**",
            "**Groups with the same name:**",
            "**For You refresh loads less:**",
            "**Downloads into a chosen folder:**",
            "**Download errors say why:**",
            "**Extension stores:**",
            "**Track locally:**",
            "If a chapter can’t be matched, choose it from the list",
            "Use a result’s More actions button to clear saved text",
            "**Reader presets:**",
            "**Local tracking numbers:** Paste a score or chapter number",
            "**AniList:** Removing an older tracking link",
            "If a tracker cannot confirm removal",
            "**Reading schedule:** Undo in Action History restores whether the schedule was enabled, its mode, and its times together.",
            "**For You:**",
            "**Downloads:**",
            "**Tracking sheet:**",
            "**Tidy up:**",
            "**Main source comes back:**",
            "**Recommendation Settings:**",
            "**Find new sources:**",
            "**Search text in downloads:**",
            "**Google Drive:**",
            "**MangaBaka:**",
            "**Calendar:**",
            "**Extension updates from the right store:**",
            "**Global search:**",
            "**Smart update intervals:**",
            "**LANraragi:**",
        ).forEach { assertTrue(section.contains(it), "missing in v0.9.0: $it") }
        assertFalse(Regex("""\d+(\.\d+)?\s?(s|ms|seconds|%)\b""").containsMatchIn(section), "v0.9.0 must not promise a timing")
    }

    // The base release preserves one short line per change.
    @Test
    fun `the v0_9_1 entry covers every change in the release and stays short`() {
        val section = sectionBodies().first { it.first == "v0.9.1" }.second
        listOf(
            "**Suggested extensions:**",
            "**Trust extensions together:**",
            "**Arrange Browse:**",
            "**More recommendations:**",
            "**New group searches your sources:**",
            "**For You:** An empty page can be pulled to refresh",
            "**Best Version Copy or Migrate:**",
            "**Rate sources:**",
            "**Arrange sources automatically:**",
            "**Preload while reading online:**",
            "**Dropped when you lose interest:**",
            "**Migration:**",
            "**Share rating with other sources:**",
            "**Sources that keep failing:**",
        ).forEach { assertTrue(section.contains(it), "missing in v0.9.1: $it") }
        assertTrue(section.split(Regex("""\s+""")).size < 450, "v0.9.1 should stay short")
    }

    @Test
    fun `the candidate highlights cover the user-visible changes`() {
        val highlights = KmkRecsReleaseNotes.HIGHLIGHTS
        assertEquals(3, highlights.size)
        assertTrue(highlights.any { "sub-categories" in it })
        assertTrue(highlights.any { "pages" in it })
        assertTrue(highlights.any { "AniList" in it })
    }

    @Test
    fun `the published v093 highlights remain in its full history`() {
        val candidate = sectionBodies().first { it.first == "v0.9.3" }.second
        listOf("**Best Version:**", "**Source checks:**", "**For You:**", "**Manga groups:**", "**Ratings:**").forEach { assertTrue(candidate.contains(it)) }
        assertTrue(candidate.contains("Arrange sources keeps pinned sources in place."))
        val section = sectionBodies().first { it.first == "v0.9.2" }.second
        assertTrue(section.contains("**Action history:** Tap the clock icon at the top of History."))
        assertTrue(section.contains("**Suggested extensions:** Best fit shows Strong fit above Worth trying in Extensions and See all."))
        assertTrue(section.contains("**Clear prompts:** See which history entries, source marks, or other records will be removed"))
    }

    @Test
    fun `the display version uses the approved forward-facing product name`() {
        assertEquals("Komikku FC v0.9.7", KmkRecsReleaseNotes.DISPLAY_VERSION_NAME)
        assertTrue(KmkRecsReleaseNotes.VERSION_NAME.startsWith("KMK-Recs "))
    }

    @Test
    fun `rendered release notes use the forward-facing product name`() {
        val displayMarkdown = KmkRecsReleaseNotes.displayMarkdown()

        assertTrue(displayMarkdown.contains("## Komikku FC v0.9.1"))
        assertTrue(displayMarkdown.contains("## Komikku FC v0.9.0"))
        assertTrue(displayMarkdown.contains("## Komikku FC v0.8.25"))
        assertTrue(displayMarkdown.contains("## Komikku FC v0.8.24"))
        assertTrue(displayMarkdown.contains("## Komikku FC v0.8.23.1"))
        assertFalse(displayMarkdown.contains("KMK-Recs"))
        assertTrue(KmkRecsReleaseNotes.MARKDOWN.contains("## KMK-Recs v0.8.23.1"))
    }

    @Test
    fun `no duplicate version headings`() {
        val all = headings()
        assertEquals(all.size, all.toSet().size, "duplicate version heading(s) found: ${all.groupingBy { it }.eachCount().filterValues { it > 1 }}")
    }

    @Test
    fun `every v0_8_x version from v0_8_0 through the previous release is present`() {
        val all = headings().toSet()
        val expected = listOf(
            "v0.8.0", "v0.8.1-fix1", "v0.8.1-fix2", "v0.8.1-fix3", "v0.8.1-fix4",
            "v0.8.2", "v0.8.3", "v0.8.4", "v0.8.5", "v0.8.6", "v0.8.7", "v0.8.8", "v0.8.9",
        )
        val missing = expected.filterNot { it in all }
        assertTrue(missing.isEmpty(), "missing historical v0.8.x entries: $missing")
    }

    // KMK v0.8.10-fix9 -->
    @Test
    fun `known historical versions across the full history still exist after the changelog conversion`() {
        val all = headings().toSet()
        val expected = listOf(
            "v0.8.11", "v0.8.10-fix9", "v0.8.10", "v0.8.9", "v0.8.8", "v0.8.0",
            "v0.7.47", "v0.7.45", "v0.7.0", "v0.6.8", "v0.5.0", "v0.4.2",
        )
        val missing = expected.filterNot { it in all }
        assertTrue(missing.isEmpty(), "missing historical entries: $missing")
    }

    private fun sectionBodies(): List<Pair<String, String>> {
        val matches = headingMatches()
        return matches.mapIndexed { i, m ->
            val start = m.range.first
            val end = if (i + 1 < matches.size) matches[i + 1].range.first else KmkRecsReleaseNotes.MARKDOWN.length
            m.groupValues[1] to KmkRecsReleaseNotes.MARKDOWN.substring(start, end)
        }
    }

    @Test
    fun `the v0_8_23 entry documents linked group accessibility`() {
        val currentSection = sectionBodies().first { it.first == "v0.8.23.1" }.second

        assertTrue(currentSection.contains("**Linked-version accessibility:**"))
        assertTrue(currentSection.contains("screen-reader labels and expanded or collapsed state"))
    }

    @Test
    fun `the v0_8_23 entry documents observable screen state fixes`() {
        val currentSection = sectionBodies().first { it.first == "v0.8.23.1" }.second

        assertTrue(currentSection.contains("**Live screen state:**"))
        assertTrue(currentSection.contains("source-feed sorting availability in sync with saved searches"))
        assertTrue(currentSection.contains("debug-menu label formatting when the app language changes"))
    }

    @Test
    fun `the v0_8_23 entry documents URL-only open-source license access`() {
        val currentSection = sectionBodies().first { it.first == "v0.8.23.1" }.second

        assertTrue(currentSection.contains("**Open-source licenses:**"))
        assertTrue(currentSection.contains("browser link when a library lists its license by URL"))
    }

    @Test
    fun `the v0_8_23 entry documents retry for fullscreen image load failures`() {
        val currentSection = sectionBodies().first { it.first == "v0.8.23.1" }.second

        assertTrue(currentSection.contains("**Best Version fullscreen previews:**"))
        assertTrue(currentSection.contains("retry a page when its image download or decoding fails"))
        assertTrue(currentSection.contains("keeping already loaded pages intact"))
    }

    @Test
    fun `every version section contains a What's Changed heading`() {
        val missing = sectionBodies().filterNot { (_, body) -> body.contains("#### What's Changed") }.map { it.first }
        assertTrue(missing.isEmpty(), "sections missing '#### What's Changed': $missing")
    }

    @Test
    fun `every version section contains at least one New, Improved, or Fixed category heading`() {
        val categoryRegex = Regex("(?m)^##### (New|Improved|Fixed)$")
        assertFalse(Regex("(?m)^##### (Improve|Fix)$").containsMatchIn(KmkRecsReleaseNotes.MARKDOWN))
        val missing = sectionBodies().filterNot { (_, body) -> categoryRegex.containsMatchIn(body) }.map { it.first }
        assertTrue(missing.isEmpty(), "sections missing a category heading: $missing")
    }

    @Test
    fun `no version section has a flat bullet between its summary and What's Changed`() {
        val offenders = sectionBodies().filter { (_, body) ->
            val pre = body.substringBefore("#### What's Changed")
            Regex("(?m)^\\s*- ").containsMatchIn(pre)
        }.map { it.first }
        assertTrue(offenders.isEmpty(), "sections with a flat bullet before '#### What's Changed': $offenders")
    }

    @Test
    fun `the rendered changelog no longer contains stale wording about historical formatting decisions`() {
        val stale = listOf(
            "preserved exactly as it was written",
            "flat-bullet format",
            "reconfirmed this decision",
        )
        stale.forEach { phrase ->
            assertFalse(
                KmkRecsReleaseNotes.MARKDOWN.contains(phrase),
                "stale phrase still present in rendered changelog: \"$phrase\"",
            )
        }
    }

    @Test
    fun `v0 8 23 describes fail-closed For You source filters`() {
        val current = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")

        assertTrue(current.contains("For You source filters"))
        assertTrue(current.contains("profile restrictions active"))
    }

    @Test
    fun `v0 8 23 describes batched For You source results without a speed claim`() {
        val current = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")

        assertTrue(current.contains("For You refresh"))
        assertTrue(current.contains("successful source results are applied in batches as source requests finish"))
        assertTrue(current.contains("Refresh time still depends on how quickly your sources respond"))
        assertFalse(current.contains("waiting for the slowest source"))
    }
    // KMK <--

    @Test
    fun `history is substantial - no accidental truncation of older entries`() {
        // Regression guard: as of v0.8.11 this file has 87 entries going back to v0.4.2 (confirmed
        // by counting real "## KMK-Recs vX.Y.Z" headings). A truncation bug (e.g. an accidentally-
        // closed triple-quoted string) would silently drop most of them; the >= bound intentionally
        // still passes as future versions add more entries, without needing to be bumped every
        // release.
        assertTrue(headings().size >= 87, "expected at least 87 historical entries, found ${headings().size}")
    }

    @Test
    fun `headings are in strictly descending chronological order as written (newest-first)`() {
        // The renderer relies on source order for "newest first" -- verify the file wasn't
        // accidentally reordered. The candidate precedes the published release.
        val all = headings().drop(12)
        assertEquals(
            listOf("v0.9.7", "v0.9.6-fix1", "v0.9.6", "v0.9.5", "v0.9.4", "v0.9.3-fix2", "v0.9.3-fix1", "v0.9.3", "v0.9.2", "v0.9.1-fix1", "v0.9.1", "v0.9.0"),
            headings().take(12),
        )
        assertEquals("v0.8.25", all[0])
        assertEquals("v0.8.24", all[1])
        assertEquals("v0.8.23.1", all[2])
        assertEquals("v0.8.22", all[3])
        assertEquals("v0.8.21-fix2", all[4])
        assertEquals("v0.8.21", all[5])
        assertEquals("v0.8.20-fix5", all[6])
        assertEquals("v0.8.20-fix4", all[7])
        assertEquals("v0.8.20-fix3", all[8])
        assertEquals("v0.8.20-fix2", all[9])
        assertEquals("v0.8.20-fix1", all[10])
        assertEquals("v0.8.20", all[11])
        assertEquals("v0.8.19", all[12])
        assertEquals("v0.8.18-fix1", all[13])
    }

    @Test
    fun `the new v0_8_9 entry uses the official What's Changed structure`() {
        val v089Section = KmkRecsReleaseNotes.MARKDOWN.substringAfter("## KMK-Recs v0.8.9").substringBefore("## KMK-Recs v0.8.8")
        assertTrue(v089Section.contains("#### What's Changed"))
        assertTrue(v089Section.contains("##### New"))
        assertTrue(v089Section.contains("##### Improved"))
    }

    @Test
    fun `the v0_8_9 entry omits an empty Fixed heading rather than rendering a blank section`() {
        val v089Section = KmkRecsReleaseNotes.MARKDOWN.substringAfter("## KMK-Recs v0.8.9").substringBefore("## KMK-Recs v0.8.8")
        assertFalse(v089Section.contains("##### Fixed"))
    }

    @Test
    fun `the new v0_8_10 entry uses the official What's Changed structure with all three sub-headings`() {
        val v0810Section = KmkRecsReleaseNotes.MARKDOWN.substringAfter("## KMK-Recs v0.8.10").substringBefore("## KMK-Recs v0.8.9")
        assertTrue(v0810Section.contains("#### What's Changed"))
        assertTrue(v0810Section.contains("##### New"))
        assertTrue(v0810Section.contains("##### Improved"))
        assertTrue(v0810Section.contains("##### Fixed"))
    }

    @Test
    fun `no internal build-channel terminology appears anywhere in the rendered changelog`() {
        val lower = KmkRecsReleaseNotes.MARKDOWN.lowercase()
        val forbidden = listOf("private build", "public build", "development artifact", "internal build")
        forbidden.forEach { term ->
            assertFalse(lower.contains(term), "forbidden build-channel term found: \"$term\"")
        }
    }

    // KMK v0.8.16: Find best version was moved out of the taste/rating dropdown into its own visible
    // manga action. Historical entries (e.g. v0.7.8, v0.6.20) legitimately used "rating menu" wording
    // for their own era and must not be rewritten -- only the current (newest) entry must not describe
    // the *current* placement that way.
    @Test
    fun `the current newest entry never describes Find best version as part of a rating menu`() {
        val sections = sectionBodies()
        val currentSection = sections.first().second.lowercase()
        assertFalse(currentSection.contains("rating menu"), "current changelog entry should not describe Find best version as inside a rating menu")
    }

    /** v0.8.21 itself (not "first" -- v0.8.21-fix2 is now first) retains its own historical claims unchanged. */
    private fun v0821Section(): String = sectionBodies().first { it.first == "v0.8.21" }.second

    @Test
    fun `the v0_8_21 entry covers the accepted focused recommendation and alignment changes`() {
        val section = v0821Section()
        assertTrue(section.contains("For You focus"))
        assertTrue(section.contains("16 KB ELF"))
        assertTrue(section.contains("Komikku FC"))
    }

    @Test
    fun `the v0_8_21 entry explains historical plans without internal review language`() {
        val section = v0821Section()
        listOf("ratings", "recommendation filters", "settings navigation", "comparing versions", "source recovery", "linked manga", "chapter matching", "tag information").forEach { topic ->
            assertTrue(section.contains(topic), "v0.8.21 entry omitted reader topic: $topic")
        }
        assertTrue(section.contains("planned at this point in the history"))
        assertTrue(section.contains("v0.8.21-fix2 and v0.8.22"))
        listOf("Accepted current scope", "registered host", "applicability-gated", "separately contracted", "unopened gate").forEach { phrase ->
            assertFalse(section.contains(phrase), "internal review wording remains: $phrase")
        }
    }

    @Test
    fun `alternate chapter and repeat switching fixes are documented`() {
        val currentSection = sectionBodies().first { it.first == "v0.8.22" }.second
        assertTrue(currentSection.contains("Alternate-source chapters"))
        assertTrue(currentSection.contains("scanlation groups"))
        assertTrue(currentSection.contains("Switching sources"))
        assertTrue(currentSection.contains("View in Reader"))
    }

    // KMK v0.8.23.1 -->
    @Test
    fun `v097 advances both version codes beyond v096 fix1`() {
        val androidCode = File("../app/build.gradle.kts").readLines()
            .single { it.startsWith("private val defaultAndroidVersionCode = ") }
            .substringAfter(" = ").trim().toInt()
        assertEquals(113, androidCode)
        assertEquals(804, KmkRecsReleaseNotes.VERSION_CODE)
        assertEquals("KMK-Recs v0.9.7", KmkRecsReleaseNotes.VERSION_NAME)
        assertFalse("v0.9.2-fix1" in headings())
    }

    // KMK --> v0.8.25: every accepted user-visible change maps to a line in the current entry, in reader language.
    @Test
    fun `the v0_8_25 entry maps each accepted change`() {
        val section = sectionBodies().first { it.first == "v0.8.25" }.second
        listOf(
            "**Sponsorship:**",
            "Sponsor the original developer",
            "not to the maintainer of Komikku FC",
            "**Reading schedule:**",
            "Enable reading schedule switch",
            "applied when you tap Save",
            "**Original Komikku release notes:**",
            "Original Komikku section",
            "offers Retry",
            "**About page:**",
            "Links are grouped by project",
            "Komikku FC privacy",
            "written for the original app",
            "**What's new:**",
            "each version as its own card",
            "**For You loading:**",
            "in the background instead of on the main thread",
            "**Compare versions from the reader:**",
            "Read from this version",
            "Nothing is migrated and your library is not changed",
            "**Source evaluation, split by job:**",
            "Update results button",
            "moved up to Find new sources",
            "Source match, the check of the sources you already use, is on Your taste",
            "on Troubleshooting itself",
            "Reset and clear group",
            "**For You ranking:**",
            "no longer outscores a focused one",
            "Checked once against a real library, it ranked about the same as before",
            "**Linked versions share everything when you add one:**",
            "That includes the manga you are on",
            "Share rating and progress",
            "**Group library automatically:**",
            "nothing is grouped until you choose Group selected",
            "**Reader presets:**",
            "The first tab of the reader settings has a Preset row",
            "**More like what you loved:**",
            "up to three extra searches per refresh",
            "**Dropped and On hold stay set:**",
            "Cannot judge",
            "**Preview from Best Version:**",
            "leaves no reading history, no read progress and no tracker update",
            "switches it on",
            "ratings have changed a lot or an extension was updated",
            "**Arrange sources on For You:**",
            "Arrange sources in the For You menu",
            "Done refreshes For You when the order changed",
        ).forEach { phrase -> assertTrue(section.contains(phrase), "v0.8.25 What's New is missing: $phrase") }
        listOf("faster", "speed up", "sped up", "quicker", "improves loading", "instantly").forEach { word ->
            assertFalse(section.lowercase().contains(word), "unsupported speed wording in v0.8.25: $word")
        }
        assertTrue(section.contains("#### What's Changed"))
    }
    // KMK <--

    // KMK --> v0.8.24: every accepted user-visible change maps to a line in the current entry, in reader language and
    // without a speed claim (no refresh-speed improvement was measured).
    @Test
    fun `the v0_8_24 entry maps each accepted change`() {
        val section = sectionBodies().first { it.first == "v0.8.24" }.second
        listOf(
            // recent-reading recommendations and its settings
            "**Recent-reading recommendations:**", "window of 1 to 30 days", "minimum chapters counted",
            "Blocked and disliked tags are never boosted",
            // linked-version ratings
            "**Group rating for linked versions:**", "or Not rated", "without overwriting a rating you set yourself",
            "**Rating linked versions:**", "**Best Version:**",
            // data saving
            "**Use less data on recommendations:**", "Automatic, Always and Never", "tries fewer search variations per source",
            "sources further down your list may not be searched", "at most 6 of your sources instead of 20", "Your filters are unchanged",
            "under Your taste", "beyond anything you read", "**Tracker privacy on linked versions:**",
            "**For You after enough rows:**", "**Minimum chapter count:**", "titles you have never opened", "**Slow sources:**", "a slow connection does not cut sources off", "**Focus tags:**", "folded under More tags", "Story and tropes", "**Troubleshooting:**", "Source evaluation, also in the For You menu", "**Taste reading:**", "**Help for failing sources:**", "Check source", "Don't use in For You", "**Sources that found nothing:**", "tries that source's Popular page", "**Looser matches:**", "Top Picks stays strict", "**For You feed source list:**", "**Automatic source check requirements:**", "A check you start yourself is not affected",
            "**Trackers when opening a manga:**", "at most once every 15 minutes", "Pull down to refresh to ask right away",
            // tracker updates
            "**Tracker refresh:**", "even with \"Sync reading progress from connected trackers\" off", "**Tracker retries:**",
            // For You scheduling and the Hide-known fix
            "**For You source scheduling:**", "instead of waiting for a whole group of five sources",
            "**Downloads:**", "rest of a large download", "**Hide manga you already know:**", "no longer reappears after Refresh",
            "**Komikku updates:**", "**Reading timer:**", "**Local tracking across linked versions:**", "A = B and B = C",
            "**Reading from an alternate source:**", "returns to the reader instead of your library", "**Linked versions list:**",
            "**Alternate sources in Reader settings:**", "Continue from another source",
            "**Tracker progress on other versions:**", "same tracker entry",
            // settings redesign and the optional automatic source check
            "**Automatic source check:**", "off until you turn it on", "never installs or removes a source or changes your source order", "Use results on For You",
            "**Recommendation Settings:**", "one entry per major feature", "Every setting is still there",
            // documentation capture pass
            "titled Confirmed versions", "hide source names", "**Focus picker:**", "Clear focus always clears it",
            "**Failing source counts:**", "same recent refreshes", "**Wording:**", "recent reading is used",
        ).forEach { phrase -> assertTrue(section.contains(phrase), "v0.8.24 What's New is missing: $phrase") }
    }

    @Test
    fun `the v0_8_24 entry makes no speed claim and uses the official structure`() {
        val section = sectionBodies().first { it.first == "v0.8.24" }.second
        listOf("faster", "speed up", "sped up", "quicker", "improves loading", "instantly").forEach { word ->
            assertFalse(section.lowercase().contains(word), "unsupported speed wording in v0.8.24: $word")
        }
        assertTrue(section.contains("#### What's Changed"))
        assertTrue(section.contains("##### New") && section.contains("##### Improved") && section.contains("##### Fixed"))
    }
    // KMK <--

    @Test
    fun `the v0_8_23 entry maps 16 KB Android memory page compatibility`() {
        val currentSection = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")

        assertTrue(currentSection.contains("16 KB memory pages"))
        assertTrue(currentSection.contains("improve compatibility"))
    }

    @Test
    fun `the v0_8_23 entry documents continuing with partial Best Version results`() {
        val currentSection = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")
        assertTrue(currentSection.contains("Best Version partial results"))
        assertTrue(currentSection.contains("later results cannot change the comparison"))
        assertTrue(publicReleaseNotes.contains("Best Version lets you continue with matches already found"))
    }

    @Test
    fun `the v0_8_23 entry describes shared same-manga source search scope`() {
        val currentSection = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")
        assertTrue(currentSection.contains("Same-manga source search"))
        assertTrue(currentSection.contains("version matching, and alternate-source reading"))
        assertTrue(publicReleaseNotes.contains("Same-manga source search"))
        assertTrue(publicReleaseNotes.contains("version matching, and alternate-source reading"))
    }

    @Test
    fun `the v0_8_23 entry documents retrying alternate-source failures`() {
        val currentSection = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")
        assertTrue(currentSection.contains("Fix one — alternate-source retry"))
        assertTrue(currentSection.contains("retry a failed source search or chapter lookup from the Reader"))
        assertTrue(publicReleaseNotes.contains("Retry a failed alternate-source search or chapter lookup from the Reader"))
    }

    @Test
    fun `the v0_8_23 entry maps Jump to last read list updates and screen cancellation`() {
        val currentSection = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")
        assertTrue(currentSection.contains("Jump to last read"))
        assertTrue(currentSection.contains("recheck the saved chapter if the displayed list changes during the jump"))
        assertTrue(currentSection.contains("cancel positioning when you leave the manga screen"))
    }

    @Test
    fun `the v0_8_23 Best Version search entry preserves configured settings`() {
        val currentSection = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")
        assertTrue(currentSection.contains("configured results-per-source limit"))
        assertTrue(currentSection.contains("title-selection and preview settings"))
        assertTrue(publicReleaseNotes.contains("respecting your Results per source limit"))
    }

    @Test
    fun `the v0_8_23 entry maps shorter-source progress and link-group changes`() {
        val currentSection = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")
        assertTrue(currentSection.contains("Shorter linked sources"))
        assertTrue(currentSection.contains("higher saved progress"))
        assertTrue(currentSection.contains("duplicate scanlation rows resolved consistently"))
        assertTrue(currentSection.contains("Confirmed versions"))
        assertTrue(currentSection.contains("only after identity confirmation succeeds"))
        assertTrue(currentSection.contains("Link group management"))
        assertTrue(currentSection.contains("undo a saved change"))
        assertTrue(publicReleaseNotes.contains("fewer chapters than the saved Local Tracking progress"))
        assertTrue(publicReleaseNotes.contains("fallback chapter numbers resolve duplicate scanlation rows consistently"))
        assertTrue(publicReleaseNotes.contains("supports adding, moving, merging, removing, ungrouping, and undoing changes"))
    }

    @Test
    fun `the v0_8_23 entry covers link-group cancellation and count-aware history summaries`() {
        val currentSection = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")

        assertTrue(currentSection.contains("Cancelling an ungroup keeps the existing group intact"))
        assertTrue(currentSection.contains("Action History"))
        assertTrue(currentSection.contains("correct number of versions added to or moved between groups"))
        assertTrue(publicReleaseNotes.contains("accurate counts for group additions and moves"))
        assertTrue(publicReleaseNotes.contains("Cancelling an ungroup keeps the existing group intact"))
    }

    @Test
    fun `the v0_8_23 entry maps direct Recommendation Settings access`() {
        val currentSection = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")

        assertTrue(currentSection.contains("Recommendation Settings access"))
        assertTrue(currentSection.contains("directly from the main Settings screen"))
    }

    @Test
    fun `the v0_8_23 entry describes product behavior`() {
        val currentSection = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")

        assertTrue(currentSection.contains("The v0.8.23 feature set, with follow-up fixes for updates, reading, and extension recovery"))
        assertFalse(currentSection.contains("release-readiness"))
        assertFalse(currentSection.contains("Release workflow"))
    }

    @Test
    fun `v093 history and release match the linked changes in the app`() {
        val app = sectionBodies().first { it.first == "v0.9.3" }.second
        val history = publicReleaseNotes.substringAfter("## What changed in v0.9.3\n").substringBefore("\n## ")
        val release = File("../docs/kmk/releases/v0.9.3.md").readText().substringBefore("## Download and update")
        val appEntry = Regex("""- \*\*(.+?):\*\* (.+) \[(?:Guide|Commit)]\((https://[^)]+)\)""")
        val webEntry = Regex("""- \*\*\[(.+?)]\((https://[^)]+)\)\.\*\* (.+)""")

        fun entries(text: String, pattern: Regex): List<Triple<String, String, String>> =
            text.lineSequence().map { it.trim() }.filter { it.startsWith("- ") }.map { line ->
                val match = requireNotNull(pattern.matchEntire(line)) { "Unlinked changelog entry $line" }
                val (title, first, second) = match.destructured
                if (pattern == appEntry) Triple(title, second, first) else Triple(title, first, second)
            }.toList()

        val expected = entries(app, appEntry)
        val topics = expected.map { it.first }
        assertEquals(topics.distinct(), topics)
        assertEquals(
            setOf(
                "Manga groups", "External tracking", "Batch linking", "Source ratings", "Storage cleanup",
                "Best Version", "Track locally", "Group sharing", "Finding manga", "Focus", "Ratings",
                "Source checks", "Refresh suggestions", "Download queue", "For You", "Automatic grouping",
                "Shared lists", "Source retries", "Downloaded chapters", "Reading history", "Settings and backups",
                "Global Search", "Source filters", "Extension errors", "Long release notes",
            ),
            topics.toSet(),
        )
        assertEquals(expected, entries(history, webEntry))
        assertEquals(expected, entries(release, webEntry))
        for (notes in listOf(app, history, release)) {
            assertTrue("/compare/v0.9.2...v0.9.3)" in notes)
            assertTrue("/visual-guide/README.md#komikku-fc-v093)" in notes)
        }
    }

    @Test
    fun `cleanup guidance distinguishes current confirmation from immediate deletion in v093`() {
        val guide = File("../docs/kmk/feature-guides/downloads.md").readText()
        val draft = File("../docs/kmk/releases/v0.9.3.md").readText()
        val original = sectionBodies().first { it.first == "v0.9.3" }.second
        for (text in listOf(original, draft, guide)) {
            assertTrue("Data and storage > Storage cleanup" in text)
            assertTrue("Delete downloads outside library" in text)
        }
        val cleanup = guide.substringAfter("**Delete downloads outside library**").substringBefore("\n## ")
        assertTrue("Check the count and confirm before cleanup starts" in cleanup)
        assertFalse("starts immediately" in cleanup)
        for (text in listOf(original, draft)) {
            assertTrue("starts immediately" in text)
            assertTrue("how many" in text)
        }
        for (text in listOf(sectionBodies().first { it.first == "v0.9.3" }.second, draft, publicReleaseNotes)) {
            assertTrue("your selection stays ready to retry" in text || "retry without selecting" in text)
        }
    }

    @Test
    fun `v093 notes explain when automatic linking runs and how to opt out`() {
        val summary = publicReleaseNotes.substringAfter("## What changed in v0.9.3\n").substringBefore("\n## ")
        val draft = File("../docs/kmk/releases/v0.9.3.md").readText()
        val surfaces = listOf(sectionBodies().first { it.first == "v0.9.3" }.second, summary, draft)
        val expected = listOf(
            "on by default",
            "start tracking a title locally",
            "For You saves a new version to a group you track",
            "unique matches",
            "supported trackers you’re signed in to",
            "skips uncertain matches",
            "link manually",
            "Settings > Tracking > Link external trackers automatically",
        )
        for (notes in surfaces) {
            for (phrase in expected) {
                assertTrue(phrase in notes, "Missing automatic linking guidance: $phrase")
            }
        }
    }

    @Test
    fun `v097 notes say the same in the app, the release page and the public changelog, and their guide links exist`() {
        val file = File("../docs/kmk/releases/v0.9.7.md").readText()
        val app = sectionBodies().first { it.first == "v0.9.7" }.second
        val changelog = publicReleaseNotes.substringAfter("## What changed in v0.9.7").substringBefore("\n## ")
        val bullets = file.lines().filter { it.startsWith("- ") }
        val publicByLabel = bullets.associateBy { it.substringAfter("- **[").substringBefore("](") }
        val requiredDetails = mapOf(
            "Reading from Best Version" to "**Read**",
            "Background data" to "queued chapter checks wait",
            "Source loading" to "no longer gets stuck",
            "Sensitive settings" to "leave out Discord sign-in details",
            "Tracked manga sync" to "choose which changes to keep",
            "Saved For You pages" to "without replacing its recommendations",
            "Select manga for a group" to "**Select all**",
            "Title sorting" to "*The Example* appears under E",
            "Sync with your trackers" to "retry just the part that failed",
            "Earlier tracking values" to "restore a detail Komikku FC replaced",
            "Skip this version" to "stop reminders for it",
            "Keep your place in the reader" to "while the next chapter is loading",
            "Save mobile data" to "at most two pages on a metered connection",
            "Sync across devices" to "Turn off sync on older devices until every device is updated to v0.9.7.",
        )
        for ((label, detail) in requiredDetails) {
            assertTrue(publicByLabel[label]?.contains(detail) == true, "Missing v0.9.7 coverage for $label: $detail")
        }
        assertEquals(bullets, changelog.lines().filter { it.startsWith("- ") })
        val expectedAppBullets = bullets.map { bullet ->
            val label = bullet.substringAfter("- **[").substringBefore("](")
            val url = bullet.substringAfter("](").substringBefore(")")
            val detail = bullet.substringAfter(").** ")
            "- **$label:** $detail [Guide]($url)"
        }
        val appBullets = app.lineSequence().map { it.trim() }.filter { it.startsWith("- ") }.toList()
        assertEquals(expectedAppBullets.sorted(), appBullets.sorted())
        assertTrue(publicByLabel.getValue("Sync across devices").contains("WebDAV and SyncYomi can bring back a removed page bookmark or re-hide a chapter you unhid."))
        for (bullet in bullets) {
            val url = bullet.substringAfter("](").substringBefore(")")
            val guide = File("../docs/kmk/feature-guides/" + url.substringAfter("feature-guides/").substringBefore("#"))
            val anchors = guide.readLines().filter { it.startsWith("#") }
                .map { it.trimStart('#').trim().lowercase().replace(Regex("[^a-z0-9 -]"), "").replace(' ', '-') }
            if ('#' in url) assertTrue(url.substringAfter("#") in anchors, "No such guide section: $url")
        }
        for (fork in listOf("https://github.com/xkana-shii/komikku", "https://github.com/PineappleTwilight/hyoukan")) assertTrue(fork in file)
    }

    @Test
    fun `v096 fix1 release keeps the guide links and change descriptions in sync`() {
        val file = File("../docs/kmk/releases/v0.9.6-fix1.md").readText()
        val app = sectionBodies().first { it.first == "v0.9.6-fix1" }.second
        val history = publicReleaseNotes.substringAfter("## What changed in v0.9.6-fix1\n").substringBefore("\n## ")
        val bullets = file.lines().filter { it.startsWith("- ") }
        assertEquals(22, bullets.size)
        assertEquals(bullets, history.lines().filter { it.startsWith("- ") })
        for (bullet in bullets) {
            assertTrue(bullet.substringAfter("](").substringBefore(")") in app)
            assertTrue(bullet.substringAfter(").** ") in app)
        }
    }

    @Test
    fun `v096 changelogs cover the same changes and guide links`() {
        val body = File("../docs/kmk/releases/v0.9.6.md").readText()
        val history = publicReleaseNotes.substringAfter("## What changed in v0.9.6\n").substringBefore("\n## ")
        val app = sectionBodies().first { it.first == "v0.9.6" }.second
        val bullets = body.lines().filter { it.startsWith("- ") }
        assertEquals("# Komikku FC v0.9.6", body.lineSequence().first())
        for (label in listOf("Automatic retry", "Group details", "Tracking edits", "MangaBaka and Comick", "Google Drive")) {
            assertTrue(bullets.any { it.startsWith("- **[$label](") }, "Missing v0.9.6 entry for $label")
            assertTrue("**$label:**" in app)
        }
        assertTrue("Clearing a field only clears it locally" in body)
        assertTrue("asks MangaBaka to end the session" in app)
        val guide = File("../docs/kmk/feature-guides/local-tracking.md").readText()
        assertTrue("asks MangaBaka to end the session" in guide)
        assertTrue("### Sign in to MangaBaka or Comick" in guide)
        assertTrue(bullets.isNotEmpty())
        assertEquals(bullets, history.lines().filter { it.startsWith("- ") })
        for (bullet in bullets) {
            val url = bullet.substringAfter("](").substringBefore(")")
            val description = bullet.substringAfter(").** ")
            assertTrue(url in app && description in app, "Missing v0.9.6 changelog entry: $bullet")
        }
        assertTrue("Komikku-KMK-v0.9.6.apk" in body)
        assertTrue("/compare/v0.9.5...v0.9.6)" in app)
    }

    @Test
    fun `v095 changelogs cover the same changes and guide links`() {
        val body = File("../docs/kmk/releases/v0.9.5.md").readText()
        val history = publicReleaseNotes.substringAfter("## What changed in v0.9.5").substringBefore("\n## ")
        val app = sectionBodies().first { it.first == "v0.9.5" }.second
        val bullets = body.lines().filter { it.startsWith("- ") }
        assertTrue(bullets.isNotEmpty())
        assertEquals(bullets, history.lines().filter { it.startsWith("- ") })
        for (bullet in bullets) {
            val url = bullet.substringAfter("](").substringBefore(")")
            val description = bullet.substringAfter(").** ")
            assertTrue(url in app && description in app, "Missing v0.9.5 changelog entry: $bullet")
        }
    }

    @Test
    fun `v094 changelogs cover the same changes and guide links`() {
        val body = File("../docs/kmk/releases/v0.9.4.md").readText()
        val history = publicReleaseNotes.substringAfter("## What changed in v0.9.4").substringBefore("\n## ")
        val app = sectionBodies().first { it.first == "v0.9.4" }.second
        val bullets = body.lines().filter { it.startsWith("- ") }
        assertTrue(bullets.isNotEmpty())
        assertEquals(bullets, history.lines().filter { it.startsWith("- ") })
        for (bullet in bullets) {
            val url = bullet.substringAfter("](").substringBefore(")")
            val description = bullet.substringAfter(").** ")
            assertTrue(url in app && description in app, "Missing v0.9.4 changelog entry: $bullet")
        }
    }

    @Test
    fun `fix2 changelogs have the same two changes and guides`() {
        val body = File("../docs/kmk/releases/v0.9.3-fix2.md").readText()
        val history = publicReleaseNotes.substringAfter("## What changed in v0.9.3-fix2").substringBefore("\n## ")
        val app = sectionBodies().first { it.first == "v0.9.3-fix2" }.second
        val bullets = body.lines().filter { it.startsWith("- ") }
        assertEquals("# Komikku FC v0.9.3-fix2", body.lineSequence().first())
        assertEquals(2, bullets.size)
        assertEquals(bullets, history.lines().filter { it.startsWith("- ") })
        for (bullet in bullets) {
            val url = bullet.substringAfter("](").substringBefore(")")
            assertTrue("/blob/master/docs/kmk/feature-guides/" in url)
            assertTrue(url in app && bullet.substringAfter(").** ") in app)
        }
        assertTrue("Komikku-KMK-v0.9.3-fix2.apk" in body)
        assertTrue("/compare/v0.9.3-fix1...v0.9.3-fix2)" in app)
    }

    @Test
    fun `release notes identify the latest stable patch`() {
        val status = publicReleaseNotes.substringAfter("## Release status").substringBefore("## App Updates")
        assertTrue(status.contains("[Download the latest stable release](https://github.com/FancyCorey/komikku-fc/releases/latest)"))
        // The status names the current and previous releases and points to the Releases page for older ones.
        assertTrue("[v0.9.6](releases/v0.9.6.md)" in status)
        assertTrue("[v0.9.5](releases/v0.9.5.md)" in status)
        assertTrue("[earlier releases](https://github.com/FancyCorey/komikku-fc/releases)" in status)
        val patch = File("../docs/kmk/releases/v0.9.3-fix1.md").readText()
        assertEquals("# Komikku FC v0.9.3-fix1", patch.lineSequence().first())
        assertTrue("Komikku-KMK-v0.9.3-fix1.apk" in patch)
        val history = publicReleaseNotes.substringAfter("## What changed in v0.9.3-fix1").substringBefore("\n## ")
        val app = sectionBodies().first { it.first == "v0.9.3-fix1" }.second
        for (text in listOf(app, history, patch)) {
            for (phrase in listOf("12 seconds", "verified tracker entry", "alternative titles from MyAnimeList", "screenshot", "Link external trackers automatically")) {
                assertTrue(phrase in text, "Patch notes missing $phrase")
            }
            assertTrue("/compare/v0.9.3...v0.9.3-fix1)" in text)
        }
        val bullets = history.lines().filter { it.startsWith("- ") }
        assertEquals(3, bullets.size)
        assertEquals(bullets, patch.lines().filter { it.startsWith("- ") })
        for (bullet in bullets) {
            val url = bullet.substringAfter("](").substringBefore(")")
            assertTrue("/blob/master/docs/kmk/feature-guides/" in url)
            assertTrue(url in app && bullet.substringAfter(").** ") in app)
        }
        val candidate = File("../docs/kmk/releases/v0.9.3.md").readText()
        assertEquals("# Komikku FC v0.9.3", candidate.lineSequence().first())
        assertTrue("Komikku-KMK-v0.9.3.apk" in candidate)
        assertTrue("/blob/master/docs/kmk/feature-guides/" in candidate)
        assertFalse("v0.9.2-fix1" in candidate)
        val previousRelease = File("../docs/kmk/releases/v0.9.1-fix1.md").readText()
        assertTrue(previousRelease.contains("Google Drive sync requires Google Play services"))
        assertTrue(sectionBodies().first { it.first == "v0.9.1" }.second.contains("**Google Drive sign-in:**"))
        assertTrue(publicReleaseNotes.contains("### Known limitations in v0.8.25"))
        val currentRelease = publicReleaseNotes.substringAfter("## What changed in v0.9.0").substringBefore("## What changed in v0.8.25")
        assertFalse(currentRelease.contains("earlier development build"))
        assertFalse(currentRelease.contains("stopped before Merge"))
        assertFalse(currentRelease.contains("Tablet checks"))
        assertTrue(currentRelease.contains("restores group membership for the whole selection"))
        assertTrue(sectionBodies().first { it.first == "v0.9.0" }.second.contains("Undo restores group membership for the whole selection"))
    }

    @Test
    fun `the v0_8_23 entry describes OCR and updater behavior in reader-facing language`() {
        val currentSection = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")

        assertTrue(currentSection.contains("search text in downloaded pages"))
        assertTrue(currentSection.contains("follow indexing progress"))
        assertTrue(currentSection.contains("resume interrupted app updates and extension operations"))
        assertTrue(currentSection.contains("clean up incomplete downloads or installs"))
        assertFalse(currentSection.contains("bounded work"))
        assertFalse(currentSection.contains("stale temporary files or worker state"))
        assertFalse(currentSection.contains("Cross-feature evidence"))
    }

    @Test
    fun `the v0_8_23 in-app extension recovery note uses reader-facing language`() {
        val currentSection = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")

        assertTrue(currentSection.contains("the app restores the previous version before retrying"))
        assertTrue(currentSection.contains("Fix one — extension recovery"))
        assertTrue(currentSection.contains("a second recovery attempt no longer interrupts an installation already in progress"))
        assertTrue(currentSection.contains("Cleanup problems with one extension do not block others"))
        assertTrue(currentSection.contains("files the app cannot identify are left untouched"))
        assertFalse(currentSection.contains("owned rollback files"))
        assertFalse(currentSection.contains("Unknown backup files"))
    }

    @Test
    fun `the public release notes describe OCR and extension recovery in user terms`() {
        assertTrue(publicReleaseNotes.contains("indexed pages can be removed by manga or chapter"))
        assertTrue(publicReleaseNotes.contains("the app restores the previous version before retrying"))
        assertTrue(publicReleaseNotes.contains("Prevent a second extension-recovery attempt from interrupting an install already in progress"))
        assertTrue(publicReleaseNotes.contains("files the app cannot identify are left untouched"))
        assertFalse(publicReleaseNotes.contains("scoped cleanup"))
        assertFalse(publicReleaseNotes.contains("owned rollback files"))
        assertFalse(publicReleaseNotes.contains("unknown backup files"))
    }

    @Test
    fun `the current release separates v0_8_23 additions from fix-one corrections`() {
        val currentSection = sectionBodies().first { it.first == "v0.8.23.1" }.second
        val addedSection = currentSection.substringAfter("##### New").substringBefore("##### Improved")
        val fixSection = currentSection.substringAfter("##### Fixed").substringBefore("## KMK-Recs v0.8.22")

        assertTrue(addedSection.contains("OCR search"))
        assertTrue(addedSection.contains("Updater recovery"))
        assertTrue(fixSection.contains("Fix one — app-update retry"))
        assertTrue(fixSection.contains("Fix one — alternate-source retry"))
        assertTrue(fixSection.contains("Fix one — reading timer"))
        assertTrue(fixSection.contains("Fix one — extension recovery"))
        assertFalse(currentSection.contains("v0.8.23-fix1"))
        assertTrue(publicReleaseNotes.contains("### Added in v0.8.23"))
        assertTrue(publicReleaseNotes.contains("### Fix one updates in v0.8.23.1"))
    }

    @Test
    fun `the v0_8_23 entry documents safe external tracker registration`() {
        val currentSection = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")

        assertTrue(currentSection.contains("External tracking"))
        assertTrue(currentSection.contains("prevent repeated add requests"))
        assertTrue(currentSection.contains("keep a saved link when follow-up synchronization fails"))
        assertTrue(currentSection.contains("warns you to check the tracker before trying again"))
        assertTrue(publicReleaseNotes.contains("prevents repeated submissions while linking"))
        assertTrue(publicReleaseNotes.contains("reports the partial result and keeps the link"))
        assertTrue(publicReleaseNotes.contains("warns you to check the tracker before trying again"))
    }

    @Test
    fun `the v0_8_23 entry documents reader-specific error messages`() {
        val currentSection = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")

        assertTrue(currentSection.contains("Reader errors"))
        assertTrue(currentSection.contains("reader-specific messages for network, file, and extension failures"))
        assertTrue(currentSection.contains("page-load message for other reader errors"))
        assertTrue(publicReleaseNotes.contains("Reader errors show reader-specific messages for network, file, and extension failures"))
        assertTrue(publicReleaseNotes.contains("page-load message for other reader errors"))
    }

    @Test
    fun `the v0_8_23 entry documents the Local Tracking settings shortcut before tracking exists`() {
        val currentInAppSection = KmkRecsReleaseNotes.MARKDOWN
            .substringAfter("## KMK-Recs v0.8.23.1")
            .substringBefore("## KMK-Recs v0.8.22")
        val currentPublicSection = publicReleaseNotes
            .substringAfter("## Komikku FC feature overview", missingDelimiterValue = "")
            .substringBefore("## Guides")

        assertTrue(currentInAppSection.contains("Local Tracking row has a shortcut to Tracking settings before local tracking exists"))
        assertTrue(currentInAppSection.contains("available width without an unrelated settings category pane"))
        assertTrue(currentPublicSection.contains("Local Tracking row has a shortcut to Tracking settings before local tracking exists"))
        assertTrue(currentPublicSection.contains("available width without an unrelated settings category pane"))
    }

    @Test
    fun `the v0_8_22 entry documents automatic local tracking status`() {
        val currentSection = sectionBodies().first { it.first == "v0.8.22" }.second
        assertTrue(currentSection.contains("Automatic local status"))
        assertTrue(currentSection.contains("Plan to read"))
        assertTrue(currentSection.contains("On hold and Dropped remain manual"))
        assertTrue(currentSection.contains("Local progress correction"))
        assertTrue(currentSection.contains("Confirmed local versions"))
        assertTrue(currentSection.contains("Progress from connected trackers"))
        assertTrue(currentSection.contains("Tracker refresh"))
        assertTrue(currentSection.contains("Different chapter numbering"))
        assertTrue(currentSection.contains("Alternate-source boundary"))
        assertTrue(currentSection.contains("selection-mode search long-presses"))
        assertTrue(currentSection.contains("Alternate-source library choice"))
        assertTrue(currentSection.contains("Tracking navigation"))
        assertTrue(currentSection.contains("Tracking settings layout"))
        assertTrue(currentSection.contains("off by default"))
        assertTrue(currentSection.contains("Always, Ask, or Never"))
    }

    @Test
    fun `the v0_8_22 entry documents clearer settings wording`() {
        val currentSection = sectionBodies().first { it.first == "v0.8.22" }.second
        assertTrue(currentSection.contains("Clearer settings"))
        assertTrue(currentSection.contains("everyday language"))
    }

    @Test
    fun `recommendation settings use user goals instead of implementation jargon`() {
        val expectedPlainLabels = listOf(
            "Hide manga you already know",
            "Detail pages per source",
            "Search more pages",
            "Results from extra pages",
            "Results per source in group recommendations",
            "Review same-manga matches",
        )
        expectedPlainLabels.forEach { label ->
            assertTrue(recommendationStrings.contains(">$label<"), "missing plain-language label: $label")
        }

        val removedJargon = listOf(
            "Enrichment cap (per source)",
            "Discovery effort",
            "Additional candidate budget",
            "Initial results per extension",
            "Propagate ratings to confirmed tracked versions",
            "Infer local tracking status",
        )
        removedJargon.forEach { label ->
            assertFalse(recommendationStrings.contains(">$label<"), "technical label still exposed: $label")
        }
    }

    @Test
    fun `the v0_8_22 entry documents the completion rating correction`() {
        val currentSection = sectionBodies().first { it.first == "v0.8.22" }.second
        assertTrue(currentSection.contains("Completion rating flow"))
        assertTrue(currentSection.contains("rereads"))
        assertTrue(currentSection.contains("For You chapter minimum"))
        assertTrue(currentSection.contains("Alternate-version selection"))
        assertTrue(currentSection.contains("Tracking preference boundaries"))
        assertTrue(currentSection.contains("rated manga can still start its own local tracking"))
        assertTrue(currentSection.contains("Restored progress"))
        assertTrue(currentSection.contains("Local source identity"))
        assertTrue(currentSection.contains("Chapter-number matching control"))
        assertTrue(currentSection.contains("Automatic primary version"))
    }

    @Test
    fun `the public v0_8_22 summary retains the current user-facing change families`() {
        val expectedPhrases = listOf(
            "Automatic local status",
            "primary version",
            "linked-version local tracking",
            "scrollable chapter picker",
            "Gapped and fractional sequences",
            "Restoring Local Tracking",
            "Completion rating",
            "Alternate-source reading",
            "built-in Local source",
        )
        expectedPhrases.forEach { phrase ->
            assertTrue(publicReleaseNotes.contains(phrase, ignoreCase = true), "missing public release-note coverage: $phrase")
        }
        assertTrue(publicReleaseNotes.contains("Komikku FC is an independent fork"))
        assertFalse(publicReleaseNotes.contains("Komikku KMK is an independent fork"))
    }

    @Test
    fun `the v0_8_21-fix2 entry does not restate v0_8_21's accepted-scope list`() {
        // A -fix release documents only what changed in that patch, not the whole parent
        // version's scope -- avoids stale duplication as later fixes are added.
        val fixSection = sectionBodies().first { it.first == "v0.8.21-fix2" }.second
        assertFalse(fixSection.contains("remains a separately contracted feature"))
    }
    // KMK <--
}
// KMK <--
