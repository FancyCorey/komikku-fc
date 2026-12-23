package eu.kanade.tachiyomi.data.track.mangabaka

import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.data.track.TrackerTokenCipher
import eu.kanade.tachiyomi.data.track.mangabaka.dto.MangaBakaOAuth
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.ui.setting.track.completeMangaBakaSignIn
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore.InMemoryPreference
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addFactory
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

// KMK: MangaBaka sign-in follows its OAuth guide: an encrypted token, sign in again when MangaBaka refuses the
// session, one refresh and one retry after a 401, and revoke on sign-out.
class MangaBakaSessionTest {

    private val usernamePreference = InMemoryPreference("pref_mangasync_username_11", null, "")
    private val passwordPreference = InMemoryPreference("pref_mangasync_password_11", null, "")
    private val tokenPreference = InMemoryPreference("track_token_11", null, "")
    private val scorePreference = InMemoryPreference("mangabaka_score_type", null, MangaBaka.STEP_1)
    private val trackPreferences = mockk<TrackPreferences> {
        every { trackUsername(any()) } returns usernamePreference
        every { trackPassword(any()) } returns passwordPreference
        every { trackToken(any()) } returns tokenPreference
        every { mangabakaScoreType() } returns scorePreference
        every { setCredentials(any(), any(), any()) } answers {
            usernamePreference.set(secondArg())
            passwordPreference.set(thirdArg())
        }
    }
    private val json = Json { ignoreUnknownKeys = true }

    private val sent = CopyOnWriteArrayList<Request>()

    @Volatile
    private var server: (Request) -> Response = { ok(it, "{}") }

    private val network = OkHttpClient.Builder()
        .addInterceptor { chain ->
            sent += chain.request()
            server(chain.request())
        }
        .build()

    init {
        val networkHelper = mockk<NetworkHelper> { every { client } returns network }
        Injekt.addFactory { trackPreferences }
        Injekt.addFactory { networkHelper }
        Injekt.addFactory { json }
    }

    /** Reversible stand-in for the Keystore, which a JVM test can't reach. */
    private val fakeCipher = object : TrackerTokenCipher {
        override fun encrypt(plain: String) = TrackerTokenCipher.PREFIX + plain.reversed()
        override fun decrypt(stored: String) = stored.removePrefix(TrackerTokenCipher.PREFIX).reversed()
    }

    private fun tracker() = MangaBaka(MANGABAKA_ID).also { it.tokenCipher = fakeCipher }

    private fun token(access: String, refresh: String, expiresIn: Long = 3600) =
        MangaBakaOAuth(access, refresh, System.currentTimeMillis() / 1000 + expiresIn)

    private fun signIn(tracker: MangaBaka, oauth: MangaBakaOAuth) {
        usernamePreference.set("reader")
        passwordPreference.set(MangaBaka.SIGNED_IN_MARKER)
        tracker.saveToken(oauth)
    }

    private fun client(tracker: MangaBaka) =
        network.newBuilder().apply { interceptors().add(0, MangaBakaInterceptor(tracker)) }.build()

    private fun library() = Request.Builder().url("https://api.mangabaka.org/v1/my/library").build()

    @Test
    fun `token is saved encrypted and an older plain token still loads`() {
        val tracker = tracker()
        val oauth = token("access-1", "refresh-1")

        tracker.saveToken(oauth)
        tokenPreference.get() shouldStartWith TrackerTokenCipher.PREFIX
        assertFalse(tokenPreference.get().contains("access-1"))
        tracker.restoreToken() shouldBe oauth

        tokenPreference.set(json.encodeToString(oauth))
        tracker.restoreToken() shouldBe oauth
    }

    @Test
    fun `saving replaces an access token left as the sign-in marker by older versions`() {
        val tracker = tracker()
        passwordPreference.set("old-access-token")

        tracker.saveToken(token("access-1", "refresh-1"))

        passwordPreference.get() shouldBe MangaBaka.SIGNED_IN_MARKER
    }

    @Test
    fun `refused refresh signs out instead of retrying`() {
        val tracker = tracker()
        signIn(tracker, token("expired", "revoked-refresh", expiresIn = -10))
        server = { request ->
            if (request.isTokenRequest()) error(request, 400, """{"error":"invalid_grant"}""") else ok(request, "{}")
        }

        assertThrows(MangaBakaSignInExpired::class.java) { client(tracker).newCall(library()).execute() }

        tracker.isLoggedIn shouldBe false
        tokenPreference.get() shouldBe ""
        sent.count { it.isTokenRequest() } shouldBe 1
        sent.count { !it.isTokenRequest() } shouldBe 0
    }

    @Test
    fun `401 before expiry refreshes once and retries once`() {
        val tracker = tracker()
        signIn(tracker, token("revoked-access", "refresh-1"))
        server = { request ->
            when {
                request.isTokenRequest() -> ok(request, """{"access_token":"access-2","refresh_token":"refresh-2","expires_at":${System.currentTimeMillis() / 1000 + 3600}}""")
                request.header("Authorization") == "Bearer access-2" -> ok(request, "{}")
                else -> error(request, 401, "{}")
            }
        }

        client(tracker).newCall(library()).execute().use { it.code shouldBe 200 }

        sent.count { it.isTokenRequest() } shouldBe 1
        sent.count { !it.isTokenRequest() } shouldBe 2
        tracker.restoreToken()?.accessToken shouldBe "access-2"
        tracker.isLoggedIn shouldBe true
    }

    @Test
    fun `401 after a successful refresh signs out`() {
        val tracker = tracker()
        signIn(tracker, token("revoked-access", "refresh-1"))
        server = { request ->
            if (request.isTokenRequest()) {
                ok(request, """{"access_token":"access-2","refresh_token":"refresh-2","expires_at":${System.currentTimeMillis() / 1000 + 3600}}""")
            } else {
                error(request, 401, "{}")
            }
        }

        assertThrows(MangaBakaSignInExpired::class.java) { client(tracker).newCall(library()).execute() }

        tracker.isLoggedIn shouldBe false
        sent.count { !it.isTokenRequest() } shouldBe 2
    }

    @Test
    fun `sign-out revokes the refresh token`() {
        val tracker = tracker()
        signIn(tracker, token("access-1", "refresh-to-revoke"))

        tracker.logout()

        tracker.isLoggedIn shouldBe false
        tokenPreference.get() shouldBe ""
        val deadline = System.currentTimeMillis() + 5_000
        while (sent.none { it.url.encodedPath == "/auth/oauth2/revoke" } && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
        }
        val revoke = sent.single { it.url.encodedPath == "/auth/oauth2/revoke" }
        val form = revoke.body as FormBody
        (0 until form.size).associate { form.name(it) to form.value(it) }["token"] shouldBe "refresh-to-revoke"
    }

    @Test
    fun `a token the device can't encrypt is never stored and signs out`() {
        val tracker = MangaBaka(MANGABAKA_ID).also {
            it.tokenCipher = object : TrackerTokenCipher {
                override fun encrypt(plain: String): String? = null
                override fun decrypt(stored: String): String? = null
            }
        }
        usernamePreference.set("reader")
        passwordPreference.set(MangaBaka.SIGNED_IN_MARKER)

        tracker.saveToken(token("access-1", "refresh-1")) shouldBe false

        tokenPreference.get() shouldBe ""
        tracker.isLoggedIn shouldBe false
    }

    @Test
    fun `a refresh that finishes after sign-out revokes its new token`() {
        val tracker = tracker()
        signIn(tracker, token("expired", "refresh-1", expiresIn = -10))
        val interceptor = MangaBakaInterceptor(tracker)
        server = { request ->
            if (request.isTokenRequest()) {
                interceptor.startSession(null)
                ok(request, """{"access_token":"access-2","refresh_token":"refresh-2","expires_at":${System.currentTimeMillis() / 1000 + 3600}}""")
            } else {
                ok(request, "{}")
            }
        }
        val client = network.newBuilder().apply { interceptors().add(0, interceptor) }.build()

        assertThrows(IOException::class.java) { client.newCall(library()).execute() }

        tokenPreference.get() shouldBe ""
        sent.count { !it.isTokenRequest() && it.url.encodedPath != "/auth/oauth2/revoke" } shouldBe 0
        val revoke = sent.single { it.url.encodedPath == "/auth/oauth2/revoke" }
        val form = revoke.body as FormBody
        (0 until form.size).associate { form.name(it) to form.value(it) }["token"] shouldBe "refresh-2"
    }

    @Test
    fun `a request from a previous account never runs as the new account`() {
        val tracker = tracker()
        signIn(tracker, token("access-a", "refresh-a"))
        val interceptor = MangaBakaInterceptor(tracker)
        server = { request ->
            when (request.header("Authorization")) {
                "Bearer access-a" -> {
                    // Account B signs in while account A's request is on its way.
                    interceptor.startSession(token("access-b", "refresh-b"))
                    error(request, 401, "{}")
                }
                else -> ok(request, "{}")
            }
        }
        val client = network.newBuilder().apply { interceptors().add(0, interceptor) }.build()

        assertThrows(IOException::class.java) { client.newCall(library()).execute() }

        sent.none { it.header("Authorization") == "Bearer access-b" } shouldBe true
        sent.none { it.isTokenRequest() } shouldBe true
        tracker.isLoggedIn shouldBe true
        tracker.restoreToken()?.accessToken shouldBe "access-b"
    }

    @Test
    fun `unreadable saved token clears the account when settings observes it`() {
        val tracker = tracker()
        signIn(tracker, token("old", "old-refresh"))
        tracker.tokenCipher = object : TrackerTokenCipher by fakeCipher {
            override fun decrypt(stored: String): String? = null
        }

        runBlocking { tracker.isLoggedInFlow.firstOrNull() }

        tracker.isLoggedIn shouldBe false
        tokenPreference.isSet() shouldBe false
        sent.isEmpty() shouldBe true
    }

    @Test
    fun `a cancelled callback consumes the request even if the code arrives later`() {
        val tracker = tracker()
        val request = MangaBakaApi.pendingSignIn.begin()
        runBlocking {
            completeMangaBakaSignIn(tracker, null, request.state)
            completeMangaBakaSignIn(tracker, "late", request.state)
        }
        sent.isEmpty() shouldBe true
        tracker.consumeOAuthState(request.state) shouldBe null
    }

    @Test
    fun `a failed exchange preserves the signed in account`() {
        val tracker = tracker()
        signIn(tracker, token("existing", "existing-refresh"))
        server = { error(it, 400, "{}") }

        runBlocking { tracker.loginWithVerifier("invalid", "test-verifier") }

        tracker.isLoggedIn shouldBe true
        tracker.restoreToken()?.accessToken shouldBe "existing"
        sent.single().isTokenRequest() shouldBe true
    }

    @Test
    fun `an earlier success cannot overwrite a newer sign-in`() = overlappingSignIns(false)

    @Test
    fun `an earlier failure cannot sign out a newer sign-in`() = overlappingSignIns(true)

    private fun overlappingSignIns(failFirst: Boolean) {
        val tracker = tracker()
        val first = MangaBakaApi.pendingSignIn.begin()
        server = { request ->
            if (request.isTokenRequest()) {
                val form = request.body as FormBody
                val fields = (0 until form.size).associate { form.name(it) to form.value(it) }
                val earlier = fields["code"] == "first"
                if (earlier) {
                    // Finish the second callback while the first exchange is still in flight.
                    val second = MangaBakaApi.pendingSignIn.begin()
                    runBlocking {
                        completeMangaBakaSignIn(tracker, "second", second.state)
                    }
                }
                val access = if (earlier) "older" else "newer"
                if (earlier && failFirst) error(request, 400, "{}") else ok(request, """{"access_token":"$access","refresh_token":"rotated","expires_at":4102444800}""")
            } else {
                ok(request, """{"data":{"id":"u-1","rating_steps":1,"nickname":"reader","preferred_username":null}}""")
            }
        }

        runBlocking {
            completeMangaBakaSignIn(tracker, "first", first.state)
            completeMangaBakaSignIn(tracker, "first", first.state)
        }

        val exchanges = sent.filter { it.isTokenRequest() }
        exchanges.size shouldBe 2
        val form = exchanges.first().body as FormBody
        val verifier = form.value((0 until form.size).single { form.name(it) == "code_verifier" })
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())
        java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(digest) shouldBe first.challenge
        tracker.isLoggedIn shouldBe true
        tracker.restoreToken()?.accessToken shouldBe "newer"
    }

    private fun Request.isTokenRequest() = url.encodedPath == "/auth/oauth2/token"

    private fun ok(request: Request, body: String) = response(request, 200, body)

    private fun error(request: Request, code: Int, body: String) = response(request, code, body)

    private fun response(request: Request, code: Int, body: String) = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("status $code")
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()

    private companion object {
        const val MANGABAKA_ID = 11L
    }
}
