package eu.kanade.tachiyomi.extension.util

import exh.recs.evaluation.SourceEvaluationLeftover

// KMK -->
/**
 * Pure stateless helper that decides whether an extension package should be blocked from loading.
 * Extracted so the block decision can be unit-tested without Android or DB dependencies.
 */
object ExtensionLoadSafetyPolicy {

    /**
     * Returns true if [pkgName] must not be loaded into the app process.
     *
     * Checks the static [KnownUnsafeExtensionPackages] list first (compile-time, no DB needed)
     * then the caller-supplied [userBlockedPackages] set (DB-backed, may be empty at startup).
     */
    fun shouldBlock(pkgName: String, userBlockedPackages: Set<String> = emptySet()): Boolean =
        KnownUnsafeExtensionPackages.isKnownUnsafe(pkgName) || pkgName in userBlockedPackages
}

internal data class InstalledExtensionIdentity(
    val packageName: String,
    val signer: String,
    val versionCode: Long,
    val sharedFirstInstallTime: Long?,
    val sharedLastUpdateTime: Long?,
)

internal class ExtensionStartupLoadBlocks(
    private val packages: Set<String>,
    crashLeftovers: List<SourceEvaluationLeftover>,
) {
    private val recovered = crashLeftovers.filter { it.crashInstallUpdatedAt != null }.groupBy { it.packageName }

    fun blocksPackage(packageName: String): Boolean = ExtensionLoadSafetyPolicy.shouldBlock(packageName, packages)

    fun blocksRecoveredInstall(packageName: String, identity: () -> InstalledExtensionIdentity?): Boolean {
        val candidates = recovered[packageName] ?: return false
        val installed = identity() ?: return false
        return candidates.any { it.matchesCrashInstall(installed) }
    }
}
// KMK <--
