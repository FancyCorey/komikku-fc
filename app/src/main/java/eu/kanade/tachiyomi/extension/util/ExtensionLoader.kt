package eu.kanade.tachiyomi.extension.util

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import eu.kanade.domain.extension.interactor.TrustExtension
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.ExtensionLoadProblem
import eu.kanade.tachiyomi.extension.model.ExtensionNotLoaded
import eu.kanade.tachiyomi.extension.model.LoadResult
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory
import eu.kanade.tachiyomi.util.lang.Hash
import eu.kanade.tachiyomi.util.storage.copyAndSetReadOnlyTo
import eu.kanade.tachiyomi.util.system.ChildFirstPathClassLoader
import exh.recs.evaluation.SourceEvaluationStartupRecovery
import exh.recs.evaluation.TemporaryEvaluationLoadGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import logcat.LogPriority
import mihon.domain.extension.interactor.GetExtensionStores
import mihon.domain.extension.model.ExtensionStore
import mihon.domain.extension.model.label
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.injectLazy
import java.io.File

/**
 * Class that handles the loading of the extensions. Supports two kinds of extensions:
 *
 * 1. Shared extension: This extension is installed to the system with package
 * installer, so other variants of Tachiyomi and its forks can also use this extension.
 *
 * 2. Private extension: This extension is put inside private data directory of the
 * running app, so this extension can only be used by the running app and not shared
 * with other apps.
 *
 * When both kinds of extensions are installed with a same package name, shared
 * extension will be used unless the version codes are different. In that case the
 * one with higher version code will be used.
 */
internal object ExtensionLoader {

    private val preferences: SourcePreferences by injectLazy()
    private val trustExtension: TrustExtension by injectLazy()

    // KMK -->
    private val getExtensionStores: GetExtensionStores by injectLazy()
    // KMK <--

    private val loadNsfwSource by lazy {
        preferences.showNsfwSource.get()
    }

    private const val EXTENSION_FEATURE = "tachiyomi.extension"
    private const val METADATA_SOURCE_CLASS = "tachiyomi.extension.class"
    private const val METADATA_SOURCE_FACTORY = "tachiyomi.extension.factory"
    private const val METADATA_NSFW = "tachiyomi.extension.nsfw"

    private const val METADATA_NAME = "tachiyomix.name"
    private const val METADATA_EXTENSION_LIB = "tachiyomix.extensionLib"
    private const val METADATA_CONTENT_WARNING = "tachiyomix.contentWarning"

    private val SUPPORTED_LIB_VERSIONS = listOf(1.4, 1.6)

    @Suppress("DEPRECATION")
    private val PACKAGE_FLAGS = PackageManager.GET_CONFIGURATIONS or
        PackageManager.GET_META_DATA or
        PackageManager.GET_SIGNATURES or
        (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0)

    private const val PRIVATE_EXTENSION_EXTENSION = "ext"

    private fun getPrivateExtensionDir(context: Context) = File(context.filesDir, "exts")

    /** An unreadable inventory or an in-progress private install cannot prove package absence. */
    internal fun isPackageDefinitelyAbsent(context: Context, packageName: String): Boolean {
        val sharedAbsent = try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(packageName, 0)
            false
        } catch (_: PackageManager.NameNotFoundException) {
            true
        } catch (_: SecurityException) {
            false
        }
        if (!sharedAbsent) return false

        val directory = getPrivateExtensionDir(context)
        val target = "$packageName.$PRIVATE_EXTENSION_EXTENSION"
        return try {
            val entries = directory.list() ?: return !directory.exists()
            entries.none { name ->
                name == target || name.startsWith(".rollback-$target.") ||
                    name.startsWith("extension-stage-") || name.startsWith(".rollback-stage-")
            }
        } catch (_: SecurityException) {
            false
        }
    }

    private val privateFiles = PrivateExtensionFileStore()

    internal data class ArchiveIdentity(
        val packageName: String,
        val versionName: String,
        val versionCode: Long,
        val signatureHash: String,
    )

    internal fun readArchiveIdentity(context: Context, file: File): ArchiveIdentity? {
        val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, PACKAGE_FLAGS) ?: return null
        val versionName = info.versionName ?: return null
        val signatureHash = getSignatures(info)?.lastOrNull() ?: return null
        return ArchiveIdentity(info.packageName, versionName, PackageInfoCompat.getLongVersionCode(info), signatureHash)
    }

    fun installPrivateExtensionFile(context: Context, file: File): Boolean = installPrivateExtensionFile(context, file, null)

    fun installPrivateExtensionFile(context: Context, file: File, lease: PrivateExtensionFileStore.Lease?): Boolean {
        val extension = context.packageManager.getPackageArchiveInfo(file.absolutePath, PACKAGE_FLAGS)
            ?.takeIf { isPackageAnExtension(it) } ?: return false
        if (lease != null && extension.packageName != lease.packageName) return false
        val currentExtension = getExtensionPackageInfoFromPkgName(context, extension.packageName)

        if (currentExtension != null) {
            if (PackageInfoCompat.getLongVersionCode(extension) <
                PackageInfoCompat.getLongVersionCode(currentExtension)
            ) {
                logcat(LogPriority.ERROR) { "Installed extension version is higher. Downgrading is not allowed." }
                return false
            }

            val extensionSignatures = getSignatures(extension)
            if (extensionSignatures.isNullOrEmpty()) {
                logcat(LogPriority.ERROR) { "Extension to be installed is not signed." }
                return false
            }

            if (!extensionSignatures.containsAll(getSignatures(currentExtension)!!)) {
                logcat(LogPriority.ERROR) { "Installed extension signature is not matched." }
                return false
            }
        }

        val target = File(getPrivateExtensionDir(context), "${extension.packageName}.$PRIVATE_EXTENSION_EXTENSION")
        return try {
            privateFiles.install(target, lease, currentExtension != null, onInstalled = {
                if (currentExtension != null) {
                    ExtensionInstallReceiver.notifyReplaced(context, extension.packageName)
                } else {
                    ExtensionInstallReceiver.notifyAdded(context, extension.packageName)
                }
            }) { staging ->
                file.copyAndSetReadOnlyTo(staging, overwrite = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            logcat(LogPriority.ERROR) { "Extension file copy failed" }
            false
        }
    }

    // KMK -->
    /**
     * Returns false if the extension apk in [file] would replace an installed extension that is signed by
     * another key. Both Android and [installPrivateExtensionFile] refuse such an update, so callers can stop
     * early and tell the user why.
     */
    fun isSignedLikeInstalled(context: Context, file: File): Boolean {
        val extension = context.packageManager.getPackageArchiveInfo(file.absolutePath, PACKAGE_FLAGS)
            ?: return true
        val currentExtension = getExtensionPackageInfoFromPkgName(context, extension.packageName)
            ?: return true
        val extensionSignatures = getSignatures(extension) ?: return true
        val currentSignatures = getSignatures(currentExtension) ?: return true
        return extensionSignatures.containsAll(currentSignatures)
    }
    // KMK <--

    fun uninstallPrivateExtension(context: Context, pkgName: String) {
        privateFiles.remove(File(getPrivateExtensionDir(context), "$pkgName.$PRIVATE_EXTENSION_EXTENSION"))
    }

    internal fun uninstallMatchingPrivateExtension(context: Context, extension: Extension): Boolean {
        val target = File(getPrivateExtensionDir(context), "${extension.pkgName}.$PRIVATE_EXTENSION_EXTENSION")
        return privateFiles.remove(target, matches = { file ->
            val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, PACKAGE_FLAGS) ?: return@remove false
            info.packageName == extension.pkgName &&
                PackageInfoCompat.getLongVersionCode(info) == extension.versionCode &&
                getSignatures(info)?.lastOrNull() == extension.signatureHash
        })
    }

    fun removeTemporaryPrivateExtension(context: Context, lease: PrivateExtensionFileStore.Lease) {
        val target = File(getPrivateExtensionDir(context), "${lease.packageName}.$PRIVATE_EXTENSION_EXTENSION")
        privateFiles.removeTemporary(target, lease) { ExtensionInstallReceiver.notifyRemoved(context, lease.packageName) }
    }

    /**
     * Return a list of all the available extensions initialized concurrently.
     *
     * @param context The application context.
     */
    fun loadExtensions(context: Context): List<LoadResult> {
        val pkgManager = context.packageManager
        val excludedPrivateFiles = try {
            PrivateExtensionRecovery.recover(getPrivateExtensionDir(context))
        } catch (_: Exception) {
            logcat(LogPriority.ERROR) { "Private extension recovery failed" }
            null
        }

        val installedPkgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pkgManager.getInstalledPackages(PackageManager.PackageInfoFlags.of(PACKAGE_FLAGS.toLong()))
        } else {
            pkgManager.getInstalledPackages(PACKAGE_FLAGS)
        }

        val sharedExtPkgs = installedPkgs
            .asSequence()
            .filter { isPackageAnExtension(it) }
            .map { ExtensionInfo(packageInfo = it, isShared = true) }

        val privateExtPkgs = getPrivateExtensionDir(context)
            .takeIf { excludedPrivateFiles != null }
            ?.listFiles()
            ?.asSequence()
            ?.filter { it.isFile && it.extension == PRIVATE_EXTENSION_EXTENSION && it !in excludedPrivateFiles.orEmpty() }
            ?.mapNotNull {
                // Just in case, since Android 14+ requires them to be read-only
                if (it.canWrite()) {
                    it.setReadOnly()
                }

                val path = it.absolutePath
                pkgManager.getPackageArchiveInfo(path, PACKAGE_FLAGS)
                    ?.apply { applicationInfo!!.fixBasePaths(path) }
            }
            ?.filter { isPackageAnExtension(it) }
            ?.map { ExtensionInfo(packageInfo = it, isShared = false) }
            // KMK: materialize once. The lazy sequence re-parsed every private APK for each package below.
            ?.toList()
            ?: emptyList()
        val privateExtPkgsByName = privateExtPkgs.groupBy { it.packageInfo.packageName }

        val extPkgs = (sharedExtPkgs + privateExtPkgs)
            // Remove duplicates. Shared takes priority than private by default
            .distinctBy { it.packageInfo.packageName }
            // Compare version number
            .mapNotNull { sharedPkg ->
                val privatePkg = privateExtPkgsByName[sharedPkg.packageInfo.packageName]?.singleOrNull()
                selectExtensionPackage(sharedPkg, privatePkg)
            }
            .toList()

        return runBlocking {
            // Recover even with an empty inventory before any worker can begin a new probe.
            val blocks = SourceEvaluationStartupRecovery().prepareToLoad()
            val stores = if (extPkgs.isNotEmpty()) getExtensionStores.get() else emptyList()
            extPkgs.map { extension ->
                async {
                    blockedResult(extension, blocks)?.let {
                        logcat(LogPriority.WARN) { "KMK extension safety: unsafe extension blocked" }
                        if (blocks.blocksPackage(it.pkgName)) {
                            notLoaded(context, extension.packageInfo, ExtensionLoadProblem.BLOCKED)
                        } else {
                            it
                        }
                    } ?: loadExtension(context, extension, stores)
                }
            }.awaitAll()
        }
    }

    /**
     * Attempts to load an extension from the given package name. It checks if the extension
     * contains the required feature flag before trying to load it.
     */
    suspend fun loadExtensionFromPkgName(context: Context, pkgName: String): LoadResult {
        val blocks = try {
            SourceEvaluationStartupRecovery().prepareToLoad()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            logcat(LogPriority.ERROR) { "Extension reload deferred because quarantine could not be read" }
            return LoadResult.Error
        }
        if (blocks.blocksPackage(pkgName)) {
            logcat(LogPriority.WARN) { "KMK extension safety: unsafe extension reload blocked" }
            return getExtensionPackageInfoFromPkgName(context, pkgName)
                ?.let { notLoaded(context, it, ExtensionLoadProblem.BLOCKED) }
                ?: blockedPackage(pkgName)
        }
        var extensionPackage = lookupExtensionForReload(context, pkgName) ?: return LoadResult.Error
        if (extensionPackage.isShared) {
            val installed = extensionPackage.identity()
            when (installed?.let { TemporaryEvaluationLoadGate.awaitInstallConfirmation(it) }) {
                false -> {
                    logcat(LogPriority.WARN) { "KMK extension safety: unsafe extension reload blocked" }
                    return LoadResult.Error
                }
                true -> extensionPackage = lookupExtensionForReload(context, pkgName) ?: return LoadResult.Error
                null -> Unit
            }
        }
        return blockedResult(extensionPackage, blocks)?.also {
            logcat(LogPriority.WARN) { "KMK extension safety: unsafe extension reload blocked" }
        } ?: loadExtension(context, extensionPackage)
    }

    private fun lookupExtensionForReload(context: Context, pkgName: String): ExtensionInfo? =
        getExtensionInfoFromPkgName(context, pkgName).also {
            if (it == null) logcat(LogPriority.ERROR) { "Extension package lookup failed" }
        }

    private fun blockedResult(extension: ExtensionInfo, blocks: ExtensionStartupLoadBlocks): LoadResult.Blocked? {
        val pkgName = extension.packageInfo.packageName
        return when {
            blocks.blocksPackage(pkgName) -> blockedPackage(pkgName)
            blocks.blocksRecoveredInstall(pkgName) { extension.identity() } ->
                LoadResult.Blocked(pkgName, "Interrupted temporary source evaluation")
            else -> null
        }
    }

    private fun blockedPackage(pkgName: String): LoadResult.Blocked = LoadResult.Blocked(
        pkgName = pkgName,
        reason = KnownUnsafeExtensionPackages.ALL.find { it.pkgName == pkgName }?.reason ?: "Package blocked by safety policy",
    )

    internal fun readInstalledIdentity(context: Context, pkgName: String): InstalledExtensionIdentity? =
        getExtensionInfoFromPkgName(context, pkgName)?.identity()

    internal fun readSharedInstalledIdentity(context: Context, pkgName: String): InstalledExtensionIdentity? =
        getSharedExtensionInfo(context, pkgName)?.identity()

    private fun ExtensionInfo.identity(): InstalledExtensionIdentity? {
        val signer = getSignatures(packageInfo)?.lastOrNull() ?: return null
        return InstalledExtensionIdentity(
            packageName = packageInfo.packageName,
            signer = signer,
            versionCode = PackageInfoCompat.getLongVersionCode(packageInfo),
            sharedFirstInstallTime = packageInfo.firstInstallTime.takeIf { isShared },
            sharedLastUpdateTime = packageInfo.lastUpdateTime.takeIf { isShared },
        )
    }

    fun getExtensionPackageInfoFromPkgName(context: Context, pkgName: String): PackageInfo? {
        return getExtensionInfoFromPkgName(context, pkgName)?.packageInfo
    }

    private fun getExtensionInfoFromPkgName(context: Context, pkgName: String): ExtensionInfo? {
        val privateExtensionFile = File(getPrivateExtensionDir(context), "$pkgName.$PRIVATE_EXTENSION_EXTENSION")
        val privatePkg = if (privateExtensionFile.isFile) {
            context.packageManager.getPackageArchiveInfo(privateExtensionFile.absolutePath, PACKAGE_FLAGS)
                ?.takeIf { isPackageAnExtension(it) }
                ?.let {
                    it.applicationInfo!!.fixBasePaths(privateExtensionFile.absolutePath)
                    ExtensionInfo(
                        packageInfo = it,
                        isShared = false,
                    )
                }
        } else {
            null
        }

        return selectExtensionPackage(getSharedExtensionInfo(context, pkgName), privatePkg)
    }

    private fun getSharedExtensionInfo(context: Context, pkgName: String): ExtensionInfo? = try {
        context.packageManager.getPackageInfo(pkgName, PACKAGE_FLAGS)
            .takeIf { isPackageAnExtension(it) }
            ?.let { ExtensionInfo(packageInfo = it, isShared = true) }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /**
     * Loads an extension
     *
     * @param context The application context.
     * @param extensionInfo The extension to load.
     */
    private suspend fun loadExtension(
        context: Context,
        extensionInfo: ExtensionInfo,
        // KMK -->
        extStores: List<ExtensionStore>? = null,
        // KMK <--
    ): LoadResult {
        // KMK -->
        val stores = extStores ?: getExtensionStores.get()
        // KMK <--
        val pkgManager = context.packageManager
        val pkgInfo = extensionInfo.packageInfo
        val appInfo = pkgInfo.applicationInfo!!
        val pkgName = pkgInfo.packageName

        val extName = appInfo.extensionName(pkgManager)
        val versionName = pkgInfo.versionName
        val versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo)

        if (versionName.isNullOrEmpty()) {
            logcat(LogPriority.WARN) { "Extension metadata is missing a version name" }
            return notLoaded(context, pkgInfo, ExtensionLoadProblem.BROKEN)
        }

        // Validate lib version
        val libVersion = appInfo.metaData.getFloat(METADATA_EXTENSION_LIB)
            .takeUnless { it == 0.0f }
            ?.toString()
            ?.toDouble()
            ?: versionName.substringBeforeLast('.').toDoubleOrNull()
        if (libVersion == null || libVersion !in SUPPORTED_LIB_VERSIONS) {
            logcat(LogPriority.WARN) {
                "Lib version is $libVersion, while only version(s) ${SUPPORTED_LIB_VERSIONS.joinToString()} are supported"
            }
            return notLoaded(context, pkgInfo, ExtensionLoadProblem.ofLibVersion(libVersion, SUPPORTED_LIB_VERSIONS))
        }

        val signatures = getSignatures(pkgInfo)
        if (signatures.isNullOrEmpty()) {
            logcat(LogPriority.WARN) { "Extension signature is missing" }
            return notLoaded(context, pkgInfo, ExtensionLoadProblem.BROKEN)
        }
        val origin = stores.firstOrNull { store -> signatures.all { it == store.signingKey } }
        if (!trustExtension.isTrusted(pkgInfo, signatures)) {
            val extension = Extension.Untrusted(
                extName,
                pkgName,
                versionName,
                versionCode,
                libVersion,
                signatures.last(),
                // KMK -->
                storeName = origin?.label,
                storeAliasKey = origin?.name,
                // KMK <--
            )
            logcat(LogPriority.WARN) { "Extension trust check failed" }
            return LoadResult.Untrusted(extension)
        }

        val isNsfw = appInfo.isNsfwExtension()
        if (!loadNsfwSource && isNsfw) {
            logcat(LogPriority.WARN) { "NSFW extension rejected by policy" }
            return LoadResult.Error
        }

        val classLoader = try {
            ChildFirstPathClassLoader(appInfo.sourceDir, null, context.classLoader)
        } catch (_: Exception) {
            logcat(LogPriority.ERROR) { "Extension class-loader creation failed" }
            return notLoaded(context, pkgInfo, ExtensionLoadProblem.BROKEN)
        }

        val sources = appInfo.metaData.getString(METADATA_SOURCE_CLASS)!!
            .split(";")
            .map {
                val sourceClass = it.trim()
                if (sourceClass.startsWith(".")) {
                    pkgInfo.packageName + sourceClass
                } else {
                    sourceClass
                }
            }
            .flatMap {
                try {
                    when (val obj = Class.forName(it, false, classLoader).getDeclaredConstructor().newInstance()) {
                        is Source -> listOf(obj)
                        is SourceFactory -> obj.createSources()
                        else -> throw Exception("Unknown source class type: ${obj.javaClass}")
                    }
                } catch (e: Throwable) {
                    logcat(LogPriority.ERROR) { "Extension source loading failed" }
                    return notLoaded(context, pkgInfo, ExtensionLoadProblem.ofError(e))
                }
            }

        val langs = sources.map { it.lang }.toSet()
        val lang = when (langs.size) {
            0 -> ""
            1 -> langs.first()
            else -> "all"
        }

        val extension = Extension.Installed(
            name = extName,
            pkgName = pkgName,
            versionName = versionName,
            versionCode = versionCode,
            libVersion = libVersion,
            lang = lang,
            isNsfw = isNsfw,
            sources = sources,
            pkgFactory = appInfo.metaData.getString(METADATA_SOURCE_FACTORY),
            icon = appInfo.loadIcon(pkgManager),
            isShared = extensionInfo.isShared,
            // KMK -->
            signatureHash = signatures.last(),
            storeName = origin?.label,
            storeAliasKey = origin?.name,
            // KMK <--
        )
        return LoadResult.Success(extension)
    }

    // KMK -->
    private fun ApplicationInfo.isNsfwExtension(): Boolean =
        metaData.getInt(METADATA_CONTENT_WARNING) > 0 || metaData.getInt(METADATA_NSFW) == 1

    private fun ApplicationInfo.extensionName(packageManager: PackageManager): String =
        metaData.getString(METADATA_NAME)
            ?: packageManager.getApplicationLabel(this).toString().substringAfter("Tachiyomi: ")

    private fun notLoaded(context: Context, pkgInfo: PackageInfo, problem: ExtensionLoadProblem): LoadResult {
        val appInfo = pkgInfo.applicationInfo!!
        val isNsfw = appInfo.isNsfwExtension()
        // Someone who turned these sources off shouldn't see their names either
        if (!loadNsfwSource && isNsfw) return LoadResult.Error
        val extension = Extension.Untrusted(
            name = appInfo.extensionName(context.packageManager),
            pkgName = pkgInfo.packageName,
            versionName = pkgInfo.versionName.orEmpty(),
            versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo),
            libVersion = 0.0,
            signatureHash = getSignatures(pkgInfo)?.lastOrNull().orEmpty(),
            isNsfw = isNsfw,
        )
        return LoadResult.NotLoaded(ExtensionNotLoaded(extension, problem))
    }
    // KMK <--

    /**
     * Choose which extension package to use based on version code
     *
     * @param shared extension installed to system
     * @param private extension installed to data directory
     */
    private fun selectExtensionPackage(shared: ExtensionInfo?, private: ExtensionInfo?): ExtensionInfo? {
        when {
            private == null && shared != null -> return shared
            shared == null && private != null -> return private
            shared == null && private == null -> return null
        }

        return if (PackageInfoCompat.getLongVersionCode(shared!!.packageInfo) >=
            PackageInfoCompat.getLongVersionCode(private!!.packageInfo)
        ) {
            shared
        } else {
            private
        }
    }

    /**
     * Returns true if the given package is an extension.
     *
     * @param pkgInfo The package info of the application.
     */
    private fun isPackageAnExtension(pkgInfo: PackageInfo): Boolean {
        return pkgInfo.reqFeatures.orEmpty().any { it.name == EXTENSION_FEATURE }
    }

    /**
     * Returns the signatures of the package or null if it's not signed.
     *
     * @param pkgInfo The package info of the application.
     * @return List SHA256 digest of the signatures
     */
    private fun getSignatures(pkgInfo: PackageInfo): List<String>? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = pkgInfo.signingInfo ?: return null
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures
        }
            ?.map { Hash.sha256(it.toByteArray()) }
            ?.toList()
    }

    /**
     * On Android 13+ the ApplicationInfo generated by getPackageArchiveInfo doesn't
     * have sourceDir which breaks assets loading (used for getting icon here).
     */
    private fun ApplicationInfo.fixBasePaths(apkPath: String) {
        if (sourceDir == null) {
            sourceDir = apkPath
        }
        if (publicSourceDir == null) {
            publicSourceDir = apkPath
        }
    }

    private data class ExtensionInfo(
        val packageInfo: PackageInfo,
        val isShared: Boolean,
    )
}
