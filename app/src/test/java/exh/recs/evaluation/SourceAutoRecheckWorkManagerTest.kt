package exh.recs.evaluation

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.util.system.workManager
import exh.recs.settings.journalled
import exh.util.FakePreferenceStore
import exh.util.PreferenceUndoJournal
import exh.util.PreferenceUndoService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.interactor.GetSourceEvaluations
import tachiyomi.domain.taste.interactor.GetSourceRecommendationFit
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektModule
import uy.kohesive.injekt.api.InjektRegistrar
import uy.kohesive.injekt.api.addSingletonFactory
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

// KMK --> v0.8.24: the automatic source check carries its Wi-Fi/battery requirements into the check it starts, and turning
// the automatic check off cancels that check but never a manual one. Work is enqueued through the production start/sync
// paths into a test WorkManager whose executor never runs workers, so each request's stored state can be inspected.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class SourceAutoRecheckWorkManagerTest {

    private lateinit var context: Context
    private lateinit var preferences: SourcePreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setMinimumLoggingLevel(android.util.Log.ERROR)
                .setExecutor(Executor { })
                .build(),
        )
        preferences = SourcePreferences(FakePreferenceStore())
    }

    @After
    fun tearDown() {
        context.workManager.cancelAllWork().result.get()
        PreferenceUndoJournal.clear()
    }

    private fun qualityJobs(): List<WorkInfo> =
        context.workManager.getWorkInfosByTag("SourceRecommendationQualityJob").get()

    @Test
    fun `an automatic check runs under the schedule's Wi-Fi and battery requirements`() {
        preferences.recommendationAutoRecheckUnmeteredOnly().set(true)
        preferences.recommendationAutoRecheckBatteryGuard().set(true)

        SourceRecommendationQualityJob.start(
            context,
            SourceEvaluationInstallerPolicy.InstallerMode.CURRENT,
            automaticConstraints = SourceAutoRecheckScheduler.constraints(preferences),
        )

        val job = qualityJobs().single()
        assertTrue(job.tags.contains(SourceRecommendationQualityJob.TAG_AUTOMATIC))
        assertEquals(NetworkType.UNMETERED, job.constraints.requiredNetworkType)
        assertTrue(job.constraints.requiresBatteryNotLow())
    }

    @Test
    fun `an automatic child checks the current preference and resolves fresh targets without staged work`() = runBlocking {
        val evaluations = mockk<GetSourceEvaluations> { coEvery { awaitAll() } returns emptyList() }
        val fits = mockk<GetSourceRecommendationFit> { coEvery { awaitAll() } returns emptyList() }
        val taste = mockk<GetMangaTaste> { coEvery { awaitAll() } returns emptyList() }
        val manager = mockk<ExtensionManager> {
            every { installedExtensionsForSourceRegistration } returns flowOf(emptyList<Extension.Installed>())
        }
        Injekt.importModule(object : InjektModule {
            override fun InjektRegistrar.registerInjectables() {
                addSingletonFactory { preferences }
                addSingletonFactory { evaluations }
                addSingletonFactory { fits }
                addSingletonFactory { taste }
                addSingletonFactory { manager }
            }
        })
        val input = Data.Builder().putBoolean(SourceRecommendationQualityJob.KEY_AUTOMATIC, true).build()
        fun worker() = TestListenableWorkerBuilder.from(context, SourceRecommendationQualityJob::class.java)
            .setInputData(input)
            .build()

        SourceRecommendationQualityJobState.reset()
        preferences.recommendationAutoRecheckEnabled().set(false)
        assertTrue(worker().doWork() is ListenableWorker.Result.Success)
        coVerify(exactly = 0) { evaluations.awaitAll() }

        preferences.recommendationAutoRecheckEnabled().set(true)
        assertTrue(worker().doWork() is ListenableWorker.Result.Success)
        coVerify(exactly = 1) { evaluations.awaitAll() }
        coVerify(exactly = 1) { fits.awaitAll() }
        assertEquals(0L, preferences.recommendationAutoRecheckLastRunMillis().get())
    }

    @Test
    fun `an enabled schedule is restored without resetting an existing periodic job`() = runBlocking {
        preferences.recommendationAutoRecheckEnabled().set(true)
        SourceAutoRecheckScheduler.ensureScheduled(context, preferences)
        val first = context.workManager.getWorkInfosByTag("SourceAutoRecheck").get().single()

        preferences.recommendationAutoRecheckLastRunMillis().set(1L)
        SourceAutoRecheckScheduler.ensureScheduled(context, preferences)
        val current = context.workManager.getWorkInfosByTag("SourceAutoRecheck").get().single()
        val schedule = SourceAutoRecheckScheduler.observeSchedule(context).first()

        assertEquals(first.id, current.id)
        assertEquals(first.nextScheduleTimeMillis, schedule.nextMillis)
    }

    @Test
    fun `a scheduled check retries when a manual evaluation is running`() = runBlocking {
        preferences.recommendationAutoRecheckEnabled().set(true)
        mockkObject(SourceEvaluationJob.Companion)
        try {
            every { SourceEvaluationJob.isRunning(context) } returns true
            val worker = TestListenableWorkerBuilder.from(context, SourceAutoRecheckWorker::class.java).build()

            assertTrue(worker.runScheduledCheck(preferences) is ListenableWorker.Result.Retry)
            assertTrue(qualityJobs().isEmpty())
        } finally {
            unmockkObject(SourceEvaluationJob.Companion)
        }
    }

    @Test
    fun `a queued manual quality check delays the automatic check instead of skipping it`() = runBlocking {
        preferences.recommendationAutoRecheckEnabled().set(true)
        fun worker() = TestListenableWorkerBuilder.from(context, SourceAutoRecheckWorker::class.java).build()

        val workManager = context.workManager
        val manual = OneTimeWorkRequestBuilder<SourceRecommendationQualityJob>()
            .addTag("SourceRecommendationQualityJob")
            .setInitialDelay(1, TimeUnit.HOURS)
            .build()
        // Hold the manual request in the unique slot while the periodic worker tries to use it.
        workManager.enqueueUniqueWork("SourceRecommendationQualityJob:active", ExistingWorkPolicy.KEEP, manual)
            .result.get(15, TimeUnit.SECONDS)
        assertEquals(WorkInfo.State.ENQUEUED, workManager.getWorkInfoById(manual.id).get()?.state)
        assertTrue(worker().runScheduledCheck(preferences) is ListenableWorker.Result.Retry)
        assertTrue(qualityJobs().none { SourceRecommendationQualityJob.TAG_AUTOMATIC in it.tags })

        workManager.cancelWorkById(manual.id).result.get(15, TimeUnit.SECONDS)
        assertTrue(worker().runScheduledCheck(preferences) is ListenableWorker.Result.Success)
        assertTrue(qualityJobs().any { SourceRecommendationQualityJob.TAG_AUTOMATIC in it.tags })
    }

    @Test
    fun `a manual check has no automatic tag or requirements`() {
        SourceRecommendationQualityJob.start(context, SourceEvaluationInstallerPolicy.InstallerMode.CURRENT)

        val job = qualityJobs().single()
        assertFalse(job.tags.contains(SourceRecommendationQualityJob.TAG_AUTOMATIC))
        assertEquals(NetworkType.NOT_REQUIRED, job.constraints.requiredNetworkType)
        assertFalse(job.constraints.requiresBatteryNotLow())
    }

    @Test
    fun `turning the automatic check off cancels the check it started`() {
        SourceRecommendationQualityJob.start(
            context,
            SourceEvaluationInstallerPolicy.InstallerMode.CURRENT,
            automaticConstraints = SourceAutoRecheckScheduler.constraints(preferences),
        )
        preferences.recommendationAutoRecheckEnabled().set(false)

        SourceAutoRecheckScheduler.sync(context, preferences)

        assertEquals(WorkInfo.State.CANCELLED, qualityJobs().single().state)
    }

    @Test
    fun `turning the automatic check off leaves a manual check running`() {
        SourceRecommendationQualityJob.start(context, SourceEvaluationInstallerPolicy.InstallerMode.CURRENT)
        preferences.recommendationAutoRecheckEnabled().set(false)

        SourceAutoRecheckScheduler.sync(context, preferences)

        val state = qualityJobs().single().state
        assertFalse("manual check must not be cancelled, was $state", state == WorkInfo.State.CANCELLED)
    }

    @Test
    fun `undo resynchronizes the scheduled work with the restored network guard`() = runBlocking {
        preferences.recommendationAutoRecheckEnabled().set(true)
        val preference = preferences.recommendationAutoRecheckUnmeteredOnly()
        preference.set(true)
        journalled(preferences, "autoRecheckUnmeteredOnly", preference, false) {
            SourceAutoRecheckScheduler.sync(context, preferences)
        }
        val changed = context.workManager.getWorkInfosByTag("SourceAutoRecheck").get().single()
        assertEquals(NetworkType.CONNECTED, changed.constraints.requiredNetworkType)

        PreferenceUndoService().undo(PreferenceUndoJournal.snapshot().single().id)
        val restored = context.workManager.getWorkInfosByTag("SourceAutoRecheck").get().single()
        assertTrue(preference.get())
        assertEquals(NetworkType.UNMETERED, restored.constraints.requiredNetworkType)
    }
}
// KMK <--
