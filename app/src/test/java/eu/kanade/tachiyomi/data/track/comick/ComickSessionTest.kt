package eu.kanade.tachiyomi.data.track.comick

import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.data.track.TrackerTokenCipher
import eu.kanade.tachiyomi.data.track.comick.dto.ComickOAuth
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.ui.setting.track.completeComickSignIn
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.FormBody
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

// KMK: Comick sign-in follows comick.dev/docs/refresh-and-disconnect: an encrypted token, one refresh at a time, a
// refused refresh signs out instead of retrying, one refresh and one retry after a 401, and revoke on sign-out.
class ComickSessionTest {

    private val usernamePreference = InMemoryPreference("pref_mangasync_username_12", null, "")
    private val passwordPreference = InMemoryPreference("pref_mangasync_password_12", null, "")
    private val tokenPreference = InMemoryPreference("track_token_12", null, "")
    private val trackPreferences = mockk<TrackPreferences> {
        every { trackUsername(any()) } returns usernamePreference
        every { trackPassword(any()) } returns passwordPreference
        every { trackToken(any()) } returns tokenPreference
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

    private suspend fun Comick.login(code: String) = loginWithVerifier(code, "test-verifier")

    private fun tracker() = Comick(COMICK_ID).also { it.tokenCipher = fakeCipher }

    private fun token(access: String, refresh: String, expiresIn: Long = 900) =
        ComickOAuth(access, System.currentTimeMillis() / 1000 + expiresIn, refresh, ComickApi.SCOPES)

    private fun tokenJson(access: String, refresh: String) =
        """{"access_token":"$access","refresh_token":"$refresh","expires_at":${System.currentTimeMillis() / 1000 + 900},"scope":"${ComickApi.SCOPES}","token_type":"Bearer"}"""

    private fun signIn(tracker: Comick, oauth: ComickOAuth) {
        usernamePreference.set("reader")
        passwordPreference.set(Comick.SIGNED_IN_MARKER)
        tracker.saveToken(oauth)
    }

    private fun client(tracker: Comick) =
        network.newBuilder().apply { interceptors().add(0, ComickInterceptor(tracker)) }.build()

    private fun library() = Request.Builder().url("https://api.comick.dev/integrations/v1/me/library/abcdEFGH").build()

    @Test
    fun `rate limited library requests respect retry after without signing out`() {
        val tracker = tracker()
        signIn(tracker, token("access", "refresh"))
        val client = client(tracker)
        server = { error(it, 429, "{}").newBuilder().header("Retry-After", "120").build() }
        client.newCall(library()).execute().use { it.code shouldBe 429 }
        assertThrows(IOException::class.java) { client.newCall(library()).execute() }
        sent.size shouldBe 1
        tracker.isLoggedIn shouldBe true
    }

    @Test
    fun `the documented relative expiry becomes a fixed expiry on disk`() {
        val body = """{"access_token":"a","refresh_token":"r","scope":"${ComickApi.SCOPES}","expires_in":900}"""
        val tracker = tracker()
        tracker.saveToken(ComickOAuth.decode(json, body, now = 100))
        tracker.restoreToken()?.expiresAt shouldBe 1000L
        assertThrows(ComickMissingScopesException::class.java) {
            ComickOAuth.decode(json, body.replace("\"r\"", "\"\""))
        }
    }

    @Test
    fun `a lost refresh response cannot replay a potentially spent token`() {
        val tracker = tracker()
        signIn(tracker, token("expired", "refresh-1", expiresIn = -10))
        val client = client(tracker)
        server = { throw IOException("lost response") }
        repeat(2) {
            assertThrows(IOException::class.java) { client.newCall(library()).execute() }
        }
        sent.count { it.isTokenRequest() } shouldBe 1
        tracker.isLoggedIn shouldBe false
    }

    @Test
    fun `token is saved encrypted`() {
        val tracker = tracker()
        val oauth = token("access-1", "refresh-1")

        tracker.saveToken(oauth)

        tokenPreference.get() shouldStartWith TrackerTokenCipher.PREFIX
        assertFalse(tokenPreference.get().contains("access-1"))
        assertFalse(tokenPreference.get().contains("refresh-1"))
        tracker.restoreToken() shouldBe oauth
    }

    @Test
    fun `refused refresh signs out instead of retrying`() {
        val tracker = tracker()
        signIn(tracker, token("expired", "spent-refresh", expiresIn = -10))
        server = { request ->
            if (request.isTokenRequest()) error(request, 400, """{"error":"invalid_grant"}""") else ok(request, "{}")
        }

        assertThrows(ComickSignInExpired::class.java) { client(tracker).newCall(library()).execute() }

        tracker.isLoggedIn shouldBe false
        tokenPreference.get() shouldBe ""
        sent.count { it.isTokenRequest() } shouldBe 1
        sent.count { !it.isTokenRequest() } shouldBe 0
    }

    @Test
    fun `a temporary 503 keeps the sign-in`() {
        val tracker = tracker()
        signIn(tracker, token("expired", "refresh-1", expiresIn = -10))
        server = { request ->
            if (request.isTokenRequest()) error(request, 503, "{}") else ok(request, "{}")
        }

        assertThrows(IOException::class.java) { client(tracker).newCall(library()).execute() }

        sent.count { it.isTokenRequest() } shouldBe 1
        tracker.isLoggedIn shouldBe true
        tracker.restoreToken()?.refreshToken shouldBe "refresh-1"
    }

    @Test
    fun `an expired token is refreshed once and the rotated tokens replace the old ones`() {
        val tracker = tracker()
        signIn(tracker, token("expired", "refresh-1", expiresIn = -10))
        server = { request ->
            if (request.isTokenRequest()) ok(request, tokenJson("access-2", "refresh-2")) else ok(request, "{}")
        }
        val client = client(tracker)

        client.newCall(library()).execute().use { it.code shouldBe 200 }
        client.newCall(library()).execute().use { it.code shouldBe 200 }

        sent.count { it.isTokenRequest() } shouldBe 1
        val refresh = sent.single { it.isTokenRequest() }.form()
        refresh["grant_type"] shouldBe "refresh_token"
        refresh["refresh_token"] shouldBe "refresh-1"
        refresh["resource"] shouldBe "https://api.comick.dev/integrations/v1"
        sent.filter { !it.isTokenRequest() }.map { it.header("Authorization") }
            .toSet() shouldBe setOf("Bearer access-2")
        tracker.restoreToken()?.refreshToken shouldBe "refresh-2"
    }

    @Test
    fun `401 before expiry refreshes once and retries once`() {
        val tracker = tracker()
        signIn(tracker, token("revoked-access", "refresh-1"))
        server = { request ->
            when {
                request.isTokenRequest() -> ok(request, tokenJson("access-2", "refresh-2"))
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
            if (request.isTokenRequest()) ok(request, tokenJson("access-2", "refresh-2")) else error(request, 401, "{}")
        }

        assertThrows(ComickSignInExpired::class.java) { client(tracker).newCall(library()).execute() }

        tracker.isLoggedIn shouldBe false
        sent.count { !it.isTokenRequest() } shouldBe 2
    }

    @Test
    fun `sign-out revokes both credentials`() {
        val tracker = tracker()
        signIn(tracker, token("access-1", "refresh-to-revoke"))

        tracker.logout()

        tracker.isLoggedIn shouldBe false
        tokenPreference.get() shouldBe ""
        val deadline = System.currentTimeMillis() + 5_000
        while (sent.count { it.isRevokeRequest() } < 2 && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
        }
        val revoked = sent.filter { it.isRevokeRequest() }.map { it.form() }
        revoked.associate { it["token_type_hint"] to it["token"] } shouldBe mapOf(
            "refresh_token" to "refresh-to-revoke",
            "access_token" to "access-1",
        )
    }

    @Test
    fun `a token the device can't encrypt is never stored and signs out`() {
        val tracker = Comick(COMICK_ID).also {
            it.tokenCipher = object : TrackerTokenCipher {
                override fun encrypt(plain: String): String? = null
                override fun decrypt(stored: String): String? = null
            }
        }
        usernamePreference.set("reader")
        passwordPreference.set(Comick.SIGNED_IN_MARKER)

        tracker.saveToken(token("access-1", "refresh-1")) shouldBe false

        tokenPreference.get() shouldBe ""
        tracker.isLoggedIn shouldBe false
    }

    @Test
    fun `a refresh that finishes after sign-out revokes its new token`() {
        val tracker = tracker()
        signIn(tracker, token("expired", "refresh-1", expiresIn = -10))
        val interceptor = ComickInterceptor(tracker)
        server = { request ->
            if (request.isTokenRequest()) {
                interceptor.startSession(null)
                ok(request, tokenJson("access-2", "refresh-2"))
            } else {
                ok(request, "{}")
            }
        }
        val client = network.newBuilder().apply { interceptors().add(0, interceptor) }.build()

        assertThrows(IOException::class.java) { client.newCall(library()).execute() }

        tokenPreference.get() shouldBe ""
        sent.count { !it.isTokenRequest() && !it.isRevokeRequest() } shouldBe 0
        sent.filter { it.isRevokeRequest() }.map { it.form()["token"] } shouldBe listOf("refresh-2", "access-2")
    }

    @Test
    fun `a request from a previous account never runs as the new account`() {
        val tracker = tracker()
        signIn(tracker, token("access-a", "refresh-a"))
        val interceptor = ComickInterceptor(tracker)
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
    fun `sign-in saves the account name and keeps the token only encrypted`() {
        val tracker = tracker()
        server = { request ->
            when {
                request.isTokenRequest() -> ok(request, tokenJson("access-1", "refresh-1"))
                request.url.encodedPath == "/integrations/v1/me" -> ok(request, """{"id":"u-1","username":"reader"}""")
                else -> ok(request, "{}")
            }
        }

        runBlocking { tracker.login("code-1") }

        tracker.isLoggedIn shouldBe true
        usernamePreference.get() shouldBe "reader"
        passwordPreference.get() shouldBe Comick.SIGNED_IN_MARKER
        assertFalse(tokenPreference.get().contains("access-1"))
        tracker.restoreToken()?.accessToken shouldBe "access-1"
        val exchange = sent.single { it.isTokenRequest() }.form()
        exchange["grant_type"] shouldBe "authorization_code"
        exchange["redirect_uri"] shouldBe ComickApi.REDIRECT_URI
        exchange["resource"] shouldBe "https://api.comick.dev/integrations/v1"
        sent.count { it.url.encodedPath == "/integrations/v1/me" } shouldBe 1
    }

    @Test
    fun `sign-in without library write permission is refused with a reason`() {
        val tracker = tracker()
        server = { request ->
            ok(
                request,
                """{"access_token":"a","refresh_token":"r","expires_at":${System.currentTimeMillis() / 1000 + 900},"scope":"library:read offline_access"}""",
            )
        }

        val error = assertThrows(ComickMissingScopesException::class.java) { runBlocking { tracker.login("code-1") } }

        error.message shouldBe "Comick: allow Komikku to change your library, then sign in again"
        tracker.isLoggedIn shouldBe false
        tokenPreference.get() shouldBe ""
    }

    @Test
    fun `sign-in without ongoing access is refused with a reason`() {
        val tracker = tracker()
        server = { request ->
            ok(
                request,
                """{"access_token":"a","expires_at":${System.currentTimeMillis() / 1000 + 900},"scope":"library:read library:write"}""",
            )
        }

        val error = assertThrows(ComickMissingScopesException::class.java) { runBlocking { tracker.login("code-1") } }

        error.message shouldBe "Comick: allow Komikku to stay connected, then sign in again"
        tracker.isLoggedIn shouldBe false
    }

    @Test
    fun `a failed sign-in leaves Comick signed out without an error`() {
        val tracker = tracker()
        server = { request -> error(request, 400, """{"error":"invalid_grant"}""") }

        runBlocking { tracker.login("code-1") }

        tracker.isLoggedIn shouldBe false
        tokenPreference.get() shouldBe ""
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
        val request = ComickApi.pendingSignIn.begin()
        runBlocking {
            completeComickSignIn(tracker, null, request.state)
            completeComickSignIn(tracker, "late", request.state)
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
        val first = ComickApi.pendingSignIn.begin()
        server = { request ->
            if (request.isTokenRequest()) {
                val form = request.body as FormBody
                val fields = (0 until form.size).associate { form.name(it) to form.value(it) }
                val earlier = fields["code"] == "first"
                if (earlier) {
                    // Finish the second callback while the first exchange is still in flight.
                    val second = ComickApi.pendingSignIn.begin()
                    runBlocking {
                        completeComickSignIn(tracker, "second", second.state)
                    }
                }
                val access = if (earlier) "older" else "newer"
                if (earlier && failFirst) error(request, 400, "{}") else ok(request, tokenJson(access, "rotated"))
            } else {
                ok(request, """{"id":"u-1","username":"reader"}""")
            }
        }

        runBlocking {
            completeComickSignIn(tracker, "first", first.state)
            completeComickSignIn(tracker, "first", first.state)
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

    private fun Request.isTokenRequest() = url.encodedPath == "/api/auth/oauth2/token"

    private fun Request.isRevokeRequest() = url.encodedPath == "/api/auth/oauth2/revoke"

    private fun Request.form(): Map<String, String> {
        val form = body as FormBody
        return (0 until form.size).associate { form.name(it) to form.value(it) }
    }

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
        const val COMICK_ID = 12L
    }
}
