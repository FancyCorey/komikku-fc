package eu.kanade.tachiyomi.extension.util

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import eu.kanade.domain.base.BasePreferences.ExtensionInstaller
import eu.kanade.tachiyomi.extension.model.Extension
import rikka.shizuku.Shizuku

/**
 * KMK: tells which extension updates install without asking the user anything.
 *
 * Idea from xkana-shii/komikku and Mihon #4466, both Apache 2.0.
 */
internal class SilentExtensionUpdates(
    private val sdk: Int = Build.VERSION.SDK_INT,
    private val shizukuReady: () -> Boolean = ::isShizukuReady,
    private val mayReplace: (packageName: String) -> Boolean,
) {
    constructor(context: Context) : this(mayReplace = context::mayReplaceSilently)

    /** False when no extension can be updated this way with [installer]. */
    fun isPossibleWith(installer: ExtensionInstaller): Boolean = when (installer) {
        ExtensionInstaller.PRIVATE, ExtensionInstaller.SHIZUKU -> true
        ExtensionInstaller.PACKAGEINSTALLER -> sdk >= Build.VERSION_CODES.S
        ExtensionInstaller.LEGACY -> false
    }

    /** An extension stays where it is: inside the app, or installed on the device. */
    fun canUpdate(extension: Extension.Installed, installer: ExtensionInstaller): Boolean =
        isPossibleWith(installer) && when (installer) {
            ExtensionInstaller.PRIVATE -> !extension.isShared
            ExtensionInstaller.SHIZUKU -> extension.isShared && shizukuReady()
            ExtensionInstaller.PACKAGEINSTALLER -> extension.isShared && mayReplace(extension.pkgName)
            ExtensionInstaller.LEGACY -> false
        }
}

private fun isShizukuReady(): Boolean = runCatching {
    Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
}.getOrDefault(false)

/** Android only skips its question for packages this app installed, and that aren't made for a much older Android. */
private fun Context.mayReplaceSilently(packageName: String): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    return try {
        val source = packageManager.getInstallSourceInfo(packageName)
        // Another app that owns the updates is asked about first
        val owner = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) source.updateOwnerPackageName else null
        (owner ?: source.installingPackageName) == this.packageName &&
            packageManager.getApplicationInfo(packageName, 0).targetSdkVersion >= minimumTargetSdk(Build.VERSION.SDK_INT)
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}

/** From the documentation of PackageInstaller.SessionParams.setRequireUserAction. */
internal fun minimumTargetSdk(sdk: Int): Int = when (sdk) {
    Build.VERSION_CODES.S, Build.VERSION_CODES.S_V2 -> 29
    Build.VERSION_CODES.TIRAMISU -> 30
    Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> 31
    else -> sdk - 2
}
