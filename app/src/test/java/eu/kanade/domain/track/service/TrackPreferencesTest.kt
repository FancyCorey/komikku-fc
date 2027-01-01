package eu.kanade.domain.track.service

import eu.kanade.tachiyomi.data.track.Tracker
import exh.util.FakePreferenceStore
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TrackPreferencesTest {

    @Test
    fun queuedProgressIsScopedToTheDeviceSignIn() {
        val store = FakePreferenceStore()
        val preferences = TrackPreferences(store)
        val service = mockk<Tracker>()
        every { service.id } returns 1L
        preferences.setCredentials(service, "reader", "sample")
        val first = preferences.queueOwner(1L)
        assertTrue(first == TrackPreferences(store).queueOwner(1L))
        preferences.setCredentials(service, "", "")
        preferences.setCredentials(service, "reader", "sample")
        assertFalse(first == preferences.queueOwner(1L))
    }

    @Test
    fun `local progress inheritance is enabled by default and durable`() {
        val preferences = TrackPreferences(FakePreferenceStore())

        assertFalse(preferences.autoUpdateTrack.get())
        assertTrue(preferences.sendLocalEditsToTrackers().get())
        preferences.sendLocalEditsToTrackers().set(false)
        assertFalse(preferences.sendLocalEditsToTrackers().get())
        assertTrue(preferences.autoSyncProgressFromTrackers.get())
        assertTrue(preferences.autoSyncLocalTrackingFromTrackers().get())
        assertTrue(preferences.autoCreateLocalTrackingFromRating().get())
        assertTrue(preferences.autoInheritLocalProgress().get())
        assertTrue(preferences.matchTrackerProgressByReadingOrder().get())

        preferences.autoInheritLocalProgress().set(false)
        preferences.matchTrackerProgressByReadingOrder().set(false)

        assertFalse(preferences.autoInheritLocalProgress().get())
        assertFalse(preferences.matchTrackerProgressByReadingOrder().get())
    }
}
