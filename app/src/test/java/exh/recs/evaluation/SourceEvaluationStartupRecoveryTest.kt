package exh.recs.evaluation

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.util.InstalledExtensionIdentity
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.taste.interactor.ClearSourceEvaluationProbeMarker
import tachiyomi.domain.taste.interactor.GetSourceEvaluationProbeMarker
import tachiyomi.domain.taste.interactor.GetUnsafeExtensionPackages
import tachiyomi.domain.taste.interactor.MarkSourceEvaluationUnsafe
import tachiyomi.domain.taste.interactor.UpsertUnsafeExtensionPackage
import tachiyomi.domain.taste.model.SourceEvaluationProbeMarker
import tachiyomi.domain.taste.model.UnsafeExtensionPackage

// KMK -->
/**
 * Tests the recovery policy and the handoff from installed extension discovery.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SourceEvaluationStartupRecoveryTest {

    private val recentMs = 60 * 60 * 1000L // 1 hour
    private val staleMs = 25 * 60 * 60 * 1000L // 25 hours

    private fun marker(updatedAt: Long) = SourceEvaluationProbeMarker(
        evaluationKey = "test",
        extensionPkgName = "com.example.test",
        signatureHash = "abc123",
        extensionName = "Test Extension",
        sourceId = null,
        sourceName = null,
        lang = "en",
        phase = "ProbingPopular",
        startedAt = updatedAt,
        updatedAt = updatedAt,
        batchId = null,
    )

    @Test
    fun `recent marker triggers MarkUnsafe decision`() {
        val now = System.currentTimeMillis()
        val decision = SourceEvaluationCrashRecoveryPolicy.decide(marker(now - recentMs), now)
        assertTrue(decision is SourceEvaluationCrashRecoveryPolicy.Decision.MarkUnsafe)
    }

    @Test
    fun `stale marker triggers ClearStale decision`() {
        val now = System.currentTimeMillis()
        val decision = SourceEvaluationCrashRecoveryPolicy.decide(marker(now - staleMs), now)
        assertTrue(decision is SourceEvaluationCrashRecoveryPolicy.Decision.ClearStale)
    }

    @Test
    fun `null marker triggers DoNothing decision`() {
        val decision = SourceEvaluationCrashRecoveryPolicy.decide(null, System.currentTimeMillis())
        assertEquals(SourceEvaluationCrashRecoveryPolicy.Decision.DoNothing, decision)
    }

    @Test
    fun `MarkUnsafe decision carries the original marker`() {
        val now = System.currentTimeMillis()
        val m = marker(now - recentMs)
        val decision = SourceEvaluationCrashRecoveryPolicy.decide(m, now)
        val markUnsafe = decision as SourceEvaluationCrashRecoveryPolicy.Decision.MarkUnsafe
        assertEquals("Test Extension", markUnsafe.marker.extensionName)
        assertEquals("ProbingPopular", markUnsafe.marker.phase)
    }

    // Seed-level: verify the DCM seed produces a well-formed synthetic marker
    @Test
    fun `DCM seed pkgName matches extension class package`() {
        val seed = SourceEvaluationKnownUnsafeSeeds.DIGITAL_COMIC_MUSEUM
        assertTrue(seed.pkgName.startsWith("eu.kanade.tachiyomi.extension.en."))
        assertTrue(seed.pkgName.endsWith("digitalcomicmuseum"))
    }

    @Test
    fun `synthetic probe marker from DCM seed has extension-level key format`() {
        val seed = SourceEvaluationKnownUnsafeSeeds.DIGITAL_COMIC_MUSEUM
        val fakeHash = "deadbeef"
        val syntheticMarker = SourceEvaluationProbeMarker(
            evaluationKey = null,
            extensionPkgName = seed.pkgName,
            signatureHash = fakeHash,
            extensionName = seed.extensionName,
            sourceId = null,
            sourceName = null,
            lang = null,
            phase = "KnownUnsafeSeed",
            startedAt = 0L,
            updatedAt = 0L,
            batchId = null,
        )
        assertEquals("$fakeHash|${seed.pkgName}", syntheticMarker.extensionKey)
        assertNull(syntheticMarker.sourceId)
    }

    @Test
    fun `startup recovery result defaults to no recovery`() {
        val result = SourceEvaluationStartupRecovery.Result()
        assertFalse(result.markerRecovered)
        assertFalse(result.markerClearedStale)
        assertEquals(0, result.seededUnsafeCount)
        assertNull(result.errorMessage)
        assertNull(result.recoveredExtensionName)
        assertNull(result.recoveredPhase)
    }

    @Test
    fun `pre-load recovery blocks the exact interrupted install and explicit package entries`() = runTest {
        val now = System.currentTimeMillis()
        val probe = marker(now).copy(evaluationKey = "batch", batchId = "batch", startedAt = now - 100)
        val installed = InstalledExtensionIdentity(probe.extensionPkgName, probe.signatureHash, 42, now - 50, now - 50)
        val getMarker = mockk<GetSourceEvaluationProbeMarker> { coEvery { await() } returns probe }
        val clearMarker = mockk<ClearSourceEvaluationProbeMarker> { coEvery { await() } returns Unit }
        val markUnsafe = mockk<MarkSourceEvaluationUnsafe> { coEvery { await(any(), any(), any()) } returns Unit }
        val explicitBlock = UnsafeExtensionPackage("blocked.pkg", "Blocked", "Manual block", "user_confirmed", true, now, now)
        val getPackages = mockk<GetUnsafeExtensionPackages> { coEvery { awaitAll() } returns listOf(explicitBlock) }
        val writePackage = mockk<UpsertUnsafeExtensionPackage>(relaxed = true)
        val preferences = SourcePreferences(FakePreferenceStore())
        val recovery = SourceEvaluationStartupRecovery(
            getProbeMarker = getMarker,
            clearProbeMarker = clearMarker,
            markUnsafe = markUnsafe,
            getUnsafeSources = mockk(),
            getUnsafePackages = getPackages,
            upsertUnsafePackage = writePackage,
            sourcePreferences = preferences,
            installedIdentity = { installed.takeIf { identity -> identity.packageName == it } },
            probeRecovery = StartupProbeRecoveryGate(),
        )

        val blocks = recovery.prepareToLoad()

        coVerifyOrder {
            getMarker.await()
            markUnsafe.await(probe, any(), any())
            clearMarker.await()
            getPackages.awaitAll()
        }
        coVerify(exactly = 0) { writePackage.await(any()) }
        assertEquals(
            listOf(SourceEvaluationLeftover(installed.packageName, installed.signer, installed.versionCode, now - 50)),
            SourceEvaluationLeftover.parse(preferences.sourceEvaluationLeftoverPkg().get()),
        )
        assertTrue(blocks.blocksPackage(explicitBlock.pkgName))
        assertFalse(blocks.blocksPackage(installed.packageName))
        assertTrue(blocks.blocksRecoveredInstall(installed.packageName) { installed })
        assertFalse(blocks.blocksRecoveredInstall(installed.packageName) { installed.copy(sharedLastUpdateTime = now + 1) })
        assertFalse(blocks.blocksRecoveredInstall(installed.packageName) { installed.copy(versionCode = 43) })

        val liveProbe = probe.copy(extensionPkgName = "live.pkg")
        coEvery { getMarker.await() } returns liveProbe
        coEvery { getPackages.awaitAll() } returns emptyList()
        val refreshed = recovery.prepareToLoad()
        assertFalse(refreshed.blocksPackage(explicitBlock.pkgName))
        assertFalse(refreshed.blocksRecoveredInstall(liveProbe.extensionPkgName) { error("Unexpected APK lookup") })
        coVerify(exactly = 1) { getMarker.await() }
        coVerify(exactly = 1) { clearMarker.await() }
    }

    @Test
    fun `ordinary cleanup or an ambiguous install cannot block extension loading`() {
        val now = System.currentTimeMillis()
        val probe = marker(now).copy(evaluationKey = "batch", batchId = "batch", startedAt = now - 100)
        val installed = InstalledExtensionIdentity(probe.extensionPkgName, probe.signatureHash, 42, now - 50, now - 50)
        val policy = SourceEvaluationCrashRecoveryPolicy

        assertTrue(policy.matchesInterruptedTemporaryInstall(probe.copy(phase = "LoadingSources"), installed))
        assertFalse(policy.matchesInterruptedTemporaryInstall(probe.copy(phase = "Downloading"), installed))
        assertFalse(policy.matchesInterruptedTemporaryInstall(probe.copy(phase = "Cleanup"), installed))
        assertFalse(policy.matchesInterruptedTemporaryInstall(probe.copy(batchId = null), installed))
        assertFalse(policy.matchesInterruptedTemporaryInstall(probe.copy(evaluationKey = "other"), installed))
        assertFalse(policy.matchesInterruptedTemporaryInstall(probe, installed.copy(signer = "other-signer")))
        assertFalse(policy.matchesInterruptedTemporaryInstall(probe, installed.copy(sharedFirstInstallTime = now - 101)))
        assertFalse(policy.matchesInterruptedTemporaryInstall(probe, installed.copy(sharedLastUpdateTime = now - 25)))
        assertFalse(policy.matchesInterruptedTemporaryInstall(probe, installed.copy(sharedLastUpdateTime = now + 1)))
        assertFalse(policy.matchesInterruptedTemporaryInstall(probe, installed.copy(sharedLastUpdateTime = null)))
        assertFalse(SourceEvaluationLeftover(installed.packageName, installed.signer, installed.versionCode).matchesCrashInstall(installed))
    }

    @Test
    fun `package added waits until install confirmation and marker write`() = runTest {
        val identity = InstalledExtensionIdentity("evaluation.pkg", "signer", 42, 10, 10)
        val installResult = CompletableDeferred<Boolean>()
        val markerWrite = CompletableDeferred<Boolean>()
        val install = async {
            TemporaryEvaluationLoadGate.duringInstall(
                identity.packageName,
                identity.signer,
                identity.versionCode,
                install = { installResult.await() },
                installedIdentity = { identity },
                saveLoadMarker = { markerWrite.await() },
            )
        }
        runCurrent()
        val packageAdded = async { TemporaryEvaluationLoadGate.awaitInstallConfirmation(identity) }
        runCurrent()
        assertFalse(packageAdded.isCompleted)
        assertNull(TemporaryEvaluationLoadGate.awaitInstallConfirmation(identity.copy(packageName = "other.pkg")))
        assertNull(TemporaryEvaluationLoadGate.awaitInstallConfirmation(identity.copy(signer = "other-signer")))
        assertNull(TemporaryEvaluationLoadGate.awaitInstallConfirmation(identity.copy(versionCode = 43)))
        installResult.complete(true)
        runCurrent()
        assertFalse(packageAdded.isCompleted)

        markerWrite.complete(true)
        assertEquals(true, packageAdded.await())
        assertEquals(true, install.await())
        assertNull(TemporaryEvaluationLoadGate.awaitInstallConfirmation(identity))
    }

    @Test
    fun `ordinary install failure releases a pending reload without marking a crash`() = runTest {
        val identity = InstalledExtensionIdentity("failed.pkg", "signer", 42, 10, 10)
        val installResult = CompletableDeferred<Boolean>()
        val install = async {
            TemporaryEvaluationLoadGate.duringInstall(
                identity.packageName,
                identity.signer,
                identity.versionCode,
                install = { installResult.await() },
                installedIdentity = { error("Install did not complete") },
                saveLoadMarker = { error("Install did not complete") },
            )
        }
        runCurrent()
        val packageAdded = async { TemporaryEvaluationLoadGate.awaitInstallConfirmation(identity) }
        runCurrent()
        assertFalse(packageAdded.isCompleted)
        installResult.complete(false)
        assertEquals(false, install.await())
        assertEquals(true, packageAdded.await())
        assertNull(TemporaryEvaluationLoadGate.awaitInstallConfirmation(identity))
    }

    @Test
    fun `failed marker write rejects the exact temporary install and exposes it for cleanup`() = runTest {
        val identity = InstalledExtensionIdentity("marker-failed.pkg", "signer", 42, 10, 10)
        val markerWrite = CompletableDeferred<Boolean>()
        val install = async {
            TemporaryEvaluationLoadGate.duringInstall(
                identity.packageName,
                identity.signer,
                identity.versionCode,
                install = { true },
                installedIdentity = { identity },
                saveLoadMarker = { markerWrite.await() },
            )
        }
        runCurrent()
        val packageAdded = async { TemporaryEvaluationLoadGate.awaitInstallConfirmation(identity) }
        runCurrent()
        assertFalse(packageAdded.isCompleted)

        markerWrite.complete(false)
        assertEquals(false, install.await())
        assertEquals(false, packageAdded.await())
        assertEquals(false, TemporaryEvaluationLoadGate.awaitInstallConfirmation(identity))
        assertEquals(identity, TemporaryEvaluationLoadGate.rejectedInstall("marker-failed.pkg", "signer", 42))
        val replacement = identity.copy(sharedFirstInstallTime = 20, sharedLastUpdateTime = 20)
        assertNull(TemporaryEvaluationLoadGate.awaitInstallConfirmation(replacement))
    }

    @Test
    fun `leftover recovery accepts legacy records and matches the exact recorded version`() {
        val (legacy, current) = SourceEvaluationLeftover.parse("legacy.pkg\nmodern.pkg|signer|10")
        assertTrue(legacy.matches("legacy.pkg", "current-signer", 1))
        assertTrue(current.matches("modern.pkg", "signer", 10))
        assertFalse(current.matches("modern.pkg", "signer", 11))
        assertFalse(current.matches("modern.pkg", "other-signer", 10))
    }
}
// KMK <--
