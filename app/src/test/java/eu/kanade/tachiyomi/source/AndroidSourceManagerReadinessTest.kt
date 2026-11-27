package eu.kanade.tachiyomi.source

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import eu.kanade.domain.source.service.SourcePreferences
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tachiyomi.domain.source.repository.StubSourceRepository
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
        val previousInjekt = Injekt
        mockkObject(ExtensionLoader)
        mockkConstructor(ExtensionInstallReceiver::class)
        try {
            Injekt = InjektScope(DefaultRegistrar()).apply {
                addSingleton(preferences)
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

            val repository = mockk<StubSourceRepository> {
                every { subscribeAll() } returns emptyFlow()
                coEvery { getStubSource(any()) } returns null
                coEvery { upsertStubSource(any(), any(), any()) } returns Unit
            }
            val sources = AndroidSourceManager(context, extensions, repository)
            try {
                runBlocking {
                    withTimeout(5_000) {
                        sources.isInitialized.first { it }
                        verify(sources)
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
