package eu.kanade.tachiyomi.extension

import android.content.Context
import android.graphics.drawable.Drawable
import android.widget.Toast
import androidx.core.content.ContextCompat
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.extension.interactor.TrustExtension
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.extension.api.ExtensionApi
import eu.kanade.tachiyomi.extension.api.ExtensionUpdateNotifier
import eu.kanade.tachiyomi.extension.model.AvailableExtensionVersionComparator
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.ExtensionNotLoaded
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.extension.model.LoadResult
import eu.kanade.tachiyomi.extension.model.findAvailable
import eu.kanade.tachiyomi.extension.model.identityKey
import eu.kanade.tachiyomi.extension.model.isOutdatedComparedTo
import eu.kanade.tachiyomi.extension.model.whenNotListed
import eu.kanade.tachiyomi.extension.util.ExtensionInstallReceiver
import eu.kanade.tachiyomi.extension.util.ExtensionInstaller
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import eu.kanade.tachiyomi.extension.util.PrivateExtensionFileStore
import eu.kanade.tachiyomi.util.system.toast
import exh.log.xLogD
import exh.source.BlacklistedSources
import exh.source.EHENTAI_EXT_SOURCES
import exh.source.EXHENTAI_EXT_SOURCES
import exh.source.ExhPreferences
import exh.source.MERGED_SOURCE_ID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.domain.extension.model.ChangedExtensionStore
import mihon.domain.extension.model.ExtensionCatalogueStatus
import mihon.domain.extension.model.label
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.source.model.StubSource
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale

/**
 * The manager of extensions installed as another apk which extend the available sources. It handles
 * the retrieval of remotely available extensions as well as installing, updating and removing them.
 * To avoid malicious distribution, every extension must be signed and it will only be loaded if its
 * signature is trusted, otherwise the user will be prompted with a warning to trust it before being
 * loaded.
 */
class ExtensionManager(
    private val context: Context,
    private val preferences: SourcePreferences = Injekt.get(),
    private val trustExtension: TrustExtension = Injekt.get(),
) {

    val scope = CoroutineScope(SupervisorJob())

    private val initialization = CompletableDeferred<Unit>(scope.coroutineContext.job)
    private val _isInitialized = MutableStateFlow(false)
    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    /**
     * API where all the available extensions can be found.
     */
    private val api = ExtensionApi()

    /**
     * The installer which installs, updates and uninstalls the extensions.
     */
    private val installer by lazy { ExtensionInstaller(context) }

    private val iconMap = mutableMapOf<String, Drawable>()

    // KMK: one drawable per built-in icon, so Source.icon can reuse its rasterized bitmap.
    private val builtInIconMap = mutableMapOf<Int, Drawable>()

    private fun builtInIcon(resId: Int): Drawable? =
        builtInIconMap[resId] ?: ContextCompat.getDrawable(context, resId)?.also { builtInIconMap[resId] = it }

    private val installedExtensionMapFlow = MutableStateFlow(emptyMap<String, Extension.Installed>())
    val installedExtensionsFlow = installedExtensionMapFlow.mapExtensions(scope)

    // Do not register an interim empty source map while the initial scan is still running.
    internal val installedExtensionsForSourceRegistration = flow {
        try {
            awaitInitialization()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A failed scan cannot establish which installed sources are missing.
            return@flow
        }
        emitAll(installedExtensionMapFlow.map { it.values })
    }

    internal fun installedExtensionsSnapshot(): List<Extension.Installed> =
        installedExtensionMapFlow.value.values.toList()

    private val availableExtensionMapFlow = MutableStateFlow(emptyMap<String, Extension.Available>())
    private val availableExtensionsLock = Mutex()
    private var availableExtensionsLoaded = false
    // KMK: false until every enabled store has answered
    private var availableListComplete = false
    private val mutableCatalogueStatus = MutableStateFlow<ExtensionCatalogueStatus?>(null)
    internal val catalogueStatus = mutableCatalogueStatus.asStateFlow()

    // SY -->
    val availableExtensionsFlow = availableExtensionMapFlow.map { it.filterNotBlacklisted().values.toList() }
        .stateIn(scope, SharingStarted.Lazily, availableExtensionMapFlow.value.values.toList())
    // SY <--

    private val untrustedExtensionMapFlow = MutableStateFlow(emptyMap<String, Extension.Untrusted>())
    val untrustedExtensionsFlow = untrustedExtensionMapFlow.mapExtensions(scope)

    // KMK: installed, but unusable. An older version of the same extension can still be running.
    private val notLoadedExtensionMapFlow = MutableStateFlow(emptyMap<String, ExtensionNotLoaded>())
    val notLoadedExtensionsFlow: Flow<List<ExtensionNotLoaded>> = notLoadedExtensionMapFlow.map { it.values.toList() }

    private var subLanguagesEnabledOnFirstRun = preferences.enabledLanguages.isSet()

    internal val extensionCatalogueForSourceOwnership = availableExtensionMapFlow.asStateFlow()

    init {
        // Register before scanning so changes during the scan can be applied after its snapshot.
        ExtensionInstallReceiver(InstallationListener(), ::awaitInitialization).register(context)
        scope.launch(Dispatchers.IO) {
            try {
                initExtensions()
                _isInitialized.value = true
                initialization.complete(Unit)
            } catch (e: CancellationException) {
                initialization.cancel(e)
                throw e
            } catch (e: Exception) {
                initialization.completeExceptionally(e)
                logcat(LogPriority.ERROR) { "Installed extension discovery failed" }
            }
        }
    }

    /** Waits for the process's initial scan and propagates its failure to callers. */
    internal suspend fun awaitInitialization() {
        initialization.await()
    }

    internal fun isSourceDiscovered(sourceId: Long): Boolean =
        installedExtensionMapFlow.value.values.any { extension -> extension.sources.any { it.id == sourceId } }

    internal fun isPackageDefinitelyAbsent(packageName: String): Boolean =
        isInitialized.value && ExtensionLoader.isPackageDefinitelyAbsent(context, packageName)

    // KMK: resolve names and icons from the same immutable installation snapshot.
    private val sourceOwners = SourceOwnerIndex()

    internal fun installedExtensionForSource(sourceId: Long): Extension.Installed? =
        sourceOwners.lookup(installedExtensionMapFlow.value, sourceId)

    fun getExtensionPackage(sourceId: Long): String? {
        return installedExtensionForSource(sourceId)?.pkgName
    }

    fun getExtensionPackageAsFlow(sourceId: Long): Flow<String?> {
        return installedExtensionsFlow.map { extensions ->
            extensions.find { extension ->
                extension.sources.any { it.id == sourceId }
            }
                ?.pkgName
        }
    }

    fun getAppIconForSource(sourceId: Long): Drawable? {
        val pkgName = getExtensionPackage(sourceId)
        if (pkgName != null) {
            return iconMap[pkgName] ?: iconMap.getOrPut(pkgName) {
                ExtensionLoader.getExtensionPackageInfoFromPkgName(context, pkgName)!!.applicationInfo!!
                    .loadIcon(context.packageManager)
            }
        }

        // SY -->
        return when (sourceId) {
            // KMK -->
            in EHENTAI_EXT_SOURCES -> builtInIcon(R.mipmap.ic_ehentai_source)
            in EXHENTAI_EXT_SOURCES -> builtInIcon(R.mipmap.ic_exhentai_source)
            MERGED_SOURCE_ID -> builtInIcon(R.mipmap.ic_merged_source)
            // KMK <--
            else -> null
        }
        // SY <--
    }

    @Volatile private var availableExtensionsSourcesData: Map<Long, StubSource> = emptyMap()

    private fun setupAvailableExtensionsSourcesDataMap(extensions: List<Extension.Available>) {
        availableExtensionsSourcesData = extensions
            .flatMap { ext -> ext.sources.map { it.toStubSource() } }
            .associateBy { it.id }
    }

    fun getSourceData(id: Long) = availableExtensionsSourcesData[id]

    /**
     * Loads and registers the installed extensions.
     */
    private fun initExtensions() {
        val extensions = ExtensionLoader.loadExtensions(context)

        val installed = extensions
            .filterIsInstance<LoadResult.Success>()
            .associate { it.extension.pkgName to it.extension }

        val untrusted = extensions
            .filterIsInstance<LoadResult.Untrusted>()
            .associate { it.extension.pkgName to it.extension }
            // SY -->
            .filterNotBlacklisted()
        // SY <--

        installedExtensionMapFlow.value = installed
        untrustedExtensionMapFlow.value = untrusted
        // KMK -->
        notLoadedExtensionMapFlow.value = extensions
            .filterIsInstance<LoadResult.NotLoaded>()
            .map { it.details }
            .filterNot { it.extension.isBlacklisted() }
            .associateBy { it.extension.pkgName }
        // KMK <--
    }

    // EXH -->
    private fun <T : Extension> Map<String, T>.filterNotBlacklisted(): Map<String, T> {
        val blacklistEnabled = preferences.enableSourceBlacklist.get()
        return filterNot { (_, extension) ->
            extension.isBlacklisted(blacklistEnabled)
                .also {
                    if (it) this@ExtensionManager.xLogD("Removing blacklisted extension")
                }
        }
    }

    private fun Extension.isBlacklisted(
        blacklistEnabled: Boolean = preferences.enableSourceBlacklist.get(),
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
    // EXH <--

    /**
     * Finds the available extensions in the [api] and updates [availableExtensionMapFlow].
     */
    suspend fun findAvailableExtensionsIfNeeded() = withIOContext { findAvailableExtensions(onlyIfUnloaded = true) }

    suspend fun findAvailableExtensions(onlyIfUnloaded: Boolean = false) = availableExtensionsLock.withLock {
        if (onlyIfUnloaded && availableExtensionsLoaded) return@withLock
        val catalogue = try {
            awaitInitialization()
            api.findExtensions().also { warnAboutChangedStores(it.changedStores) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            logcat(LogPriority.ERROR) { "Extension list loading failed" }
            availableExtensionsLoaded = false
            mutableCatalogueStatus.value = ExtensionCatalogueStatus.FAILED
            return@withLock
        }

        val extensions = catalogue.extensions
        enableAdditionalSubLanguages(extensions)

        // KMK -->
        // Several stores can list the same package signed by the same key: keep the newest one, which is
        // also the one updatedInstalledExtensionsStatuses picks as the update.
        availableExtensionMapFlow.value = extensions
            .groupBy { it.identityKey }
            .mapValues { (_, sameExtensions) -> sameExtensions.maxWith(AvailableExtensionVersionComparator) }
        // KMK <--
        availableListComplete = catalogue.complete
        updatedInstalledExtensionsStatuses(extensions)
        setupAvailableExtensionsSourcesDataMap(extensions)
        availableExtensionsLoaded = catalogue.status != ExtensionCatalogueStatus.FAILED
        mutableCatalogueStatus.value = catalogue.status
    }

    // KMK -->
    /**
     * Tells the user about saved stores whose URL now serves another store, signed by another key. Their
     * extensions aren't listed until the user removes the store and adds it again.
     */
    suspend fun warnAboutChangedStores(stores: List<ChangedExtensionStore>) {
        if (stores.isEmpty()) return
        // Settings and background refreshes can reject a store while its old APKs are still cached.
        val rejected = stores.mapTo(mutableSetOf()) { it.store.indexUrl }
        if (availableExtensionMapFlow.value.values.any { it.store.indexUrl in rejected }) {
            val remaining = availableExtensionMapFlow.updateAndGet { available ->
                available.filterValues { it.store.indexUrl !in rejected }
            }.values.toList()
            updatedInstalledExtensionsStatuses(remaining)
            setupAvailableExtensionsSourcesDataMap(remaining)
        }
        // KMK: Hide technical names covers the store names in this message too
        val hideNames = preferences.evaluationMode().get()
        fun shown(name: String) = if (hideNames) exh.util.EvaluationModeFormatter.repoLabel(name) else name
        withUIContext {
            stores.distinctBy { it.store.indexUrl }.forEach {
                context.toast(
                    context.stringResource(
                        KMR.strings.ext_store_signing_key_changed,
                        shown(it.store.name),
                        shown(it.servedName),
                    ),
                    Toast.LENGTH_LONG,
                )
            }
        }
    }
    // KMK <--

    /**
     * Enables the additional sub-languages in the app first run. This addresses
     * the issue where users still need to enable some specific languages even when
     * the device language is inside that major group. As an example, if a user
     * has a zh device language, the app will also enable zh-Hans and zh-Hant.
     *
     * If the user have already changed the enabledLanguages preference value once,
     * the new languages will not be added to respect the user enabled choices.
     */
    private fun enableAdditionalSubLanguages(extensions: List<Extension.Available>) {
        if (subLanguagesEnabledOnFirstRun || extensions.isEmpty()) {
            return
        }

        // Use the source lang as some aren't present on the extension level.
        val availableLanguages = extensions
            .flatMap(Extension.Available::sources)
            .distinctBy(Extension.Available.Source::lang)
            .map(Extension.Available.Source::lang)

        val deviceLanguage = Locale.getDefault().language
        val defaultLanguages = preferences.enabledLanguages.defaultValue()
        val languagesToEnable = availableLanguages.filter {
            it != deviceLanguage && it.startsWith(deviceLanguage)
        }

        preferences.enabledLanguages.set(defaultLanguages + languagesToEnable)
        subLanguagesEnabledOnFirstRun = true
    }

    /**
     * Sets the update field of the installed extensions with the given [availableExtensions].
     *
     * @param availableExtensions The list of extensions given by the [api].
     */
    private fun updatedInstalledExtensionsStatuses(availableExtensions: List<Extension.Available>) {
        val installedExtensionsMap = installedExtensionMapFlow.value.toMutableMap()
        var changed = false
        for ((pkgName, extension) in installedExtensionsMap) {
            // KMK -->
            val availableExt = extension.findAvailable(availableExtensions)
            // KMK <--

            if (availableExt == null &&
                (
                    (/* KMK --> */ availableListComplete && /* KMK <-- */ !extension.isObsolete) ||
                        /* KMK --> */ extension.hasUpdate /* KMK <-- */
                    )
            ) {
                // Ext not found: Set isObsolete & clear hasUpdate
                // KMK -->
                installedExtensionsMap[pkgName] = extension.whenNotListed(availableListComplete)
                // KMK <--
                changed = true
                // SY -->
            } else if (extension.isBlacklisted() && !extension.isRedundant) {
                installedExtensionsMap[pkgName] = extension.copy(isRedundant = true)
                changed = true
                // SY <--
            } else if (availableExt != null) {
                // Ext found: Update installed extensions with new information from repo
                // Also clear isObsolete and set new repo Name if needed
                val hasUpdate = extension.updateExists(availableExt)
                // KMK -->
                installedExtensionsMap[pkgName] = extension.copy(
                    hasUpdate = hasUpdate,
                    store = availableExt.store,
                    isObsolete = false,
                    storeName = extension.storeName ?: availableExt.store.label,
                    storeAliasKey = extension.storeAliasKey ?: availableExt.store.name,
                )
                // KMK <--
                changed = true
            }
        }
        if (changed) {
            installedExtensionMapFlow.value = installedExtensionsMap
        }
        updatePendingUpdatesCount()
    }

    /**
     * Returns a flow of the installation process for the given extension. It will complete
     * once the extension is installed or throws an error. The process will be canceled if
     * unsubscribed before its completion.
     *
     * @param extension The extension to be installed.
     */
    // KMK -->
    fun installExtension(
        extension: Extension.Available,
        installerOverride: BasePreferences.ExtensionInstaller? = null,
    ): Flow<InstallStep> {
        return installer.downloadAndInstall(extension.apkUrl, extension, installerOverride)
    }

    internal suspend fun <T> withTemporaryPrivateExtension(
        extension: Extension.Available,
        block: suspend (Flow<InstallStep>) -> T,
    ): T {
        awaitInitialization()
        val lease = PrivateExtensionFileStore.Lease(extension.pkgName)
        var failure: Throwable? = null
        try {
            return block(installer.downloadAndInstall(extension.apkUrl, extension, BasePreferences.ExtensionInstaller.PRIVATE, lease))
        } catch (e: Throwable) {
            failure = e
            throw e
        } finally {
            withContext(NonCancellable) {
                try {
                    lease.finishDownload()
                    ExtensionLoader.removeTemporaryPrivateExtension(context, lease)
                } catch (cleanupFailure: Exception) {
                    val original = failure
                    if (original == null) throw cleanupFailure
                    original.addSuppressed(cleanupFailure)
                }
            }
        }
    }
    // KMK <--

    /**
     * Returns a flow of the installation process for the given extension. It will complete
     * once the extension is updated or throws an error. The process will be canceled if
     * unsubscribed before its completion.
     *
     * @param extension The extension to be updated.
     */
    fun updateExtension(extension: Extension.Installed): Flow<InstallStep> {
        // KMK -->
        val availableExt = availableExtensionMapFlow.value[extension.identityKey] ?: return emptyFlow()
        // KMK <--
        return installExtension(availableExt)
    }

    // KMK: exposes the same
    // pkgName+signatureHash lookup updateExtension() already does internally, so a caller (e.g. a
    // PackageOperationReceipt-recording screen model) can resolve the update's own artifact URL
    // without duplicating this lookup logic.
    fun getAvailableExtension(extension: Extension.Installed): Extension.Available? =
        availableExtensionMapFlow.value[
            extension.pkgName +
                "_${extension.signatureHash}",
        ]

    fun cancelInstallUpdateExtension(extension: Extension) {
        installer.cancelInstall(
            extension.pkgName +
                // KMK -->
                "_${extension.signatureHash}",
            // KMK <--
        )
    }

    /**
     * Sets to "installing" status of an extension installation.
     *
     * @param downloadId The id of the download.
     */
    fun setInstalling(downloadId: Long) {
        installer.updateInstallStep(downloadId, InstallStep.Installing)
    }

    fun updateInstallStep(downloadId: Long, step: InstallStep) {
        installer.updateInstallStep(downloadId, step)
    }

    /**
     * Uninstalls the extension that matches the given package name.
     *
     * @param extension The extension to uninstall.
     */
    fun uninstallExtension(extension: Extension): Boolean = installer.uninstallApk(extension)

    /**
     * Adds the given extension to the list of trusted extensions. It also loads in background the
     * now trusted extensions.
     *
     * @param extension the extension to trust
     */
    suspend fun trust(extension: Extension.Untrusted) {
        awaitInitialization()
        untrustedExtensionMapFlow.value[extension.pkgName] ?: return

        trustExtension.trust(extension.pkgName, extension.versionCode, extension.signatureHash)

        untrustedExtensionMapFlow.value -= extension.pkgName

        // KMK -->
        when (val result = ExtensionLoader.loadExtensionFromPkgName(context, extension.pkgName)) {
            is LoadResult.Success -> registerNewExtension(result.extension)
            is LoadResult.NotLoaded -> registerNotLoaded(result.details)
            else -> Unit
        }
        // KMK <--
    }

    // KMK -->
    private suspend fun registerNotLoaded(details: ExtensionNotLoaded) {
        if (details.extension.isBlacklisted()) return
        untrustedExtensionMapFlow.value -= details.extension.pkgName
        notLoadedExtensionMapFlow.value += details.extension.pkgName to details
        withUIContext { context.toast(KMR.strings.ext_not_loaded_toast, Toast.LENGTH_LONG) }
    }
    // KMK <--

    /**
     * Registers the given extension in this and the source managers.
     *
     * @param extension The extension to be registered.
     */
    private fun registerNewExtension(extension: Extension.Installed) {
        // SY -->
        if (extension.isBlacklisted()) {
            xLogD("Removing blacklisted extension")
            return
        }
        // SY <--

        iconMap.remove(extension.pkgName) // KMK: a reinstall or update may ship a new icon.
        notLoadedExtensionMapFlow.value -= extension.pkgName // KMK
        installedExtensionMapFlow.value += extension
    }

    /**
     * Registers the given updated extension in this and the source managers previously removing
     * the outdated ones.
     *
     * @param extension The extension to be registered.
     */
    private fun registerUpdatedExtension(extension: Extension.Installed) {
        // SY -->
        if (extension.isBlacklisted()) {
            xLogD("Removing blacklisted extension")
            return
        }
        // SY <--

        iconMap.remove(extension.pkgName) // KMK: a reinstall or update may ship a new icon.
        notLoadedExtensionMapFlow.value -= extension.pkgName // KMK
        installedExtensionMapFlow.value += extension
    }

    /**
     * Unregisters the extension in this and the source managers given its package name. Note this
     * method is called for every uninstalled application in the system.
     *
     * @param pkgName The package name of the uninstalled application.
     */
    private fun unregisterExtension(pkgName: String) {
        iconMap.remove(pkgName) // KMK: release the removed package's icon.
        installedExtensionMapFlow.value -= pkgName
        untrustedExtensionMapFlow.value -= pkgName
        notLoadedExtensionMapFlow.value -= pkgName // KMK
    }

    /**
     * Listener which receives events of the extensions being installed, updated or removed.
     */
    private inner class InstallationListener : ExtensionInstallReceiver.Listener {

        override fun onExtensionInstalled(extension: Extension.Installed) {
            registerNewExtension(extension.withUpdateCheck())
            updatePendingUpdatesCount()
        }

        override fun onExtensionUpdated(extension: Extension.Installed) {
            registerUpdatedExtension(extension.withUpdateCheck())
            updatePendingUpdatesCount()
        }

        // KMK -->
        override fun onExtensionNotLoaded(details: ExtensionNotLoaded) {
            scope.launch { registerNotLoaded(details) }
        }
        // KMK <--

        override fun onExtensionUntrusted(extension: Extension.Untrusted) {
            installedExtensionMapFlow.value -= extension.pkgName
            notLoadedExtensionMapFlow.value -= extension.pkgName // KMK
            untrustedExtensionMapFlow.value += extension
            updatePendingUpdatesCount()
        }

        override suspend fun onPackageUninstalled(pkgName: String, privateRemoval: Boolean) {
            if (privateRemoval) {
                // The private APK has already been deleted. Adopt a surviving shared copy or a replacement.
                if (ExtensionLoader.getExtensionPackageInfoFromPkgName(context, pkgName) != null) {
                    when (val remaining = ExtensionLoader.loadExtensionFromPkgName(context, pkgName)) {
                        is LoadResult.Success -> {
                            onExtensionUpdated(remaining.extension)
                            return
                        }
                        is LoadResult.Untrusted -> {
                            onExtensionUntrusted(remaining.extension)
                            return
                        }
                        else -> Unit
                    }
                }
            } else {
                ExtensionLoader.uninstallPrivateExtension(context, pkgName)
            }
            unregisterExtension(pkgName)
            updatePendingUpdatesCount()
        }
    }

    /**
     * Extension method to set the update field of an installed extension.
     */
    private fun Extension.Installed.withUpdateCheck(): Extension.Installed {
        return if (updateExists()) {
            copy(hasUpdate = true)
        } else {
            this
        }
    }

    private fun Extension.Installed.updateExists(availableExtension: Extension.Available? = null): Boolean {
        val availableExt = availableExtension
            // KMK -->
            ?: availableExtensionMapFlow.value[identityKey]
            // KMK <--
            ?: return false

        // KMK -->
        return isOutdatedComparedTo(availableExt)
        // KMK <--
    }

    private fun updatePendingUpdatesCount() {
        val pendingUpdateCount = installedExtensionMapFlow.value.values.count { it.hasUpdate }
        preferences.extensionUpdatesCount.set(pendingUpdateCount)
        if (pendingUpdateCount == 0) {
            ExtensionUpdateNotifier(context).dismiss()
        }
    }

    private operator fun <T : Extension> Map<String, T>.plus(extension: T) = plus(extension.pkgName to extension)

    private fun <T : Extension> StateFlow<Map<String, T>>.mapExtensions(scope: CoroutineScope): StateFlow<List<T>> {
        return map { it.values.toList() }.stateIn(scope, SharingStarted.Eagerly, value.values.toList())
    }
}
