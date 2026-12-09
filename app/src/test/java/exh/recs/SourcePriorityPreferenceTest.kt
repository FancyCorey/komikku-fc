package exh.recs

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.domain.source.service.SourcePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.core.common.preference.AndroidPreferenceStore

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30])
class SourcePriorityPreferenceTest {

    @Test
    fun freshProfilesStayAutomaticAfterSavingTheFirstRankedOrder() {
        val store = store("fresh-priority")
        val preferences = SourcePreferences(store)
        assertTrue(preferences.recommendationSourceAutoArrange().get())
        assertFalse(preferences.recommendationSourceAutoArrange().isSet())
        preferences.saveRecommendationSourceOrder("20,10")

        val reopened = SourcePreferences(store)
        assertTrue(reopened.recommendationSourceAutoArrange().get())
        assertEquals("20,10", reopened.recommendationSourceOrder().get())
    }

    @Test
    fun olderManualOrdersAndExplicitlyDisabledAutomaticOrderArePreserved() {
        val store = store("manual-priority")
        val legacy = SourcePreferences(store)
        legacy.recommendationSourceOrder().set("20,10")

        val reopened = SourcePreferences(store)
        assertFalse(reopened.recommendationSourceAutoArrange().get())
        assertEquals("20,10", reopened.recommendationSourceOrder().get())
        reopened.recommendationSourceAutoArrange().set(false)
        reopened.saveRecommendationSourceOrder("")
        assertFalse(SourcePreferences(store).recommendationSourceAutoArrange().get())
    }

    private fun store(name: String): AndroidPreferenceStore {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return AndroidPreferenceStore(context, context.getSharedPreferences(name, Context.MODE_PRIVATE))
    }
}
