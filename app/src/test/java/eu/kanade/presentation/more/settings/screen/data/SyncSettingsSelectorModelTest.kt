package eu.kanade.presentation.more.settings.screen.data

import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import exh.util.FakePreferenceStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncSettingsSelectorModelTest {
    @Test
    fun tasteProfileChangesApplyOnToggleAndSurviveReopening() {
        val store = FakePreferenceStore()
        val preferences = SyncPreferences(store)
        val defaults = BackupOptions()
        val withoutTaste = defaults.copy(tasteProfile = false)
        val withTaste = defaults.copy(tasteProfile = true)
        val tasteProfile = BackupOptions.libraryOptions.single { it.getter(withTaste) && !it.getter(withoutTaste) }
        val selector = SyncSettingsSelectorModel(preferences)

        assertFalse(tasteProfile.getter(selector.state.value.options))

        selector.toggle(tasteProfile.setter, true)

        assertTrue(tasteProfile.getter(selector.state.value.options))
        assertTrue(preferences.tasteProfileSyncEnabled().get())
        val reopened = SyncSettingsSelectorModel(SyncPreferences(store))
        assertTrue(tasteProfile.getter(reopened.state.value.options))

        reopened.toggle(tasteProfile.setter, false)

        assertFalse(tasteProfile.getter(reopened.state.value.options))
        assertFalse(preferences.tasteProfileSyncEnabled().get())
        val reopenedAgain = SyncSettingsSelectorModel(SyncPreferences(store))
        assertFalse(tasteProfile.getter(reopenedAgain.state.value.options))
    }
}
