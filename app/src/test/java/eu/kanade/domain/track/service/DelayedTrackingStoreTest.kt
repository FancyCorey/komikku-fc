package eu.kanade.domain.track.service

import android.content.Context
import android.content.SharedPreferences
import eu.kanade.domain.track.store.DelayedTrackingStore
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.track.model.Track

class DelayedTrackingStoreTest {

    private val track = Track(1, 2, 3, 4, null, "Title", 0.0, 0, 1, 0.0, "/title", 0, 0, false)
    private val key = DelayedTrackingStore.DelayedTrackingItem(track, 8F).key

    @Test
    fun `lower satisfied progress does not remove a higher pending target`() {
        val (preferences, editor, store) = storeWithQueuedProgress(10F)

        store.removeIfAtMost(track = track, satisfiedThrough = 8.0)

        verify(exactly = 0) { preferences.edit() }
        verify(exactly = 0) { editor.remove(key) }
    }

    @Test
    fun `progress at the queued target removes the satisfied entry`() {
        val (_, editor, store) = storeWithQueuedProgress(8F)

        store.removeIfAtMost(track = track, satisfiedThrough = 8.0)

        verify { editor.remove(key) }
    }

    @Test
    fun `an ID reused for another title does not inherit a target`() {
        val (preferences, _, store) = storeWithQueuedProgress(8F)
        val replacement = track.copy(mangaId = 23L, remoteId = 45L)
        every { preferences.contains(DelayedTrackingStore.DelayedTrackingItem(replacement, 8F).key) } returns false

        assertNull(store.getTarget(replacement))
    }

    @Test
    fun `old row ID only preferences are discarded without replay`() {
        val (preferences, editor, store) = storeWithQueuedProgress(8F)
        every { preferences.all } returns mapOf("1" to 8F)

        assertTrue(store.getItems().isEmpty())
        verify { editor.remove("1") }
    }

    @Test
    fun queuedProgressStaysWithTheOriginalSignIn() {
        val (preferences, editor) = storeWithQueuedProgress(0F)
        val context = mockk<Context>()
        every { context.getSharedPreferences("tracking_queue", Context.MODE_PRIVATE) } returns preferences
        var account = "session-a"
        val written = slot<String>()
        every { preferences.getFloat(any(), 0F) } returns 0F
        every { editor.putFloat(capture(written), 9F) } returns editor
        DelayedTrackingStore(context) { account }.add(track, 9.0)
        every { preferences.all } returns mapOf(written.captured to 9F, "1:old" to 12F)
        every { preferences.contains(any()) } answers { firstArg<String>() == written.captured }
        val reopened = DelayedTrackingStore(context) { account }
        val pending = reopened.getItems().single()
        assertTrue(pending.matches(track))
        account = "session-b"
        assertTrue(!pending.matches(track))
        assertTrue(!reopened.getItems().single().matches(track))
        assertNull(reopened.getTarget(track))
    }

    private fun storeWithQueuedProgress(progress: Float): Fixture {
        val context = mockk<Context>()
        val preferences = mockk<SharedPreferences>()
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { context.getSharedPreferences("tracking_queue", Context.MODE_PRIVATE) } returns preferences
        every { preferences.contains(key) } returns true
        every { preferences.getFloat(key, 0F) } returns progress
        every { preferences.edit() } returns editor
        every { editor.remove(key) } returns editor

        return Fixture(preferences, editor, DelayedTrackingStore(context))
    }

    private data class Fixture(
        val preferences: SharedPreferences,
        val editor: SharedPreferences.Editor,
        val store: DelayedTrackingStore,
    )
}
