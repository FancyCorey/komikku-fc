package eu.kanade.tachiyomi.data.backup.restore.restorers

import eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceIdentityDecision
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.repository.TasteRepository

class CrossSourceIdentityDecisionRestorerTest {

    private fun row(source: Long = 1) = BackupCrossSourceIdentityDecision(
        leftSource = source,
        leftUrl = "/a",
        rightSource = 2,
        rightUrl = "/b",
        decision = "USER_CONFIRMED",
        decisionVersion = 1,
        evidenceVersion = 1,
        reasonCodes = listOf("USER_CONFIRMATION"),
        reviewState = "CURRENT",
        createdAt = 1_000,
        updatedAt = 2_000,
    )

    @Test
    fun `malformed row is isolated while valid row is restored`() = runTest {
        val repository = mockk<TasteRepository>()
        coEvery { repository.getAllCrossSourceIdentityDecisions() } returns emptyList()
        coEvery { repository.getCrossSourceIdentityDecision(any()) } returns null
        coEvery { repository.upsertCrossSourceIdentityDecisions(any()) } returns Unit
        val errors = CrossSourceIdentityDecisionRestorer(repository).restore(listOf(row(0), row()), 10_000)
        assertEquals(listOf("Identity decision: malformed row skipped"), errors)
        coVerify(exactly = 1) { repository.upsertCrossSourceIdentityDecisions(any()) }
    }

    @Test
    fun `everything a sync merges can be restored without errors`() = runTest {
        // Two devices with more rows each than the old limit of 10,000.
        val local = (1L..12_000L).map { row(it + 2) }
        val remote = (6_001L..18_000L).map { row(it + 2) }
        val merged = CrossSourceIdentityBackupPolicy.merge(local, remote, 10_000)
        assertEquals(18_000, merged.size)

        val saved = mutableMapOf<CrossSourceIdentityPair, CrossSourceIdentityDecision>()
        val repository = mockk<TasteRepository>()
        coEvery { repository.getAllCrossSourceIdentityDecisions() } answers { saved.values.toList() }
        coEvery { repository.getCrossSourceIdentityDecision(any()) } answers { saved[firstArg()] }
        coEvery { repository.upsertCrossSourceIdentityDecisions(any()) } answers {
            firstArg<List<CrossSourceIdentityDecision>>().forEach { saved[it.pair] = it }
        }
        val restorer = CrossSourceIdentityDecisionRestorer(repository)
        assertEquals(emptyList<String>(), restorer.restore(merged, 10_000))
        assertEquals(18_000, saved.size)
        // Restoring the same rows again has nothing to write.
        assertEquals(emptyList<String>(), restorer.restore(merged, 10_000))
        coVerify(exactly = 18_000) { repository.upsertCrossSourceIdentityDecisions(any()) }
    }

    @Test
    fun retryAfterPartialImportRestoresOnlyMissingDecisions() = runTest {
        val repository = mockk<TasteRepository>()
        val rows = List(10_022) { row(it + 3L) }
        val merged = CrossSourceIdentityBackupPolicy.merge(rows.take(10_000), rows.drop(10_000), 10_000)
        assertEquals(rows.size, merged.size)
        val decisions = merged.map { requireNotNull(CrossSourceIdentityBackupPolicy.decode(it, 10_000)) }
        coEvery { repository.getAllCrossSourceIdentityDecisions() } returnsMany listOf(decisions.dropLast(1), decisions)
        coEvery { repository.getCrossSourceIdentityDecision(decisions.last().pair) } returns null
        coEvery { repository.upsertCrossSourceIdentityDecisions(any()) } returns Unit
        val restorer = CrossSourceIdentityDecisionRestorer(repository)
        repeat(2) {
            assertEquals(emptyList<String>(), restorer.restore(merged, 10_000))
        }
        coVerify(exactly = 1) { repository.upsertCrossSourceIdentityDecisions(listOf(decisions.last())) }
        coVerify(exactly = 1) { repository.getCrossSourceIdentityDecision(any()) }
    }

    @Test
    fun transferBoundaryIsInclusiveAndOverflowCannotSilentlyTruncateSync() = runTest {
        val limit = CrossSourceIdentityDecisionPolicy.MAX_TRANSFER_ROWS
        val repository = mockk<TasteRepository>()
        val saved = row()
        val full = List(limit) { saved }
        coEvery { repository.getAllCrossSourceIdentityDecisions() } returns
            listOf(requireNotNull(CrossSourceIdentityBackupPolicy.decode(saved, 10_000)))
        val restorer = CrossSourceIdentityDecisionRestorer(repository)
        assertEquals(emptyList<String>(), restorer.restore(full, 10_000))
        assertEquals(1, restorer.restore(full + saved, 10_000).size)
        coVerify(exactly = 0) { repository.upsertCrossSourceIdentityDecisions(any()) }
        assertThrows(IllegalArgumentException::class.java) {
            CrossSourceIdentityBackupPolicy.merge(full + saved, null, 10_000)
        }
        val distinct = List(limit) { row(it + 3L) }
        assertEquals(limit, CrossSourceIdentityBackupPolicy.merge(distinct, listOf(distinct.last()), 10_000).size)
        assertThrows(IllegalArgumentException::class.java) {
            CrossSourceIdentityBackupPolicy.merge(distinct, listOf(saved), 10_000)
        }
    }

    @Test
    fun `cancellation propagates and no write follows it`() {
        val repository = mockk<TasteRepository>()
        coEvery { repository.getAllCrossSourceIdentityDecisions() } returns emptyList()
        coEvery { repository.getCrossSourceIdentityDecision(any()) } throws CancellationException("stop")
        assertThrows(CancellationException::class.java) {
            kotlinx.coroutines.runBlocking {
                CrossSourceIdentityDecisionRestorer(repository).restore(listOf(row()), 10_000)
            }
        }
        coVerify(exactly = 0) { repository.upsertCrossSourceIdentityDecisions(any()) }
    }
}
