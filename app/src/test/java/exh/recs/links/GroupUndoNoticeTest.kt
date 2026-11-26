package exh.recs.links

import exh.util.GroupUndoResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupUndoNoticeTest {

    @Test
    fun `missing follow-up preserves known restoration and stops offering recovery`() {
        val pending = GroupUndoResult.MEMBERSHIP_RESTORED.toGroupUndoNotice(wasRecovery = false)
        val unavailable = GroupUndoResult.FAILED.toGroupUndoNotice(wasRecovery = pending == GroupUndoNotice.PENDING)

        assertEquals(GroupUndoNotice.RECOVERY_UNAVAILABLE, unavailable)
        assertTrue(unavailable.membershipRestored)
    }

    @Test
    fun `failed initial undo does not claim grouping was restored`() {
        val failed = GroupUndoResult.FAILED.toGroupUndoNotice(wasRecovery = false)

        assertEquals(GroupUndoNotice.FAILED, failed)
        assertFalse(failed.membershipRestored)
    }

    @Test
    fun `a recovery retry retains the distinct pending success and conflict results`() {
        assertEquals(GroupUndoNotice.PENDING, GroupUndoResult.MEMBERSHIP_RESTORED.toGroupUndoNotice(wasRecovery = true))
        assertEquals(GroupUndoNotice.RESTORED, GroupUndoResult.RESTORED.toGroupUndoNotice(wasRecovery = true))
        assertEquals(GroupUndoNotice.RECOVERY_CONFLICT, GroupUndoResult.RECOVERY_CONFLICT.toGroupUndoNotice(wasRecovery = true))
        assertEquals(GroupUndoNotice.CONFLICT, GroupUndoResult.CONFLICT.toGroupUndoNotice(wasRecovery = false))
    }
}
