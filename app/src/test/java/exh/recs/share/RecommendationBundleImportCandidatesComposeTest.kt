package exh.recs.share

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.source.Source
import exh.util.EvaluationModeFormatter
import exh.util.FakePreferenceStore
import exh.util.NonUndoableEventJournal
import exh.util.PackageOperationJournal
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import mihon.domain.extension.model.ExtensionStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.manga.interactor.GetManga

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w400dp-h960dp-xxhdpi")
class RecommendationBundleImportCandidatesComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    @After
    fun clearReceipts() {
        NonUndoableEventJournal.clear()
        PackageOperationJournal.clear()
    }

    @Test
    fun secondCandidateOwnsItsActionProgressRetryAndCompletion() {
        val first = candidate("01234567aaaa" + "0".repeat(52), "first")
        val second = candidate("01234567bbbb" + "0".repeat(52), "second")
        val newer = candidate("01234567cccc" + "0".repeat(52), "newer").copy(versionName = "2.0", versionCode = 3L)
        val item = RecommendationBundleItem(
            title = "Fixture manga",
            url = "/fixture",
            sourceId = 71L,
            extensionPkgName = first.pkgName,
        )
        val bundle = RecommendationBundle(
            kmkRecsVersion = "test",
            appVersionName = "test",
            createdAt = 1L,
            title = "Fixture picks",
            bundleType = RecommendationBundleType.TOP_PICKS,
            requiredSources = emptyList(),
            items = listOf(item.copy(extensionSignatureHash = first.signatureHash), item, item),
        )
        val context = mockk<Context>(relaxed = true)
        every { context.contentResolver.openInputStream(any()) } answers {
            Json.encodeToString(bundle).encodeToByteArray().inputStream()
        }
        val cancelledAttempt = MutableStateFlow(InstallStep.Pending)
        val firstAttempt = MutableStateFlow(InstallStep.Pending)
        val secondAttempt = MutableStateFlow(InstallStep.Pending)
        val installed = MutableStateFlow<List<Extension.Installed>>(emptyList())
        val manager = mockk<ExtensionManager>()
        every { manager.availableExtensionsFlow } returns MutableStateFlow(listOf(first, second, newer))
        every { manager.installedExtensionsFlow } returns installed
        every { manager.untrustedExtensionsFlow } returns MutableStateFlow(emptyList())
        every { manager.installExtension(second) } returnsMany listOf(cancelledAttempt, firstAttempt, secondAttempt)
        val getManga = mockk<GetManga>()
        coEvery { getManga.await("/fixture", 71L) } returns null

        val hideNames = mutableStateOf(false)
        val uri = "content://fixture/bundle.json"
        val screen = RecommendationBundleImportScreen(uri)
        compose.setContent {
            val model = remember {
                RecommendationBundleImportScreenModel(
                    uriString = uri,
                    context = context,
                    sourceManager = mockk(),
                    extensionManager = manager,
                    sourcePreferences = SourcePreferences(FakePreferenceStore()),
                    getManga = getManga,
                    networkToLocalManga = mockk(),
                    libraryAdder = mockk(),
                    fileDispatcher = Dispatchers.Main.immediate,
                )
            }
            val state by model.state.collectAsState()
            MaterialTheme {
                (state as? RecommendationBundleImportScreenModel.State.Preview)?.let {
                    screen.PreviewContent(it, model, hideNames.value, PaddingValues())
                }
            }
        }

        // Identical item entries share the same candidate rows. Versions distinguish one row before signer labels are needed.
        compose.onAllNodes(hasText("Signing key 0123 4567 aaaa")).assertCountEquals(1)
        compose.onAllNodes(hasText("Signing key 0123 4567 bbbb")).assertCountEquals(1)
        val firstLabel = "Fixture extension, Test Repo, Version 1, Signing key 0123 4567 aaaa"
        val secondLabel = "Fixture extension, Test Repo, Version 1, Signing key 0123 4567 bbbb"
        compose.onNodeWithContentDescription("Install, $firstLabel").assertIsDisplayed()
        compose.onNodeWithContentDescription("Install, $secondLabel").assertIsDisplayed()
        compose.onNodeWithContentDescription("Install, Fixture extension, Test Repo, Version 2.0").assertIsDisplayed()
        compose.onAllNodes(hasText("Signing key 0123 4567 cccc")).assertCountEquals(0)

        compose.runOnIdle { hideNames.value = true }
        val hiddenSource = EvaluationModeFormatter.sourceLabel(first.pkgName)
        val hiddenRepo = EvaluationModeFormatter.repoLabel(first.store.name)
        val firstOption = "$hiddenSource, $hiddenRepo, Option 1"
        val secondOption = "$hiddenSource, $hiddenRepo, Option 2"
        compose.onNodeWithText("Fixture extension", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Test Repo").assertDoesNotExist()
        compose.onNodeWithText("Signing key", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Version 2.0").assertDoesNotExist()
        compose.onNodeWithContentDescription("Install, $hiddenSource, $hiddenRepo, Option 3").assertIsDisplayed()
        val firstInstall = compose.onNodeWithContentDescription("Install, $firstOption")
        val secondInstall = compose.onNodeWithContentDescription("Install, $secondOption")
        secondInstall.performClick()
        firstInstall.assertIsNotEnabled()
        compose.onNodeWithContentDescription("Installing, $firstOption").assertDoesNotExist()
        val secondProgress = compose.onNodeWithContentDescription("Installing, $secondOption")
        secondProgress.assertIsDisplayed()

        // StateFlows do not complete after a terminal step. Idle returns to Install, not Retry.
        compose.runOnIdle { cancelledAttempt.value = InstallStep.Idle }
        secondInstall.assertIsEnabled().performClick()
        secondProgress.assertIsDisplayed()
        compose.runOnIdle { firstAttempt.value = InstallStep.Error }
        firstInstall.assertIsEnabled()
        compose.onNodeWithContentDescription("Retry, $firstOption").assertDoesNotExist()
        compose.onNodeWithContentDescription("Retry, $secondOption").assertIsEnabled().performClick()

        // Even a sibling providing the exact source ID cannot complete the selected install.
        compose.runOnIdle {
            installed.value = listOf(first.installedWithSource())
            secondAttempt.value = InstallStep.Installed
        }
        val secondRefresh = compose.onNodeWithContentDescription("Refresh, $secondOption")
        secondRefresh.assertIsDisplayed()
        assertEquals(1, NonUndoableEventJournal.snapshot().size)
        assertTrue(PackageOperationJournal.snapshot().isEmpty())

        // The selected signer may already be registered from an older installation.
        compose.runOnIdle { installed.value = listOf(second.installedWithSource().copy(versionCode = second.versionCode - 1)) }
        secondRefresh.assertIsDisplayed()
        assertTrue(PackageOperationJournal.snapshot().isEmpty())
        compose.onAllNodes(hasText("Resolving")).assertCountEquals(0)

        compose.runOnIdle { installed.value = listOf(second.installedWithSource(sourceId = 72L)) }
        compose.onNodeWithText("Installed. The source is still unavailable. Refresh to check again.").assertIsDisplayed()
        repeat(2) {
            secondRefresh.assertIsEnabled().performClick()
            secondRefresh.assertIsEnabled()
            secondInstall.assertDoesNotExist()
        }

        compose.runOnIdle { installed.value = listOf(second.installedWithSource()) }
        secondRefresh.performClick()
        secondRefresh.assertDoesNotExist()
        firstInstall.assertDoesNotExist()
        verify(exactly = 0) { manager.installExtension(first) }
        compose.onAllNodes(hasText("Resolving")).assertCountEquals(3)
        verify(exactly = 3) { manager.installExtension(second) }
        val receipt = PackageOperationJournal.snapshot().single()
        assertEquals(second.signatureHash, receipt.signatureHash)
        assertEquals(second.versionCode, receipt.versionCode)
    }

    private fun candidate(signature: String, artifact: String) = Extension.Available(
        name = "Fixture extension",
        pkgName = "org.example.fixture",
        versionName = "1",
        versionCode = 2L,
        libVersion = 1.5,
        lang = "en",
        isNsfw = false,
        signatureHash = signature,
        storeName = "Test Repo",
        sources = emptyList(),
        apkUrl = "https://example.invalid/$artifact.apk",
        iconUrl = "",
        store = ExtensionStore(
            indexUrl = "https://example.invalid/index.json",
            name = "Test Repo",
            badgeLabel = "Test Repo",
            signingKey = "repo-key",
            contact = ExtensionStore.Contact(website = "", discord = null),
            isLegacy = false,
            extensionListUrl = null,
        ),
    )

    private fun Extension.Available.installedWithSource(sourceId: Long = 71L): Extension.Installed {
        val source = mockk<Source>(relaxed = true)
        every { source.id } returns sourceId
        return Extension.Installed(
            name = name,
            pkgName = pkgName,
            versionName = versionName,
            versionCode = versionCode,
            libVersion = libVersion,
            lang = lang,
            isNsfw = isNsfw,
            signatureHash = signatureHash,
            pkgFactory = null,
            sources = listOf(source),
            icon = null,
            isShared = false,
        )
    }
}
