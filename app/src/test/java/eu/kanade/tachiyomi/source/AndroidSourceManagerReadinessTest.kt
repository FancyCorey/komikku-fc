package eu.kanade.tachiyomi.source

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.LoadResult
import eu.kanade.tachiyomi.extension.util.ExtensionInstallReceiver
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import exh.source.ExhPreferences
import exh.source.MERGED_SOURCE_ID
import exh.util.FakePreferenceStore
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.unmockkConstructor
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.source.repository.StubSourceRepository
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.source.local.LocalSource
import tachiyomi.source.local.image.LocalCoverManager
import tachiyomi.source.local.io.LocalSourceFileSystem
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class AndroidSourceManagerReadinessTest {
    @Test
    fun firstReadyRegistryContainsInstalledSourcesWithoutAnAsyncProjectionRefresh() {
        val installedSource = mockk<Source> {
            every { id } returns 123_456L
            every { name } returns "Synthetic extension source"
            every { lang } returns "en"
        }
        val extension = mockk<Extension.Installed> {
            every { pkgName } returns "fixture.installed"
            every { sources } returns listOf(installedSource)
        }

        withLoadedSources(listOf(LoadResult.Success(extension))) { sources ->
            assertSame(installedSource, sources.get(installedSource.id))
            assertEquals(
                setOf(LocalSource.ID, MERGED_SOURCE_ID, installedSource.id),
                sources.sources.first().map { it.id }.toSet(),
            )
        }
    }

    @Test
    fun firstReadyRegistryAcceptsAnAuthoritativeEmptyInstall() {
        withLoadedSources(emptyList()) { sources ->
            assertEquals(setOf(LocalSource.ID, MERGED_SOURCE_ID), sources.sources.first().map { it.id }.toSet())
        }
    }

    @Test
    fun aFailedFolderRegistrationLeavesTheMapReadyAndCanRecover() {
        withLoadedSources(emptyList(), failFirstRegistration = true) { sources ->
            assertTrue(sources.isSourceMapReady.value)
        }
    }

    @Test
    fun supersededFolderRegistrationCancelsWithoutWithdrawingTheMap() {
        withLoadedSources(emptyList(), supersedePendingRegistration = true) { sources ->
            assertTrue(sources.isSourceMapReady.value)
        }
    }

    @Test
    fun failedScanReleasesWaitersWithoutPublishingAnEmptyAuthoritativeRegistry() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val failure = IllegalStateException("fixture scan failure")
        val preferences = SourcePreferences(FakePreferenceStore())
        val previousInjekt = Injekt
        mockkObject(ExtensionLoader)
        mockkConstructor(ExtensionInstallReceiver::class)
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton(preferences)
                addSingleton(ExhPreferences(FakePreferenceStore()))
            }
            every { ExtensionLoader.loadExtensions(context) } throws failure
            every { anyConstructed<ExtensionInstallReceiver>().register(context) } returns Unit
            val extensions = ExtensionManager(context, preferences, mockk())
            val sources = AndroidSourceManager(
                context,
                extensions,
                mockk { every { subscribeAll() } returns flowOf(emptyList()) },
            )
            try {
                runBlocking {
                    withTimeout(5_000) {
                        val result = runCatching { extensions.awaitInitialization() }
                        assertEquals(failure.message, result.exceptionOrNull()?.message)
                        val readerFailure = runCatching { sources.awaitInitialization() }.exceptionOrNull()
                        assertTrue(readerFailure is SourceDiscoveryException)
                        assertEquals(failure.message, readerFailure?.cause?.message)
                        assertFalse(sources.isInitialized.value)
                        assertFalse(sources.isSourceMapReady.value)
                        assertFalse(extensions.isInitialized.value)
                        assertFalse(extensions.isPackageDefinitelyAbsent("fixture.extension"))
                        assertTrue(extensions.installedExtensionsForSourceRegistration.toList().isEmpty())
                    }
                }
            } finally {
                stopSourceManager(sources)
                runBlocking { withTimeout(5_000) { extensions.scope.coroutineContext.job.cancelAndJoin() } }
            }
        } finally {
            Injekt = previousInjekt
            unmockkConstructor(ExtensionInstallReceiver::class)
            unmockkObject(ExtensionLoader)
        }
    }

    @Test
    fun packageEventsExitNormallyWhenDiscoveryFails() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val releaseWaiters = CompletableDeferred<Unit>()
        val listener = mockk<ExtensionInstallReceiver.Listener>()
        val receiver = ExtensionInstallReceiver(listener) {
            releaseWaiters.await()
            error("fixture scan failure")
        }
        try {
            val actions = listOf(Intent.ACTION_PACKAGE_ADDED, Intent.ACTION_PACKAGE_REPLACED, Intent.ACTION_PACKAGE_REMOVED)
            for (action in actions) {
                receiver.onReceive(context, Intent(action, Uri.parse("package:fixture.extension")))
            }
            val handlers = receiver.scope.coroutineContext.job.children.toList()
            assertEquals(actions.size, handlers.size)
            val outcomes = handlers.map { job ->
                CompletableDeferred<Throwable?>().also { completed ->
                    job.invokeOnCompletion { completed.complete(it) }
                }
            }
            releaseWaiters.complete(Unit)
            withTimeout(5_000) {
                outcomes.forEach { assertNull(it.await()) }
            }
            verify { listener wasNot Called }
        } finally {
            receiver.scope.coroutineContext.job.cancelAndJoin()
        }
    }

    private fun withLoadedSources(
        loadResults: List<LoadResult>,
        failFirstRegistration: Boolean = false,
        supersedePendingRegistration: Boolean = false,
        verify: suspend (AndroidSourceManager) -> Unit,
    ) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val preferences = SourcePreferences(FakePreferenceStore())
        val folderPreferences = FakePreferenceStore().apply { failWrites = failFirstRegistration }
        val downloadProvider = DownloadProvider(
            context,
            mockk<StorageManager> { every { getDownloadsDirectory() } returns null },
            LibraryPreferences(folderPreferences),
            DownloadPreferences(folderPreferences),
            mockk(),
            folderPreferences,
        )
        val previousInjekt = Injekt
        mockkObject(ExtensionLoader)
        mockkConstructor(ExtensionInstallReceiver::class)
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton(preferences)
                addSingleton(downloadProvider)
                addSingleton(ExhPreferences(FakePreferenceStore()))
                addSingleton<LocalSourceFileSystem>(mockk())
                addSingleton<LocalCoverManager>(mockk())
            }
            val callingThread = Thread.currentThread()
            val scanStarted = CountDownLatch(1)
            val finishScan = CountDownLatch(1)
            every { ExtensionLoader.loadExtensions(context) } answers {
                assertFalse(Thread.currentThread() === callingThread)
                scanStarted.countDown()
                assertTrue(finishScan.await(5, TimeUnit.SECONDS))
                loadResults
            }
            every { anyConstructed<ExtensionInstallReceiver>().register(context) } returns Unit
            val extensions = ExtensionManager(context, preferences, mockk())

            val allowStoredSources = CompletableDeferred<Unit>()
            val cancelledRegistration = CompletableDeferred<Unit>()
            val bothStoredSourceCollectorsStarted = CompletableDeferred<Unit>()
            val storedSourceCollectors = AtomicInteger()
            val repository = mockk<StubSourceRepository> {
                every { subscribeAll() } returns flow {
                    if (storedSourceCollectors.incrementAndGet() == 2) bothStoredSourceCollectorsStarted.complete(Unit)
                    try {
                        allowStoredSources.await()
                        emit(emptyList())
                    } finally {
                        if (!allowStoredSources.isCompleted) cancelledRegistration.complete(Unit)
                    }
                }
                coEvery { getStubSource(any()) } returns null
                coEvery { upsertStubSource(any(), any(), any()) } returns Unit
            }
            val sources = AndroidSourceManager(context, extensions, repository)
            try {
                runBlocking {
                    withTimeout(5_000) {
                        assertTrue(scanStarted.await(5, TimeUnit.SECONDS))
                        assertFalse(extensions.isInitialized.value)
                        assertFalse(sources.isSourceMapReady.value)
                        assertFalse(sources.isInitialized.value)
                        assertNull(downloadProvider.currentSourceFolderRegistration)
                        finishScan.countDown()
                        sources.isSourceMapReady.first { it }
                        assertTrue(extensions.isInitialized.value)
                        val merged = checkNotNull(sources.get(MERGED_SOURCE_ID))
                        assertFalse(sources.isInitialized.value)
                        assertNull(downloadProvider.currentSourceFolderRegistration)
                        assertNull(downloadProvider.cacheSourceDirName(merged))
                        verify(sources)

                        if (supersedePendingRegistration) {
                            bothStoredSourceCollectorsStarted.await()
                            preferences.browseFixtureFailureMode().set("retry-registration")
                            cancelledRegistration.await()
                            assertTrue(sources.isSourceMapReady.value)
                            assertNull(downloadProvider.currentSourceFolderRegistration)
                        }

                        val readySubscriber = async(start = CoroutineStart.UNDISPATCHED) {
                            sources.isInitialized.first { it }
                        }
                        allowStoredSources.complete(Unit)
                        readySubscriber.await()

                        if (failFirstRegistration) {
                            assertTrue(sources.isSourceMapReady.value)
                            assertNull(downloadProvider.currentSourceFolderRegistration)
                            folderPreferences.failWrites = false
                            preferences.browseFixtureFailureMode().set("retry-registration")
                            downloadProvider.sourceFolderRegistration.filterNotNull().first()
                        }
                        assertNotNull(downloadProvider.cacheSourceDirName(merged))
                    }
                }
            } finally {
                finishScan.countDown()
                runBlocking { withTimeout(5_000) { extensions.scope.coroutineContext.job.cancelAndJoin() } }
                stopSourceManager(sources)
            }
        } finally {
            Injekt = previousInjekt
            unmockkConstructor(ExtensionInstallReceiver::class)
            unmockkObject(ExtensionLoader)
        }
    }

    private fun stopSourceManager(sources: AndroidSourceManager) {
        val sourceScope = AndroidSourceManager::class.java.getDeclaredField("scope").apply { isAccessible = true }
        val job = (sourceScope.get(sources) as CoroutineScope).coroutineContext.job
        runBlocking { withTimeout(5_000) { job.cancelAndJoin() } }
    }
}
