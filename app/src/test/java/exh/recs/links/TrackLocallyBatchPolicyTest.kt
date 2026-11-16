package exh.recs.links

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga

class TrackLocallyBatchPolicyTest {
    private fun choice(id: String, rejected: Boolean = false) = GroupChoice(id, id, listOf(id), 2, null, null, rejected)

    private fun row(target: TrackLocallyTarget, result: TrackLocallyResult? = null, matching: Boolean = false) =
        TrackLocallyRow(Manga.create(), "Source", matching = matching, target = target, result = result)

    @Test
    fun `each row defaults to its one group, a choice when several share the name, otherwise on its own`() {
        val one = choice("g1")
        assertEquals(TrackLocallyTarget.Group(one), TrackLocallyBatchPolicy.defaultTarget(GroupMatches(listOf(one), emptyList(), listOf(one), "g1")))
        val two = listOf(choice("g1"), choice("g2"))
        assertEquals(TrackLocallyTarget.ChooseGroup, TrackLocallyBatchPolicy.defaultTarget(GroupMatches(two, emptyList(), two, null)))
        val close = listOf(choice("g1"))
        assertEquals(TrackLocallyTarget.OnItsOwn, TrackLocallyBatchPolicy.defaultTarget(GroupMatches(emptyList(), close, close, null)))
        assertEquals(TrackLocallyTarget.OnItsOwn, TrackLocallyBatchPolicy.defaultTarget(null))
        // one usable group beside a rejected one is still not chosen for the user
        val mixed = listOf(choice("g1"), choice("g2", rejected = true))
        assertEquals(TrackLocallyTarget.OnItsOwn, TrackLocallyBatchPolicy.defaultTarget(GroupMatches(mixed, emptyList(), mixed, null)))
    }

    @Test
    fun `Track all runs rows that are ready or waiting, never finished or still matching rows`() {
        assertTrue(TrackLocallyBatchPolicy.runnable(row(TrackLocallyTarget.OnItsOwn)))
        assertTrue(TrackLocallyBatchPolicy.runnable(row(TrackLocallyTarget.ChooseGroup, TrackLocallyResult.NEEDS_GROUP)))
        assertTrue(TrackLocallyBatchPolicy.runnable(row(TrackLocallyTarget.OnItsOwn, TrackLocallyResult.FAILED)))
        assertFalse(TrackLocallyBatchPolicy.runnable(row(TrackLocallyTarget.OnItsOwn, TrackLocallyResult.TRACKED)))
        assertFalse(TrackLocallyBatchPolicy.runnable(row(TrackLocallyTarget.Group(choice("g1")), TrackLocallyResult.ADDED)))
        assertFalse(TrackLocallyBatchPolicy.runnable(row(TrackLocallyTarget.OnItsOwn, matching = true)))
    }

    @Test
    fun `Track all is offered only while a row would be added or tracked`() {
        assertTrue(TrackLocallyBatchPolicy.canTrack(listOf(row(TrackLocallyTarget.OnItsOwn))))
        assertFalse(TrackLocallyBatchPolicy.canTrack(listOf(row(TrackLocallyTarget.OnItsOwn, TrackLocallyResult.TRACKED))))
        assertFalse(TrackLocallyBatchPolicy.canTrack(listOf(row(TrackLocallyTarget.Skip), row(TrackLocallyTarget.ChooseGroup))))
        assertFalse(TrackLocallyBatchPolicy.canTrack(listOf(row(TrackLocallyTarget.OnItsOwn, matching = true))))
    }

    @Test
    fun `leaving asks only while something is set up and nothing has run`() {
        val pending = listOf(row(TrackLocallyTarget.OnItsOwn))
        assertTrue(TrackLocallyBatchPolicy.shouldConfirmLeave(pending, ranOnce = false))
        assertFalse(TrackLocallyBatchPolicy.shouldConfirmLeave(pending, ranOnce = true))
        assertFalse(TrackLocallyBatchPolicy.shouldConfirmLeave(listOf(row(TrackLocallyTarget.Skip)), ranOnce = false))
        assertFalse(TrackLocallyBatchPolicy.shouldConfirmLeave(listOf(row(TrackLocallyTarget.OnItsOwn, TrackLocallyResult.TRACKED)), ranOnce = false))
    }
}
