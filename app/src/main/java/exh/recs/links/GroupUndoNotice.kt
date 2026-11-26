package exh.recs.links

import exh.util.GroupUndoResult

internal enum class GroupUndoNotice {
    RESTORED,
    CONFLICT,
    FAILED,
    PENDING,
    RECOVERY_CONFLICT,
    RECOVERY_UNAVAILABLE,
    ;

    val membershipRestored: Boolean
        get() = this == RESTORED || this == PENDING || this == RECOVERY_CONFLICT || this == RECOVERY_UNAVAILABLE
}

/** A missing follow-up cannot tell the screen whether another surface finished it or it expired. */
internal fun GroupUndoResult.toGroupUndoNotice(wasRecovery: Boolean): GroupUndoNotice = when (this) {
    GroupUndoResult.RESTORED -> GroupUndoNotice.RESTORED
    GroupUndoResult.CONFLICT -> GroupUndoNotice.CONFLICT
    GroupUndoResult.FAILED -> if (wasRecovery) GroupUndoNotice.RECOVERY_UNAVAILABLE else GroupUndoNotice.FAILED
    GroupUndoResult.MEMBERSHIP_RESTORED -> GroupUndoNotice.PENDING
    GroupUndoResult.RECOVERY_CONFLICT -> GroupUndoNotice.RECOVERY_CONFLICT
}
