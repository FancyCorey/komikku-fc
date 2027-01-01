package eu.kanade.presentation.more.settings.screen.data

import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.sync.models.SyncSettings
import exh.util.FakePreferenceStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tachiyomi.core.common.preference.Preference

class OptionalSyncSettingsTest {

    @Test
    fun optionalSyncUsesIndependentDeviceLocalKeysAndIsOffByDefault() {
        val preferences = SyncPreferences(FakePreferenceStore())
        val trackedKey = preferences.trackedMangaSyncEnabled().key()
        val pagesKey = preferences.savedPagesSyncEnabled().key()

        assertNotEquals(trackedKey, pagesKey)
        assertTrue(Preference.isAppState(trackedKey))
        assertTrue(Preference.isAppState(pagesKey))
        assertFalse(SyncSettings().trackedManga)
        assertFalse(SyncSettings().savedPages)
        assertFalse(preferences.getSyncSettings().trackedManga)
        assertFalse(preferences.getSyncSettings().savedPages)

        preferences.setSyncSettings(preferences.getSyncSettings().copy(savedPages = true))
        assertTrue(preferences.savedPagesSyncEnabled().get())
        assertFalse(preferences.trackedMangaSyncEnabled().get())

        preferences.setSyncSettings(preferences.getSyncSettings().copy(trackedManga = true, savedPages = false))
        assertTrue(preferences.trackedMangaSyncEnabled().get())
        assertFalse(preferences.savedPagesSyncEnabled().get())
    }

    @Test
    fun selectorPreservesOptInsAcrossOtherChangesAndReopening() {
        val store = FakePreferenceStore()
        val preferences = SyncPreferences(store)
        val selector = SyncSettingsSelectorModel(preferences)
        val defaults = preferences.getSyncSettings()

        selector.toggle({ options, enabled -> options.copy(tasteProfile = enabled) }, true)
        val tasteEnabled = defaults.copy(tasteProfile = true)
        assertEquals(tasteEnabled, preferences.getSyncSettings())

        selector.setTrackedManga(true)
        assertEquals(tasteEnabled.copy(trackedManga = true), preferences.getSyncSettings())
        selector.setSavedPages(true)
        assertEquals(tasteEnabled.copy(trackedManga = true, savedPages = true), preferences.getSyncSettings())
        selector.toggle({ options, enabled -> options.copy(history = enabled) }, false)

        val reopened = SyncSettingsSelectorModel(SyncPreferences(store))
        assertTrue(reopened.state.value.trackedManga)
        assertTrue(reopened.state.value.savedPages)
        assertFalse(reopened.state.value.options.history)
        assertTrue(reopened.state.value.options.tasteProfile)

        reopened.setTrackedManga(false)
        assertEquals(tasteEnabled.copy(history = false, savedPages = true), preferences.getSyncSettings())
    }
}
