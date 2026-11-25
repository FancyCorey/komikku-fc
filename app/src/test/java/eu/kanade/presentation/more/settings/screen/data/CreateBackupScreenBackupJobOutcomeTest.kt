package eu.kanade.presentation.more.settings.screen.data

import android.net.Uri
import androidx.compose.runtime.saveable.SaverScope
import androidx.work.WorkInfo
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import eu.kanade.tachiyomi.util.export.SafArtifactOutcome
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

// KMK -->
// Direct coverage
// for backupJobOutcomeFor, the WorkInfo.State -> SafArtifactOutcome mapping CreateBackupScreenModel
// uses to decide whether the SAF document the picker created for a manual backup gets a cleanup
// offer. The system document picker creates the destination document as soon as a location is
// chosen, before BackupCreateJob ever runs -- so every non-SUCCEEDED terminal (or unresolved) state
// must leave a real cleanup offer behind, never silently report success or pretend an unknown
// WorkManager state proves the destination is empty.
class CreateBackupScreenBackupJobOutcomeTest {
    @Test
    fun `picker recreation retains the reservation and options chosen before launch`() {
        val pending = PendingBackupPicker("reservation", BackupOptions(privateSettings = true, tasteProfile = false))
        val saved = with(PendingBackupPicker.Saver) { SaverScope { true }.save(pending) }
        assertNotNull(saved)
        val recreated = PendingBackupPicker.Saver.restore(checkNotNull(saved))
        val document = mockk<Uri>()
        handleBackupPickerResult(
            recreated,
            document,
            cancel = { error("Accepted result should not cancel") },
            start = { request, uri ->
                assertEquals(pending, request)
                assertEquals(document, uri)
                true
            },
            preserve = { error("Accepted result should not enter fallback") },
        )
    }

    @Test
    fun `unmatched and unsolicited documents go to explicit preservation`() {
        val document = mockk<Uri>()
        val stale = PendingBackupPicker("stale", BackupOptions())
        val preserved = mutableListOf<Uri>()
        val cancelled = mutableListOf<String>()

        handleBackupPickerResult(stale, document, { cancelled.add(it) }, { _, _ -> false }, { preserved.add(it) })
        handleBackupPickerResult(null, document, { cancelled.add(it) }, { _, _ -> error("No reservation") }, { preserved.add(it) })
        handleBackupPickerResult(stale, null, { cancelled.add(it) }, { _, _ -> error("Picker cancelled") }, { preserved.add(it) })

        assertEquals(listOf(document, document), preserved)
        assertEquals(listOf("stale", "stale"), cancelled)
    }

    @Test
    fun `SUCCEEDED maps to SUCCESS`() {
        assertEquals(SafArtifactOutcome.SUCCESS, backupJobOutcomeFor(WorkInfo.State.SUCCEEDED))
    }

    @Test
    fun `FAILED maps to FAILED`() {
        assertEquals(SafArtifactOutcome.FAILED, backupJobOutcomeFor(WorkInfo.State.FAILED))
    }

    @Test
    fun `CANCELLED maps to CANCELLED`() {
        assertEquals(SafArtifactOutcome.CANCELLED, backupJobOutcomeFor(WorkInfo.State.CANCELLED))
    }

    @Test
    fun `a null state (no WorkManager record at all) maps to unresolved, not partial-or-empty`() {
        // e.g. a pruned or KEEP-dropped enqueue where the returned request id never corresponds
        // to a durable running job. That absence cannot prove what happened to the document.
        assertEquals(SafArtifactOutcome.UNRESOLVED, backupJobOutcomeFor(null))
    }

    @Test
    fun `a non-terminal state observed at this point maps to unresolved, not partial-or-empty`() {
        // awaitManualJobTerminalState only returns once WorkInfo.State.isFinished is true (or the
        // record vanished), so RUNNING/ENQUEUED/BLOCKED should never actually reach this mapping --
        // if one somehow does, it must not be treated as proof of an empty destination.
        assertEquals(SafArtifactOutcome.UNRESOLVED, backupJobOutcomeFor(WorkInfo.State.RUNNING))
        assertEquals(SafArtifactOutcome.UNRESOLVED, backupJobOutcomeFor(WorkInfo.State.ENQUEUED))
        assertEquals(SafArtifactOutcome.UNRESOLVED, backupJobOutcomeFor(WorkInfo.State.BLOCKED))
    }
}
// KMK <--
