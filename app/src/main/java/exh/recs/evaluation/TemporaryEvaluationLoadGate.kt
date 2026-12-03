package exh.recs.evaluation

import eu.kanade.tachiyomi.extension.util.InstalledExtensionIdentity
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

/** Coordinates package-added reloads with the confirmed evaluation install and marker write. */
internal object TemporaryEvaluationLoadGate {
    private data class Install(val packageName: String, val signer: String, val versionCode: Long)

    private val pending = ConcurrentHashMap<Install, CompletableDeferred<Boolean>>()
    private val rejected = ConcurrentHashMap<Install, InstalledExtensionIdentity>()

    suspend fun duringInstall(
        packageName: String,
        signer: String,
        versionCode: Long,
        install: suspend () -> Boolean?,
        installedIdentity: () -> InstalledExtensionIdentity?,
        saveLoadMarker: suspend () -> Boolean,
    ): Boolean? {
        val key = Install(packageName, signer, versionCode)
        val finished = CompletableDeferred<Boolean>()
        check(pending.putIfAbsent(key, finished) == null)
        var mayLoad = true
        var identity: InstalledExtensionIdentity? = null
        try {
            val installed = install()
            if (installed != true) return installed

            mayLoad = false
            identity = installedIdentity()
            mayLoad = saveLoadMarker()
            if (mayLoad && identity != null) rejected.remove(key, identity)
            return mayLoad
        } finally {
            if (!mayLoad && identity != null) rejected[key] = identity
            finished.complete(mayLoad)
            pending.remove(key, finished)
        }
    }

    /** Null means no wait was needed. False denies this evaluation install. */
    suspend fun awaitInstallConfirmation(identity: InstalledExtensionIdentity): Boolean? {
        val key = Install(identity.packageName, identity.signer, identity.versionCode)
        val finished = pending[key]
        if (finished != null && !finished.await()) return false
        if (rejected[key] == identity) return false
        return if (finished != null) true else null
    }

    fun rejectedInstall(packageName: String, signer: String, versionCode: Long?): InstalledExtensionIdentity? =
        versionCode?.let { rejected[Install(packageName, signer, it)] }
}
