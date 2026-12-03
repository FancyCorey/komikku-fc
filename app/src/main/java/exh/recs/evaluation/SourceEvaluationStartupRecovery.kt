package exh.recs.evaluation

import android.app.Application
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import eu.kanade.tachiyomi.extension.util.ExtensionStartupLoadBlocks
import eu.kanade.tachiyomi.extension.util.InstalledExtensionIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.taste.interactor.ClearSourceEvaluationProbeMarker
import tachiyomi.domain.taste.interactor.GetSourceEvaluationProbeMarker
import tachiyomi.domain.taste.interactor.GetSourceEvaluationUnsafeSources
import tachiyomi.domain.taste.interactor.GetUnsafeExtensionPackages
import tachiyomi.domain.taste.interactor.MarkSourceEvaluationUnsafe
import tachiyomi.domain.taste.interactor.UpsertUnsafeExtensionPackage
import tachiyomi.domain.taste.model.SourceEvaluationProbeMarker
import tachiyomi.domain.taste.model.UnsafeExtensionPackage
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK -->
/**
 * Shared crash-recovery helper that runs the probe-marker quarantine check and applies known-unsafe
 * seeds to both the Source Evaluation candidate filter and the package-level extension load
 * quarantine. Designed to be called both at app startup (before the user opens Source Evaluation)
 * and as a safety-net fallback when [SourceEvaluationScreenModel] opens.
 *
 * Ordinary background recovery reports failures. The pre-load path must stop loading on failure.
 */
internal class SourceEvaluationStartupRecovery(
    private val getProbeMarker: GetSourceEvaluationProbeMarker = Injekt.get(),
    private val clearProbeMarker: ClearSourceEvaluationProbeMarker = Injekt.get(),
    private val markUnsafe: MarkSourceEvaluationUnsafe = Injekt.get(),
    private val getUnsafeSources: GetSourceEvaluationUnsafeSources = Injekt.get(),
    private val getUnsafePackages: GetUnsafeExtensionPackages = Injekt.get(),
    private val upsertUnsafePackage: UpsertUnsafeExtensionPackage = Injekt.get(),
    private val extensionManager: ExtensionManager? = null,
    // KMK --> SEC-01 v0.7.16
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val installedIdentity: (String) -> InstalledExtensionIdentity? = {
        val app = Injekt.get<Application>()
        ExtensionLoader.readSharedInstalledIdentity(app, it) ?: ExtensionLoader.readInstalledIdentity(app, it)
    },
    private val probeRecovery: StartupProbeRecoveryGate = processProbeRecovery,
    // KMK <--
) {

    data class Result(
        val markerRecovered: Boolean = false,
        val markerClearedStale: Boolean = false,
        val recoveredExtensionName: String? = null,
        val recoveredPhase: String? = null,
        val seededUnsafeCount: Int = 0,
        val errorMessage: String? = null,
    )

    /**
     * Runs probe-marker recovery and known-unsafe seeding.
     * Safe to call from any coroutine context; never throws.
     */
    suspend fun run(): Result {
        return try {
            val recovered = recoverProbeMarker()
            recovered.copy(seededUnsafeCount = applyKnownUnsafeSeeds(System.currentTimeMillis()))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR) { "KMK SourceEvaluation startup recovery: failed" }
            Result(errorMessage = SourceEvaluationProbeErrorClassifier.classifyToStorageKey(e))
        }
    }

    internal suspend fun prepareToLoad(): ExtensionStartupLoadBlocks {
        recoverProbeMarker()
        return ExtensionStartupLoadBlocks(
            packages = getUnsafePackages.awaitAll().mapTo(mutableSetOf()) { it.pkgName },
            crashLeftovers = SourceEvaluationLeftover.parse(sourcePreferences.sourceEvaluationLeftoverPkg().get()),
        )
    }

    private suspend fun recoverProbeMarker(): Result = probeRecovery.runOnce {
        val now = System.currentTimeMillis()
        when (val decision = SourceEvaluationCrashRecoveryPolicy.decide(getProbeMarker.await(), now)) {
            is SourceEvaluationCrashRecoveryPolicy.Decision.MarkUnsafe -> {
                markUnsafe.await(
                    marker = decision.marker,
                    reason = "Suspected fatal crash (SIGSEGV/stack-overflow) during ${decision.marker.phase} phase",
                    now = now,
                )
                val leftover = installedIdentity(decision.marker.extensionPkgName)
                    ?.takeIf { it.signer == decision.marker.signatureHash }
                if (leftover != null) {
                    val crashInstall = SourceEvaluationCrashRecoveryPolicy.matchesInterruptedTemporaryInstall(decision.marker, leftover)
                    withContext(Dispatchers.IO) {
                        SourceEvaluationLeftover.add(
                            sourcePreferences.sourceEvaluationLeftoverPkg(),
                            SourceEvaluationLeftover(
                                leftover.packageName,
                                leftover.signer,
                                leftover.versionCode,
                                leftover.sharedLastUpdateTime.takeIf { crashInstall },
                            ),
                        )
                    }
                }
                clearProbeMarker.await()
                Result(
                    markerRecovered = true,
                    recoveredExtensionName = decision.marker.extensionName,
                    recoveredPhase = decision.marker.phase,
                )
            }

            is SourceEvaluationCrashRecoveryPolicy.Decision.ClearStale -> {
                clearProbeMarker.await()
                Result(markerClearedStale = true)
            }

            SourceEvaluationCrashRecoveryPolicy.Decision.DoNothing -> Result()
        }
    }

    private suspend fun applyKnownUnsafeSeeds(now: Long): Int {
        // Read existing package-level blocks (skip if already present)
        val existingBlockedPkgs = try {
            getUnsafePackages.awaitAll().map { it.pkgName }.toSet()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR) {
                "KMK SourceEvaluation startup recovery: could not read blocked packages for seed check"
            }
            emptySet()
        }

        // Read existing source-eval unsafe keys (for SE candidate filter seeding)
        val existingUnsafeKeys = try {
            getUnsafeSources.awaitAll().map { it.extensionKey }.toSet()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR) {
                "KMK SourceEvaluation startup recovery: could not read existing unsafe sources for seed check"
            }
            emptySet()
        }

        var seededCount = 0
        for (seed in SourceEvaluationKnownUnsafeSeeds.ALL_SEEDS) {
            // Step 1: Write package-level load block (requires only pkg name, not signature hash)
            if (seed.pkgName !in existingBlockedPkgs) {
                try {
                    upsertUnsafePackage.await(
                        UnsafeExtensionPackage(
                            pkgName = seed.pkgName,
                            extensionName = seed.extensionName,
                            reason = seed.reason,
                            source = "known_seed",
                            removable = true,
                            createdAt = now,
                            updatedAt = now,
                        ),
                    )
                    seededCount++
                    logcat(LogPriority.INFO) {
                        "KMK SourceEvaluation startup recovery: seeded package-level block"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR) {
                        "KMK SourceEvaluation startup recovery: package-level seed failed"
                    }
                }
            } else {
                logcat(LogPriority.DEBUG) {
                    "KMK SourceEvaluation startup recovery: package-level block already present"
                }
            }

            // Step 2: Also write to Source Eval unsafe table if signature hash is available
            val signatureHash = installedIdentity(seed.pkgName)?.signer
                ?: extensionManager?.availableExtensionsFlow?.value?.find { it.pkgName == seed.pkgName }?.signatureHash
            if (signatureHash == null) {
                logcat(LogPriority.INFO) {
                    "KMK SourceEvaluation startup recovery: SE seed skipped" +
                        " — extension not found in installed/available metadata (package-level block still applied)"
                }
                continue
            }

            val extensionKey = "$signatureHash|${seed.pkgName}"
            if (extensionKey in existingUnsafeKeys) {
                logcat(LogPriority.DEBUG) {
                    "KMK SourceEvaluation startup recovery: SE seed already present"
                }
                continue
            }

            try {
                val syntheticMarker = SourceEvaluationProbeMarker(
                    evaluationKey = null,
                    extensionPkgName = seed.pkgName,
                    signatureHash = signatureHash,
                    extensionName = seed.extensionName,
                    sourceId = null,
                    sourceName = null,
                    lang = null,
                    phase = "KnownUnsafeSeed",
                    startedAt = now,
                    updatedAt = now,
                    batchId = null,
                )
                markUnsafe.await(marker = syntheticMarker, reason = seed.reason, now = now)
                logcat(LogPriority.INFO) {
                    "KMK SourceEvaluation startup recovery: SE seeded unsafe"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR) {
                    "KMK SourceEvaluation startup recovery: SE seed failed"
                }
            }
        }
        return seededCount
    }

    private companion object {
        val processProbeRecovery = StartupProbeRecoveryGate()
    }
}

/** Only the process's first successful check may interpret a marker as left by a prior process. */
internal class StartupProbeRecoveryGate {
    private val mutex = Mutex()
    private var checked = false

    suspend fun runOnce(recover: suspend () -> SourceEvaluationStartupRecovery.Result): SourceEvaluationStartupRecovery.Result =
        mutex.withLock {
            if (checked) return@withLock SourceEvaluationStartupRecovery.Result()
            recover().also { checked = true }
        }
}
// KMK <--
