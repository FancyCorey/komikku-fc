package exh.recs

import android.app.Application
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.tachiyomi.source.Source
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.domain.manga.model.Manga
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30])
class ForYouBulkGroupingFlashComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun shortMangaVisitRestoresTheFirstFrameOnlyForTheSameVerifiedInput() {
        val source = mockk<Source> { every { id } returns 1L }
        val row = PersonalRecommendationResult.Success(listOf(card(1L, 1L)))
        val feed = BrowsePersonalRecommendationsScreenModel.State(
            resultGeneration = 1,
            isLoading = false,
            sourceOrder = persistentListOf(source),
            items = persistentMapOf(source to row),
        )
        val focus = RecommendationFocusPolicy.FocusCriteria.EMPTY
        val exclusions = emptySet<MangaTasteKey>()
        val cache = ForYouDisplayCache()
        val visit = mutableStateOf(0)
        val frames = CopyOnWriteArrayList<Pair<Int, Boolean>>()
        compose.setContent {
            val step = visit.value
            val display = key(step) { rememberForYouDerived(feed, focus, exclusions, cache).value }
            SideEffect { frames += step to (display?.state === feed) }
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            Snapshot.sendApplyNotifications()
            frames.any { it.second }
        }
        compose.runOnIdle { visit.value++ }
        compose.waitUntil(timeoutMillis = 5_000) {
            Snapshot.sendApplyNotifications()
            frames.any { it.first == 1 }
        }
        assertTrue(frames.first { it.first == 1 }.second)
        assertTrue(cache.read(feed.copy(resultGeneration = 2), focus, exclusions) == null)
        assertTrue(cache.read(feed, focus, null) == null)
    }

    @Test
    fun rapidGroupingUpdatesKeepEligibleCardsVisibleUntilLatestDerivationWins() {
        val first = mockk<Source> { every { id } returns 1L }
        val second = mockk<Source> { every { id } returns 2L }
        val groupingCandidates = (1L..24L).map { card(first.id, it) }
        val firstSurvivor = card(first.id, 25)
        val secondRow = listOf(card(second.id, 26), card(second.id, 27))
        val firstRow = groupingCandidates + firstSurvivor
        val picks = firstRow + secondRow
        val feed = BrowsePersonalRecommendationsScreenModel.State(
            resultGeneration = 1,
            isLoading = false,
            sourceOrder = persistentListOf(first, second),
            items = persistentMapOf(
                first to PersonalRecommendationResult.Success(firstRow),
                second to PersonalRecommendationResult.Success(secondRow),
            ),
            combinedResult = PersonalRecommendationResult.Success(picks),
            combinedDetailResult = PersonalRecommendationResult.Success(picks),
        )
        val input = mutableStateOf(Update(0, feed, emptySet()), referentialEqualityPolicy())
        val frames = CopyOnWriteArrayList<Frame>()

        compose.setContent {
            val update = input.value
            val state = update.state
            val exclusions = update.exclusions
            val display = key(state.displayGeneration, state.checkingEligibility) {
                rememberForYouDerived(state, RecommendationFocusPolicy.FocusCriteria.EMPTY, exclusions).value
            }
            SideEffect {
                frames += Frame(
                    step = update.step,
                    settled = display?.state === state,
                    rows = display?.let { derived ->
                        derived.visibleSourceOrder(false).map { derived.originalDeduped[it].cardIds() }
                    },
                    picks = display?.state?.combinedResult.cardIds(),
                    detail = display?.state?.combinedDetailResult.cardIds(),
                )
            }
        }

        // waitUntil only advances the test coroutine clock. Under Robolectric's paused main looper the app's
        // GlobalSnapshotManager never runs, and the Recomposer flushes global writes only inside a frame it already
        // has scheduled. Flush them here, as the app's main thread would, so each write reaches composition
        // regardless of when the previous derivation finished.
        fun awaitFrame(step: Int, settled: Boolean? = null) {
            compose.waitUntil(timeoutMillis = 5_000) {
                Snapshot.sendApplyNotifications()
                frames.any { it.step == step && (settled == null || it.settled == settled) }
            }
        }

        val exclusionsByStep = mutableMapOf(0 to emptySet<MangaTasteKey>())
        var exclusions = emptySet<MangaTasteKey>()
        var step = 0
        awaitFrame(step, settled = true)
        // Each wave holds derivation offscreen while six distinct writes reach composition.
        // Release between waves so the last snapshot also becomes the base for the next burst.
        for (wave in groupingCandidates.chunked(6)) {
            val gate = DerivationGate()
            try {
                for ((index, candidate) in wave.withIndex()) {
                    exclusions = exclusions + candidate.key()
                    step++
                    val retry = feed.copy(
                        resultGeneration = step.toLong() + 1,
                        retryDisplayParent = feed.resultGeneration,
                        focusKnownGroups = gate,
                    )
                    val update = Update(step, retry.forYouDisplayState(exclusions), exclusions)
                    exclusionsByStep[step] = exclusions
                    compose.runOnUiThread { input.value = update }
                    awaitFrame(step)
                    if (index == 0) {
                        compose.waitUntil(timeoutMillis = 5_000) { gate.entered.count == 0L }
                    }
                    assertTrue("replacement published before the gate opened at step $step", frames.none { it.step == step && it.settled })
                }
            } finally {
                gate.release.countDown()
            }
            awaitFrame(step, settled = true)
        }

        // Undo restores an excluded card once its replacement snapshot is ready.
        exclusions = exclusions - groupingCandidates.last().key()
        val undo = Update(++step, feed.forYouDisplayState(exclusions), exclusions)
        exclusionsByStep[step] = exclusions
        compose.runOnUiThread { input.value = undo }
        awaitFrame(step, settled = true)

        for (frame in frames.filter { it.step > 0 }) {
            val excluded = exclusionsByStep.getValue(frame.step)
            // A held snapshot may still omit the undone card. All other eligible cards must stay visible.
            val effective = if (frame.step == undo.step && !frame.settled) excluded + groupingCandidates.last().key() else excluded
            fun eligible(cards: List<PersonalRecommendation>) = cards.filterNot { it.key() in effective }.map { it.manga.id }
            assertEquals("source rows at step ${frame.step}", listOf(eligible(firstRow), eligible(secondRow)), frame.rows)
            assertEquals("Top Picks at step ${frame.step}", eligible(picks), frame.picks)
            assertEquals("Top Picks details at step ${frame.step}", eligible(picks), frame.detail)
        }
    }

    private fun card(source: Long, id: Long) = PersonalRecommendation(
        Manga.create().copy(id = id, source = source, url = "/title-$id", ogTitle = "Standalone title $id"),
        score = 1.0,
        matchedGroups = emptyList(),
    )

    private fun PersonalRecommendation.key() = MangaTasteKey(manga.source, manga.url)

    private fun PersonalRecommendationResult?.cardIds(): List<Long>? =
        (this as? PersonalRecommendationResult.Success)?.result?.map { it.manga.id }

    private data class Update(
        val step: Int,
        val state: BrowsePersonalRecommendationsScreenModel.State,
        val exclusions: Set<MangaTasteKey>,
    )

    private data class Frame(
        val step: Int,
        val settled: Boolean,
        val rows: List<List<Long>?>?,
        val picks: List<Long>?,
        val detail: List<Long>?,
    )

    private class DerivationGate : Set<String> by setOf("action") {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun iterator(): Iterator<String> {
            entered.countDown()
            check(release.await(20, TimeUnit.SECONDS)) { "Timed out waiting to release the For You derivation" }
            return setOf("action").iterator()
        }
    }
}
