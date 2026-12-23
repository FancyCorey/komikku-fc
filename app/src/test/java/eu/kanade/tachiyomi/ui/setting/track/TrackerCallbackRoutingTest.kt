package eu.kanade.tachiyomi.ui.setting.track

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.track.comick.ComickApi
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30, 35])
class TrackerCallbackRoutingTest {
    @Test
    fun routesNativeAndLegacyCallbacksToExportedTrackerActivity() {
        assertTrue(routes("${ComickApi.REDIRECT_URI}?code=test&state=sample"))
        assertTrue(routes("${ComickApi.REDIRECT_URI}?error=access_denied&state=sample"))
        assertTrue(routes("komikku://mangabaka-auth?code=test&state=sample"))
        assertTrue(routes("mihon://anilist-auth#access_token=test"))
    }

    @Test
    fun rejectsOtherBuildsAndUnregisteredCallbacks() {
        val otherBuild = if (BuildConfig.APPLICATION_ID == "app.komikku.dev") "app.komikku.kmk" else "app.komikku.dev"
        assertFalse(routes("$otherBuild:/comick-auth?code=test"))
        assertFalse(routes("${BuildConfig.APPLICATION_ID}://comick-auth?code=test"))
        assertFalse(routes("${BuildConfig.APPLICATION_ID}:/other?code=test"))
        assertFalse(routes("komikku://comick-auth?code=test"))
    }

    @Suppress("DEPRECATION")
    private fun routes(url: String): Boolean {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(app.packageName)
        return app.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).any {
            it.activityInfo.exported && it.activityInfo.name == TrackLoginActivity::class.java.name
        }
    }
}
