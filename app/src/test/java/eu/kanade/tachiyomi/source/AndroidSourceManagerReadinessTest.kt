package eu.kanade.tachiyomi.source

import android.app.Application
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
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.unmockkConstructor
import io.mockk.unmockkObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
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

    private fun withLoadedSources(
        loadResults: List<LoadResult>,
        verify: suspend (AndroidSourceManager) -> Unit,
    ) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val preferences = SourcePreferences(FakePreferenceStore())
        val folderPreferences = FakePreferenceStore()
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
            every { ExtensionLoader.loadExtensions(context) } returns loadResults
            every { anyConstructed<ExtensionInstallReceiver>().register(context) } returns Unit
            val extensions = ExtensionManager(context, preferences, mockk())
            assertTrue(extensions.isInitialized.value)
            // Freeze the lazy projection before its first collector to model delayed dispatch deterministically.
            extensions.scope.cancel()

            val allowStoredSources = CompletableDeferred<Unit>()
            val repository = mockk<StubSourceRepository> {
                every { subscribeAll() } returns flow {
                    allowStoredSources.await()
                    emit(emptyList())
                }
                coEvery { getStubSource(any()) } returns null
                coEvery { upsertStubSource(any(), any(), any()) } returns Unit
            }
            val sources = AndroidSourceManager(context, extensions, repository)
            try {
                runBlocking {
                    withTimeout(5_000) {
                        val merged = sources.sources.first { registry ->
                            registry.any { it.id == MERGED_SOURCE_ID }
                        }.single { it.id == MERGED_SOURCE_ID }
                        assertFalse(sources.isInitialized.value)
                        assertNull(downloadProvider.cacheSourceDirName(merged))

                        val readySubscriber = async(start = CoroutineStart.UNDISPATCHED) {
                            sources.isInitialized.first { it }
                            assertNotNull(downloadProvider.cacheSourceDirName(merged))
                            verify(sources)
                        }
                        // A real empty query emits a snapshot. The readiness waiter is already subscribed.
                        allowStoredSources.complete(Unit)
                        readySubscriber.await()
                    }
                }
            } finally {
                val sourceScope = AndroidSourceManager::class.java.getDeclaredField("scope").apply { isAccessible = true }
                val job = (sourceScope.get(sources) as CoroutineScope).coroutineContext.job
                runBlocking { withTimeout(5_000) { job.cancelAndJoin() } }
            }
        } finally {
            Injekt = previousInjekt
            unmockkConstructor(ExtensionInstallReceiver::class)
            unmockkObject(ExtensionLoader)
        }
    }
}
