package eu.kanade.tachiyomi.extension.api

import android.content.Context
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.extension.interactor.RefreshExtensionStores
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.extension.model.findAvailable
import eu.kanade.tachiyomi.extension.model.isOutdatedComparedTo
import eu.kanade.tachiyomi.extension.util.SilentExtensionUpdates
import exh.source.BlacklistedSources
import exh.source.ExhPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import mihon.domain.extension.model.FetchedExtensions
import mihon.domain.extension.repository.ExtensionStoreRepository
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.minutes

internal class ExtensionApi {

    private val repository: ExtensionStoreRepository by injectLazy()

    // KMK -->
    private val refreshExtensionStores: RefreshExtensionStores by injectLazy()
    private val extensionManager: ExtensionManager by injectLazy()
    private val basePreferences: BasePreferences by injectLazy()
    // KMK <--

    // SY -->
    private val sourcePreferences: SourcePreferences by injectLazy()
    // SY <--

    // KMK -->
    suspend fun findExtensions(excludedUrls: Set<String> = emptySet()): FetchedExtensions {
        // KMK <--
        // KMK -->
        val disabledRepos = sourcePreferences.disabledRepos.get()
        // KMK <--
        return withIOContext {
            repository.fetchExtensions(
                // KMK -->
                disabledRepos + excludedUrls,
                // KMK <--
            )
        }
    }

    suspend fun checkForUpdates(context: Context) {
        // KMK -->
        extensionManager.awaitInitialization()
        val changedStores = refreshExtensionStores().toMutableList()
        // KMK <--

        val rejectedUrls = changedStores.mapTo(mutableSetOf()) { it.store.indexUrl }
        val extensions = findExtensions(rejectedUrls)
            .also { changedStores += it.changedStores }
            .extensions
        extensionManager.warnAboutChangedStores(changedStores)
        // KMK <--

        // SY -->
        val blacklistEnabled = sourcePreferences.enableSourceBlacklist.get()
        // SY <--

        val installedExtensions = extensionManager.installedExtensionsSnapshot()
            .filterNot { it.isBlacklisted(blacklistEnabled) }

        val extensionsWithUpdate = mutableListOf</* KMK --> */Pair<Extension.Installed, Extension.Available>/* KMK <-- */>()
        for (installedExt in installedExtensions) {
            // KMK -->
            // Match on package name and signing key: other stores can publish the same package name
            val availableExt = installedExt.findAvailable(extensions) ?: continue
            val hasUpdate = installedExt.isOutdatedComparedTo(availableExt)
            // KMK <--
            if (hasUpdate) {
                extensionsWithUpdate.add(installedExt /* KMK --> */ to availableExt /* KMK <-- */)
            }
        }

        // KMK -->
        if (extensionsWithUpdate.isEmpty()) return
        if (!basePreferences.updateExtensionsAutomatically.get()) {
            ExtensionUpdateNotifier(context).promptUpdates(extensionsWithUpdate.map { it.first.name })
            return
        }
        // The app was closed and opened again while the updates are still installing
        if (!updating.compareAndSet(false, true)) return
        try {
            // Closing the app's window doesn't stop an update half way
            withContext(Dispatchers.IO + NonCancellable) {
                // What can't be updated without asking, or fails, is left for the notification
                val remaining = extensionsWithUpdate.filterNot { (installed, available) ->
                    updateSilently(context, installed, available)
                }
                if (remaining.isNotEmpty()) {
                    ExtensionUpdateNotifier(context).promptUpdates(remaining.map { it.first.name })
                }
            }
        } finally {
            updating.set(false)
        }
        // KMK <--
    }

    // KMK -->
    private suspend fun updateSilently(
        context: Context,
        installed: Extension.Installed,
        available: Extension.Available,
    ): Boolean {
        if (!SilentExtensionUpdates(context).canUpdate(installed, basePreferences.extensionInstaller.get())) return false
        return try {
            val result = withTimeoutOrNull(UPDATE_TIMEOUT) {
                extensionManager.installExtension(available).firstOrNull { it.isCompleted() }
            }
            result == InstallStep.Installed
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Automatic extension update failed" }
            false
        }
    }

    private companion object {
        val UPDATE_TIMEOUT = 2.minutes
        val updating = AtomicBoolean(false)
    }
    // KMK <--

    // SY -->
    private fun Extension.isBlacklisted(
        blacklistEnabled: Boolean = sourcePreferences.enableSourceBlacklist.get(),
        // KMK -->
        isHentaiEnabled: Boolean = Injekt.get<ExhPreferences>().isHentaiEnabled.get(),
        // KMK <--
    ): Boolean {
        return pkgName in BlacklistedSources.BLACKLISTED_EXTENSIONS &&
            blacklistEnabled &&
            // KMK -->
            isHentaiEnabled
        // KMK <--
    }
    // SY <--
}
