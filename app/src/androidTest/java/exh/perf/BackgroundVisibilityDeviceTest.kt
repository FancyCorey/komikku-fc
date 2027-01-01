package exh.perf

import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil3.SingletonImageLoader
import eu.kanade.tachiyomi.ui.main.MainActivity
import exh.recs.ForYouVisibility
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackgroundVisibilityDeviceTest {
    @Test
    fun stoppedAppShrinksCacheAndDefersNewFeedWork() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val gate = ForYouVisibility.process
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            val cache = checkNotNull(SingletonImageLoader.get(instrumentation.targetContext).memoryCache)
            val full = cache.maxSize
            assertTrue(full > 0 && gate.isVisible)
            repeat(2) {
                // Moving to CREATED launches an empty test activity that can keep the process visible.
                activity.onActivity { assertTrue(it.moveTaskToBack(true)) }
                waitFor({ "visible=${gate.isVisible}, limit=${cache.maxSize}, full=$full" }) { !gate.isVisible && cache.maxSize <= full / 4 + 1 }
                val reduced = cache.maxSize
                runBlocking {
                    var starts = 0
                    val job = launch(start = CoroutineStart.UNDISPATCHED) {
                        gate.withVisibleSlot(Semaphore(1)) { starts++ }
                    }
                    assertEquals(0, starts)
                    val component = "${instrumentation.targetContext.packageName}/${MainActivity::class.java.name}"
                    val command = "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $component"
                    ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use {
                        it.readBytes()
                    }
                    withTimeout(30000L) { job.join() }
                    assertEquals(1, starts)
                }
                waitFor({ "visible=${gate.isVisible}, limit=${cache.maxSize}, full=$full" }) { gate.isVisible && cache.maxSize == full }
                instrumentation.sendStatus(0, Bundle().apply { putString("cache", "$full -> $reduced -> ${cache.maxSize}") })
            }
        }
    }

    private fun waitFor(details: () -> String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 30000
        while (!condition() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(50)
        assertTrue(details(), condition())
    }
}
