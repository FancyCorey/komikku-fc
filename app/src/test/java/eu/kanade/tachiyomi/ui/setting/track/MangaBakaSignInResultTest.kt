package eu.kanade.tachiyomi.ui.setting.track

import eu.kanade.tachiyomi.data.track.mangabaka.MangaBaka
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class MangaBakaSignInResultTest {
    @Test
    fun `cancelling account selection preserves the existing account`() = runTest {
        val tracker = mockk<MangaBaka>(relaxed = true)
        every { tracker.consumeOAuthState(any()) } returns null
        every { tracker.consumeOAuthState("current") } returns "verifier"

        completeMangaBakaSignIn(tracker, null, "current")
        completeMangaBakaSignIn(tracker, "", "current")

        verify(exactly = 0) { tracker.logout() }
        coVerify(exactly = 0) { tracker.loginWithVerifier(any(), any()) }
    }

    @Test
    fun `only the current browser sign-in can deliver a code`() = runTest {
        val tracker = mockk<MangaBaka>(relaxed = true)
        every { tracker.consumeOAuthState(any()) } returns null
        every { tracker.consumeOAuthState("current") } returns "verifier"

        completeMangaBakaSignIn(tracker, "old", "stale")
        completeMangaBakaSignIn(tracker, "old", "")
        completeMangaBakaSignIn(tracker, "new", "current")

        coVerify(exactly = 0) { tracker.loginWithVerifier("old", any()) }
        coVerify(exactly = 1) { tracker.loginWithVerifier("new", "verifier") }
        verify(exactly = 0) { tracker.logout() }
    }
}
