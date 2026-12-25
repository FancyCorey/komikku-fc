package eu.kanade.tachiyomi.data.track.comick

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class ComickAuthUrlTest {

    // Without the approval page, a second sign-in stops at "ComicK needs a reload" in the browser.
    @Test
    fun everySignInAsksForTheApprovalPageWithItsOwnRequest() {
        val first = ComickApi.authUrl()
        val second = ComickApi.authUrl()

        listOf(first, second).forEach {
            assertEquals("https://comick.dev/api/auth/oauth2/authorize", it.toString().substringBefore('?'))
            assertEquals(listOf("consent"), it.getQueryParameters("prompt"))
            assertEquals(ComickApi.SCOPES, it.getQueryParameter("scope"))
            assertEquals(ComickApi.REDIRECT_URI, it.getQueryParameter("redirect_uri"))
            assertEquals("S256", it.getQueryParameter("code_challenge_method"))
        }
        assertNotEquals(first.getQueryParameter("state"), second.getQueryParameter("state"))
    }
}
