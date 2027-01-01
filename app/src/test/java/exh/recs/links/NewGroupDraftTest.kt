package exh.recs.links

import eu.kanade.tachiyomi.source.Source
import exh.recs.matching.SameMangaCandidateResult
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus

class NewGroupDraftTest {
    private val first = pick(1)
    private val second = pick(2)
    private val third = pick(3)

    @Test
    fun sourcePickerAddsToExistingDraftAndKeepsPicksOutsideTheLibraryFilter() {
        val draft = NewGroupDraftState(
            step = NewGroupStep.SEARCH,
            picks = listOf(first),
            libraryQuery = "filtered title",
        ).toggle(second).copy(step = NewGroupStep.PICKS)
        assertEquals(listOf(first, second), draft.selection)
        assertEquals("filtered title", draft.libraryQuery)
    }

    @Test
    fun selectAllPicksWhatIsShownWithOrWithoutASearch() {
        exh.recs.TestInjektSupport.ensureCustomMangaInfoBound()
        fun titled(source: Long, title: String) =
            NewGroupPick(Manga.create().copy(id = source, source = source, url = "/manga/$source", ogTitle = title), "Source $source")
        val lantern = titled(4, "Evening Lanterns")
        val color = titled(5, "evening lanterns (Color)")
        val grouped = titled(6, "Evening Lanterns")
        val draft = NewGroupDraftState(
            picks = listOf(first),
            library = listOf(first, second, lantern, color, grouped),
            grouped = mapOf(grouped.key to "existing"),
        )
        assertEquals(listOf(first, second, lantern, color), draft.pickAll().selection)
        assertFalse(draft.copy(library = null).canPickAll)
        val searched = draft.copy(libraryQuery = " evening ")
        assertEquals(listOf(lantern, color), searched.libraryMatches)
        val picked = searched.pickAll()
        assertEquals(listOf(first, lantern, color), picked.selection)
        assertFalse(picked.canPickAll)
        assertFalse(draft.copy(libraryQuery = "nothing like it").canPickAll)
    }

    @Test
    fun reviewRequiresAnExplicitSecondEditionAndFreezesItsSelection() {
        val draft = NewGroupDraftState(step = NewGroupStep.MATCHES, origin = first)
        assertSame(draft, draft.review())
        val review = draft.toggle(second).review()
        assertEquals(NewGroupStep.REVIEW, review.step)
        assertEquals(listOf(first, second), review.copy(matches = listOf(second, third)).selection)
    }

    @Test
    fun aMatchThatJoinedAnotherGroupIsRemovedAndMustBeReviewedAgain() {
        val draft = NewGroupDraftState(
            step = NewGroupStep.MATCHES,
            origin = first,
            matches = listOf(second, third),
        ).review().copy(
            grouped = mapOf(second.key to "existing"),
            membershipChanges = mapOf(second.key to "existing"),
        )
        val edited = draft.editAfterConflict()
        assertEquals(NewGroupStep.MATCHES, edited.step)
        assertEquals(listOf(first, third), edited.selection)
        assertTrue(edited.reviewed.isEmpty())
        assertSame(edited, edited.toggle(second))
    }

    @Test
    fun anOriginThatJoinedAnotherGroupReturnsUnaffectedVersionsToThePicker() {
        val draft = NewGroupDraftState(
            step = NewGroupStep.MATCHES,
            origin = first,
            matches = listOf(second),
        ).review().copy(membershipChanges = mapOf(first.key to "existing"))
        val edited = draft.editAfterConflict()
        assertEquals(NewGroupStep.PICKS, edited.step)
        assertEquals(listOf(second), edited.picks)
        assertEquals(null, edited.origin)
        assertTrue(edited.reviewed.isEmpty())
    }

    @Test
    fun trackingPlanDistinguishesSharedProgressFromExplicitStartsAndExclusions() {
        val reading = LocalTrackedWorkStatus.READING
        val plan = NewGroupTrackingPlan(
            sharingEnabled = true,
            editions = mapOf(
                first.key to NewGroupTrackingEdition("tracked", reading, false),
                second.key to NewGroupTrackingEdition(null, null, false),
                third.key to NewGroupTrackingEdition(null, null, true),
            ),
        )

        assertEquals(reading, plan.inherits(second.key))
        assertTrue(plan.startable.isEmpty())
        assertEquals(setOf(second.key), plan.copy(sharingEnabled = false).startable)
        assertFalse(third.key in plan.copy(sharingEnabled = false).startable)
    }

    @Test
    fun retryReplacesOnlyTheFailedRowInPlaceAndPreservesPicks() {
        fun source(number: Long) = mockk<Source> { every { id } returns number }
        val successful = NewGroupSourceRow(source(1), SameMangaCandidateResult.Success(listOf(first.manga)))
        val failed = NewGroupSourceRow(source(2), SameMangaCandidateResult.Error(IllegalStateException()))
        val last = NewGroupSourceRow(source(3), SameMangaCandidateResult.Success(listOf(third.manga)))
        val draft = NewGroupDraftState(step = NewGroupStep.SEARCH, picks = listOf(first, third))
            .withSourceResult(false, successful)
            .withSourceResult(false, failed)
            .withSourceResult(false, last)
        val retried = failed.copy(result = SameMangaCandidateResult.Success(listOf(second.manga)))

        val result = draft.withSourceResult(false, failed.copy(result = SameMangaCandidateResult.Loading))
            .withSourceResult(false, retried)

        assertEquals(listOf(successful, retried, last), result.searchRows)
        assertEquals(listOf(first, third), result.picks)
    }

    private fun pick(source: Long) = NewGroupPick(
        Manga.create().copy(id = source, source = source, url = "/manga/$source", ogTitle = "Title"),
        "Source $source",
    )
}
