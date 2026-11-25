package exh.recs.settings

import eu.kanade.domain.source.service.SourcePreferences
import exh.util.FakePreferenceStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import tachiyomi.domain.taste.model.RatedMangaVisibility

class ForYouRatedVisibilityTest {
    @Test
    fun `the setting exposes two choices and selects the allow choice by default`() {
        val preference = SourcePreferences(FakePreferenceStore()).recommendationRatedMangaVisibility()

        assertEquals(
            listOf(ForYouRatedVisibility.ALLOW_LIKED_AND_LOVED, ForYouRatedVisibility.HIDE_ALL_RATED),
            ForYouRatedVisibility.entries,
        )
        assertEquals(ForYouRatedVisibility.ALLOW_LIKED_AND_LOVED, ForYouRatedVisibility.fromPreference(preference.get()))
    }

    @Test
    fun `legacy show all selects allow without replacing the stored preference`() {
        val store = FakePreferenceStore()
        SourcePreferences(store).recommendationRatedMangaVisibility().set(RatedMangaVisibility.SHOW_ALL_RATED)
        val preference = SourcePreferences(store).recommendationRatedMangaVisibility()

        val selected = ForYouRatedVisibility.fromPreference(preference.get())

        assertEquals(ForYouRatedVisibility.ALLOW_LIKED_AND_LOVED, selected)
        assertNull(selected.preferenceChange(preference.get()))
        assertEquals(RatedMangaVisibility.SHOW_ALL_RATED, preference.get())
    }

    @Test
    fun `explicitly changing choices persists existing preference values`() {
        val store = FakePreferenceStore()
        val preference = SourcePreferences(store).recommendationRatedMangaVisibility()
        preference.set(RatedMangaVisibility.SHOW_ALL_RATED)

        ForYouRatedVisibility.HIDE_ALL_RATED.preferenceChange(preference.get())?.let(preference::set)

        val restored = SourcePreferences(store).recommendationRatedMangaVisibility()
        assertEquals(RatedMangaVisibility.HIDE_ALL_RATED, restored.get())
        assertEquals(ForYouRatedVisibility.HIDE_ALL_RATED, ForYouRatedVisibility.fromPreference(restored.get()))

        ForYouRatedVisibility.ALLOW_LIKED_AND_LOVED.preferenceChange(restored.get())?.let(restored::set)

        assertEquals(RatedMangaVisibility.HIDE_DISLIKED_ONLY, preference.get())
        assertEquals(ForYouRatedVisibility.ALLOW_LIKED_AND_LOVED, ForYouRatedVisibility.fromPreference(preference.get()))
    }
}
