package exh.recs.links

import eu.kanade.domain.source.service.SourcePreferences
import exh.util.GroupUndoOutcome
import exh.util.GroupUndoResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

// KMK v0.9.0: on the bulk tracking page a manga already in a group can move to another group or leave it, with Undo
class TrackLocallyBatchRegroupTest {

    private fun group(id: String, label: String) = GroupChoice(id, label, listOf(label), 2, null, null, false)

    private val wrong = group("wrong", "Wrong group")
    private val right = group("right", "Right group")

    private inner class Fixture(tracked: Boolean) {
        val manga = Manga.create().copy(id = 1, source = 50, url = "/nano", ogTitle = "Nano Machine")
        val session = mockk<GroupMatchFinder.Session>()
        val writes = mockk<LinkGroupMembershipWrites>()
        val model: TrackLocallyBatchScreenModel
        var inGroup: GroupChoice? = wrong

        init {
            val getManga = mockk<GetManga>()
            coEvery { getManga.await(manga.id) } returns manga
            val preferences = mockk<SourcePreferences>()
            every { preferences.automaticLocalTrackingStatusInferenceEnabled().get() } returns true
            every { session.groupOf(any()) } answers { inGroup }
            coEvery { session.find(any()) } returns GroupMatches(emptyList(), emptyList(), emptyList(), null)
            coEvery { session.findForMove(any()) } returns GroupMatches(listOf(right), emptyList(), listOf(right), right.groupId)
            val finder = mockk<GroupMatchFinder>()
            coEvery { finder.session() } returns session
            val tracker = mockk<LocalTrackerRepository>()
            coEvery { tracker.getWorkIdBySourceUrl(any(), any()) } returns if (tracked) "work" else null
            model = TrackLocallyBatchScreenModel(
                listOf(manga.id),
                getManga,
                mockk(relaxed = true),
                tracker,
                preferences,
                finder = lazy { finder },
                joinAction = lazy { mockk() },
                startLocalTracking = lazy { mockk() },
                groupWrites = lazy { writes },
            )
        }
    }

    @Test
    fun `a tracked manga in a group can be moved, and the picker starts with nothing chosen`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val f = Fixture(tracked = true)
            val row = f.model.state.value.rows.single()
            assertEquals(TrackLocallyResult.TRACKED, row.result)
            assertFalse(TrackLocallyBatchPolicy.editable(row, running = false))
            assertTrue(TrackLocallyBatchPolicy.canRegroup(row, busy = false))

            f.model.prepareMove(f.manga.id)
            val request = f.model.state.value.moving!!
            assertEquals(listOf("right"), request.matches.all.map { it.groupId })
            assertNull(request.matches.preselected)

            coEvery { f.writes.moveMember(50, "/nano", "right") } answers {
                f.inGroup = right
                LinkGroupMutationResult(true, "entry-1", "right")
            }
            f.model.moveTo(f.manga.id, right)

            val state = f.model.state.value
            assertNull(state.moving)
            assertFalse(state.running)
            assertEquals(TrackLocallyBatchScreenModel.GroupEditKind.MOVED, state.groupEdit?.kind)
            assertEquals("Right group", state.groupEdit?.groupLabel)
            assertEquals("entry-1", state.groupEdit?.undoEntryId)
            assertEquals("right", state.rows.single().existingGroup?.groupId)
            assertEquals(TrackLocallyResult.TRACKED, state.rows.single().result)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `removing keeps the manga tracked on its own and Undo puts it back in its group`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val f = Fixture(tracked = true)
            coEvery { f.writes.ungroupMember(50, "/nano", "wrong") } answers {
                f.inGroup = null
                LinkGroupMutationResult(true, "entry-2")
            }
            f.model.moveTo(f.manga.id, null)

            val removed = f.model.state.value
            assertEquals(TrackLocallyBatchScreenModel.GroupEditKind.REMOVED, removed.groupEdit?.kind)
            assertEquals("Wrong group", removed.groupEdit?.groupLabel)
            assertNull(removed.rows.single().existingGroup)
            assertEquals(TrackLocallyResult.TRACKED, removed.rows.single().result)

            coEvery { f.writes.undo("entry-2") } answers {
                f.inGroup = wrong
                GroupUndoOutcome(GroupUndoResult.RESTORED)
            }
            f.model.undoGroupEdit(removed.groupEdit!!)

            val restored = f.model.state.value
            assertNull(restored.groupEdit)
            assertEquals("wrong", restored.rows.single().existingGroup?.groupId)
            coVerify(exactly = 1) { f.writes.undo("entry-2") }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `an untracked manga can leave its group before it is tracked, and a refused move says why`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val f = Fixture(tracked = false)
            assertTrue(TrackLocallyBatchPolicy.canRegroup(f.model.state.value.rows.single(), busy = false))

            val conflict = LinkGroupConflict(mockk(relaxed = true), "Nano Machine", "Other")
            coEvery { f.writes.moveMember(any(), any(), any()) } returns LinkGroupMutationResult(false, groupId = "right", conflicts = listOf(conflict))
            f.model.moveTo(f.manga.id, right)
            assertEquals(TrackLocallyBatchScreenModel.GroupEditKind.CONFLICT, f.model.state.value.groupEdit?.kind)
            assertNull(f.model.state.value.groupEdit?.undoEntryId)
            assertEquals("wrong", f.model.state.value.rows.single().existingGroup?.groupId)

            coEvery { f.writes.ungroupMember(any(), any(), any()) } answers {
                f.inGroup = null
                LinkGroupMutationResult(true, "entry-3")
            }
            f.model.moveTo(f.manga.id, null)
            val state = f.model.state.value
            assertEquals(TrackLocallyBatchScreenModel.GroupEditKind.REMOVED_UNTRACKED, state.groupEdit?.kind)
            assertEquals(TrackLocallyTarget.OnItsOwn, state.rows.single().target)
            assertTrue(state.canTrack)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `a manga that is not in a group is not offered a move`() {
        val row = TrackLocallyRow(Manga.create().copy(id = 9), "Source", matching = false)
        assertFalse(TrackLocallyBatchPolicy.canRegroup(row, busy = false))
        assertFalse(TrackLocallyBatchPolicy.canRegroup(row.copy(existingGroup = wrong), busy = true))
    }
}
