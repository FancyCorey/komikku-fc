package eu.kanade.tachiyomi.ui.manga.track

import org.junit.Assert.assertEquals
import org.junit.Test
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation

class LocalTrackingTitleTest {

    private val alpha = source(10L, "/a", "Fixture Pair A")
    private val beta = source(20L, "/b", "Fixture Pair B")

    @Test
    fun afterSplitTheSoleExactSourceIdentifiesTheEditorAndKeepsTheWorkTitleForDetails() {
        assertEquals(
            LocalTrackingTitle(
                title = alpha.title,
                sourceName = "Alpha",
                alternateWorkTitle = beta.title,
            ),
            localTrackingTitle(beta.title, alpha.title, alpha.source, alpha.url, listOf(alpha)) { "Alpha" },
        )
    }

    @Test
    fun sharedWorkKeepsItsIntentionalTitleAndDisclosesBothVersions() {
        val workTitle = "My work title"
        assertEquals(
            LocalTrackingTitle(workTitle, sharedVersions = 2),
            localTrackingTitle(workTitle, alpha.title, alpha.source, alpha.url, listOf(alpha, beta)) {
                error("Shared scope does not use a single source name")
            },
        )
    }

    @Test
    fun matchingTitleAndNonExactLookupDoNotAddAnAlternateTitle() {
        assertEquals(
            LocalTrackingTitle(alpha.title),
            localTrackingTitle(alpha.title, alpha.title, alpha.source, alpha.url, listOf(alpha)) {
                error("Matching titles do not need a second label")
            },
        )
        assertEquals(
            LocalTrackingTitle(beta.title),
            localTrackingTitle(beta.title, alpha.title, alpha.source, "/other", listOf(alpha)) {
                error("A different URL must not be presented as the current manga")
            },
        )
    }

    @Test
    fun suggestedAttachmentsDoNotCountOrSupplyTheSoleSourceLabel() {
        val suggested = beta.copy(confirmation = LocalTrackedWorkSourceConfirmation.SUGGESTED)
        val sources = listOf(alpha, suggested)
        assertEquals(
            LocalTrackingTitle(alpha.title, sourceName = "Alpha", alternateWorkTitle = beta.title),
            localTrackingTitle(beta.title, alpha.title, alpha.source, alpha.url, sources) { "Alpha" },
        )
        assertEquals(
            LocalTrackingTitle(alpha.title),
            localTrackingTitle(alpha.title, beta.title, beta.source, beta.url, sources) {
                error("The current manga is only suggested")
            },
        )
        assertEquals(emptyList<LocalTrackedWorkSource>(), listOf(suggested).confirmedTrackingSources())
    }

    @Test
    fun sameUrlFromAnotherSourceCountsSeparatelyAndIsNotAnExactAttachment() {
        val otherSource = beta.copy(url = alpha.url)
        assertEquals(
            LocalTrackingTitle(beta.title, sharedVersions = 2),
            localTrackingTitle(beta.title, alpha.title, alpha.source, alpha.url, listOf(alpha, otherSource)) {
                error("Both confirmed attachments count without loading manga")
            },
        )
        assertEquals(
            LocalTrackingTitle(beta.title),
            localTrackingTitle(beta.title, alpha.title, alpha.source, alpha.url, listOf(otherSource)) {
                error("A matching URL from a different source is not the current manga")
            },
        )
    }

    private fun source(id: Long, url: String, title: String) = LocalTrackedWorkSource(
        workId = "work",
        source = id,
        url = url,
        title = title,
        confidence = 100,
        confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
        createdAt = 1L,
        updatedAt = 1L,
    )
}
