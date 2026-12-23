package eu.kanade.tachiyomi.data.track

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.security.MessageDigest
import java.util.Base64

class PendingTrackerSignInTest {
    @Test
    fun `only the latest request yields its matching verifier once`() {
        val pending = PendingTrackerSignIn()
        val old = pending.begin()
        val current = pending.begin()
        pending.consume(null) shouldBe null
        pending.consume("") shouldBe null
        pending.consume(old.state) shouldBe null
        val verifier = checkNotNull(pending.consume(current.state))
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())
        Base64.getUrlEncoder().withoutPadding().encodeToString(digest) shouldBe current.challenge
        pending.consume(current.state) shouldBe null
    }
}
