package eu.kanade.tachiyomi.extension.api

import android.content.Context
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.extension.interactor.RefreshExtensionStores
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.core.security.SecurityPreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import exh.source.ExhPreferences
import exh.util.FakePreferenceStore
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import io.mockk.verify
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import mihon.domain.extension.model.ChangedExtensionStore
import mihon.domain.extension.model.ExtensionStore
import mihon.domain.extension.model.FetchedExtensions
import mihon.domain.extension.repository.ExtensionStoreRepository
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore.InMemoryPreference
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class ExtensionApiTest {

    private val repository = mockk<ExtensionStoreRepository>()
    private val refreshExtensionStores = mockk<RefreshExtensionStores>()
    private val extensionManager = mockk<ExtensionManager>(relaxUnitFun = true)
    private val sourcePreferences = mockk<SourcePreferences> {
        every { disabledRepos } returns InMemoryPreference("disabled_repos", null, emptySet())
        every { enableSourceBlacklist } returns InMemoryPreference("blacklist", null, true)
    }
    private val context = mockk<Context>()
    private val updateAutomatically = FakePreferenceStore().getBoolean("automatically", false)
    private val basePreferences = mockk<BasePreferences> {
        every { updateExtensionsAutomatically } returns updateAutomatically
        every { extensionInstaller.get() } returns BasePreferences.ExtensionInstaller.PRIVATE
    }

    private lateinit var previousInjekt: InjektScope

    @BeforeEach
    fun setUp() {
        previousInjekt = Injekt
        Injekt = InjektScope(DefaultRegistrar()).apply {
            addSingleton(repository)
            addSingleton(refreshExtensionStores)
            addSingleton(extensionManager)
            addSingleton(sourcePreferences)
            addSingleton(basePreferences)
            addSingleton(ExhPreferences(FakePreferenceStore()))
            addSingleton(mockk<SecurityPreferences>(relaxed = true))
        }
        coEvery { extensionManager.awaitInitialization() } returns Unit
        every { extensionManager.installedExtensionsSnapshot() } returns emptyList()
        coEvery { refreshExtensionStores() } returns emptyList()
        coEvery { repository.fetchExtensions(any()) } returns FetchedExtensions()
    }

    @AfterEach
    fun tearDown() {
        Injekt = previousInjekt
    }

    @Test
    fun `every check fetches the extension list, however recent the last one`() = runTest {
        val api = ExtensionApi()

        api.checkForUpdates(context)
        api.checkForUpdates(context)

        coVerify(exactly = 2) { refreshExtensionStores() }
        coVerify(exactly = 2) { repository.fetchExtensions(any()) }
    }

    @Test
    fun `stores changed by the refresh and by the fetch are both reported`() = runTest {
        val refreshed = ChangedExtensionStore(store("https://example.org/a.pb"), servedName = "A")
        val fetched = ChangedExtensionStore(store("https://example.org/b.pb"), servedName = "B")
        coEvery { refreshExtensionStores() } returns listOf(refreshed)
        coEvery { repository.fetchExtensions(any()) } returns FetchedExtensions(changedStores = listOf(fetched))

        ExtensionApi().checkForUpdates(context)

        coVerify { repository.fetchExtensions(setOf(refreshed.store.indexUrl)) }
        coVerify { extensionManager.warnAboutChangedStores(listOf(refreshed, fetched)) }
    }

    @Test
    fun `automatic updates install what they can and announce only the rest`() = runTest {
        val announced = mutableListOf<List<String>>()
        mockkConstructor(ExtensionUpdateNotifier::class)
        try {
            every { anyConstructed<ExtensionUpdateNotifier>().promptUpdates(capture(announced)) } returns Unit
            // The one on the device can't be updated by the private installer, and one download fails
            val installed = listOf("works", "fails", "breaks", "device").map { installed(it, shared = it == "device") }
            val available = installed.associate { it.name to available(it) }
            every { extensionManager.installedExtensionsSnapshot() } returns installed
            coEvery { repository.fetchExtensions(any()) } returns FetchedExtensions(available.values.toList())
            every { extensionManager.installExtension(available.getValue("works")) } returns
                flowOf(InstallStep.Downloading, InstallStep.Installed)
            every { extensionManager.installExtension(available.getValue("fails")) } returns flowOf(InstallStep.Error)
            every { extensionManager.installExtension(available.getValue("breaks")) } returns
                flow { error("no connection") }

            ExtensionApi().checkForUpdates(context)
            announced shouldBe listOf(listOf("works", "fails", "breaks", "device"))
            verify(exactly = 0) { extensionManager.installExtension(any()) }

            updateAutomatically.set(true)
            ExtensionApi().checkForUpdates(context)
            announced.last() shouldBe listOf("fails", "breaks", "device")
            verify(exactly = 0) { extensionManager.installExtension(available.getValue("device")) }
        } finally {
            unmockkConstructor(ExtensionUpdateNotifier::class)
        }
    }

    private fun installed(id: String, shared: Boolean) = Extension.Installed(
        name = id,
        pkgName = "extension.$id",
        versionName = "1.4.1",
        versionCode = 1,
        libVersion = 1.4,
        lang = "en",
        isNsfw = false,
        signatureHash = "key",
        pkgFactory = null,
        sources = emptyList(),
        icon = null,
        isShared = shared,
    )

    private fun available(installed: Extension.Installed) = Extension.Available(
        name = installed.name,
        pkgName = installed.pkgName,
        versionName = "1.4.2",
        versionCode = 2,
        libVersion = 1.4,
        lang = "en",
        isNsfw = false,
        signatureHash = "key",
        storeName = "store",
        sources = emptyList(),
        apkUrl = "https://example.org/${installed.name}.apk",
        iconUrl = "",
        store = store("https://example.org/a.pb"),
    )

    private fun store(indexUrl: String) = ExtensionStore(
        indexUrl = indexUrl,
        name = indexUrl,
        badgeLabel = indexUrl,
        signingKey = "key",
        contact = ExtensionStore.Contact(website = indexUrl, discord = null),
        isLegacy = false,
        extensionListUrl = null,
    )
}
