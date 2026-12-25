package exh.recs.settings

import eu.kanade.domain.source.service.SourcePreferences
import exh.recs.RecentReadingPolicy
import exh.util.FakePreferenceStore
import exh.util.GroupUndoResult
import exh.util.PreferenceUndoJournal
import exh.util.PreferenceUndoService
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RecentReadingInfluenceSettingsTest {

    @Test
    fun oneUndoRestoresBothTheSwitchAndRememberedLevel() = runTest {
        val preferences = SourcePreferences(FakePreferenceStore())
        val enabled = preferences.recommendationRecentReadingEnabled()
        val level = preferences.recommendationRecentReadingInfluence()
        enabled.set(false)
        level.set(RecentReadingPolicy.LOW)
        val previous = PreferenceUndoJournal.snapshot().map { it.id }.toSet()
        try {
            preferences.selectRecentReadingInfluence(RecentReadingPolicy.HIGH)
            preferences.selectRecentReadingInfluence(RecentReadingPolicy.HIGH)
            val entry = PreferenceUndoJournal.snapshot().single { it.id !in previous }
            assertTrue(enabled.get())
            assertEquals(RecentReadingPolicy.HIGH, level.get())
            val undo = PreferenceUndoService()
            level.set(RecentReadingPolicy.VERY_HIGH)
            assertEquals(GroupUndoResult.CONFLICT, undo.undo(entry.id))
            assertTrue(enabled.get())
            level.set(RecentReadingPolicy.HIGH)
            assertEquals(GroupUndoResult.RESTORED, undo.undo(entry.id))
            assertFalse(enabled.get())
            assertEquals(RecentReadingPolicy.LOW, level.get())
        } finally {
            PreferenceUndoJournal.snapshot().filter { it.id !in previous }.forEach { PreferenceUndoJournal.removeById(it.id) }
        }
    }

    @Test
    fun searchFindsTheInfluenceControlDirectly() {
        val entry = RecommendationSettingsSearchIndex.recentReadingInfluence(
            "Recent reading influence",
            "Balanced is the default",
            "Taste and filters",
        )
        for (query in listOf("influence", "reading strength", "level", "very high")) {
            val result = RecommendationSettingsSearchIndex.search(listOf(entry), query).single()
            assertEquals("recent_reading_influence", result.anchor)
            assertTrue(result.destination is RecommendationTasteTagsSettingsScreen)
        }
    }
}
