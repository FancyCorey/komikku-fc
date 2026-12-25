package eu.kanade.presentation

import eu.kanade.presentation.history.HistoryUiModel
import eu.kanade.presentation.updates.UpdatesUiModel
import eu.kanade.tachiyomi.ui.history.HistoryScreenModel
import eu.kanade.tachiyomi.ui.updates.UpdatesItem
import eu.kanade.tachiyomi.ui.updates.UpdatesScreenModel
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.updates.model.UpdatesWithRelations
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

// KMK: Exercise the same rows the lazy lists receive, including non-contiguous history sections.
class ReadingListIdentityTest {
    private val day = LocalDate.of(2026, 1, 1)

    private fun millis(date: LocalDate) = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun history(id: Long, date: LocalDate) = mockk<HistoryWithRelations> {
        every { chapterId } returns id
        every { readAt } returns Date(millis(date))
    }

    @Test
    fun historyKeepsChaptersStableAndSeparatesRepeatedDays() {
        val state = HistoryScreenModel.State(
            list = persistentListOf(history(1, day), history(2, day.plusDays(1)), history(3, day)),
        )
        val keys = state.getUiModel().map(HistoryUiModel::listKey)
        assertEquals(6, keys.size)
        assertEquals(keys.size, keys.toSet().size)
        assertEquals(keys[1], HistoryUiModel.Item(history(1, day.plusDays(2))).listKey)
    }

    private fun update(id: Long, date: LocalDate, owner: Long = 1L): UpdatesItem {
        val row = mockk<UpdatesWithRelations> {
            every { mangaId } returns owner
            every { chapterId } returns id
            every { dateFetch } returns millis(date)
        }
        return UpdatesItem(row, { error("unused") }, { error("unused") })
    }

    @Test
    fun updatesKeepBothDaysWhenHeaderHashesCollideAndDeduplicateChapters() {
        // January 1 with 32 entries and January 2 with one used to share a header hash.
        val rows = (1L..32L).map { update(it, day) }
        val single = update(33, day.plusDays(1))
        val items = (rows + single + single).toPersistentList()
        val models = UpdatesScreenModel.State(items = items).getUiModel()
        val headers = models.filterIsInstance<UpdatesUiModel.Header>()
        assertEquals(listOf(day, day.plusDays(1)), headers.map { it.date })
        assertEquals(headers.first().listKey, UpdatesUiModel.Header(day, 1).listKey)
        assertEquals(listOf(32, 1), headers.map { it.mangaCount })
        assertEquals(false, (models.last() as UpdatesUiModel.Leader).isExpandable)
        assertEquals(35, models.size)
        assertEquals(models.size, models.map(UpdatesUiModel::listKey).toSet().size)
    }

    @Test
    fun duplicateAcrossDatesCannotLeaveAnEmptyDayOrHideAnotherManga() {
        val items = persistentListOf(update(1, day), update(1, day, owner = 2), update(1, day.minusDays(1)))
        val models = UpdatesScreenModel.State(items = items).getUiModel()
        assertEquals(listOf(UpdatesUiModel.Header(day, 2)), models.filterIsInstance<UpdatesUiModel.Header>())
        assertEquals(3, models.map(UpdatesUiModel::listKey).toSet().size)
    }
}
