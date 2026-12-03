package exh.recs.evaluation

import eu.kanade.tachiyomi.extension.util.InstalledExtensionIdentity
import tachiyomi.domain.taste.model.SourceEvaluationProbeMarker

// KMK -->
object SourceEvaluationCrashRecoveryPolicy {

    private const val STALE_THRESHOLD_MS = 24 * 60 * 60 * 1000L // 24 hours

    sealed interface Decision {
        /** Marker exists and is recent — mark the extension unsafe. */
        data class MarkUnsafe(val marker: SourceEvaluationProbeMarker) : Decision

        /** Marker exists but is stale (> 24h old) — clear without marking unsafe. */
        data class ClearStale(val marker: SourceEvaluationProbeMarker) : Decision

        /** No marker found — nothing to do. */
        object DoNothing : Decision
    }

    /**
     * A completed or failed run can leave a Cleanup marker without a crash. Only an
     * interrupted phase after the temporary install succeeded can block that install.
     * Android's first-install time excludes pre-existing packages and its update time
     * prevents this recovery from blocking a replacement made after the interrupted probe.
     */
    internal fun matchesInterruptedTemporaryInstall(
        marker: SourceEvaluationProbeMarker,
        installed: InstalledExtensionIdentity,
    ): Boolean {
        val firstInstall = installed.sharedFirstInstallTime ?: return false
        val lastUpdate = installed.sharedLastUpdateTime ?: return false
        val probing = when (marker.phase) {
            "LoadingSources", "ProbingPopular", "ProbingLatest", "ProbingSearch" -> true
            else -> false
        }
        return probing && !marker.batchId.isNullOrBlank() && marker.evaluationKey == marker.batchId &&
            installed.packageName == marker.extensionPkgName && installed.signer == marker.signatureHash &&
            firstInstall > 0L && firstInstall == lastUpdate && firstInstall in marker.startedAt..marker.updatedAt
    }

    fun decide(marker: SourceEvaluationProbeMarker?, now: Long): Decision {
        marker ?: return Decision.DoNothing
        return if (now - marker.updatedAt < STALE_THRESHOLD_MS) {
            Decision.MarkUnsafe(marker)
        } else {
            Decision.ClearStale(marker)
        }
    }
}
// KMK <--
