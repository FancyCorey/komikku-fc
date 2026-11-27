package eu.kanade.tachiyomi.util

import android.content.Context
import android.os.Build
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.WebViewUtil
import eu.kanade.tachiyomi.util.system.toShareIntent
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.UUID

class CrashLogUtil(
    private val context: Context,
    extensionManager: ExtensionManager? = null,
    private val preferences: BasePreferences = Injekt.get(),
) {

    private val resolvedExtensionManager by lazy { extensionManager ?: Injekt.get<ExtensionManager>() }

    suspend fun dumpLogs(exception: Throwable? = null) {
        try {
            val file = File(context.cacheDir, "komikku_crash_logs-${UUID.randomUUID()}.txt")
            collectAndShareCrashLog(
                file = file,
                collect = { output ->
                    output.writeText(getDebugInfo() + "\n\n")
                    getExtensionsInfo()?.let { output.appendText("$it\n\n") }
                    exception?.let { output.appendText("$it\n\n") }

                    val process = Runtime.getRuntime()
                        .exec(arrayOf("logcat", "*:E", "-d", "-v", "year", "-v", "zone", "-f", output.absolutePath))
                    try {
                        runInterruptible { process.waitFor() }
                    } finally {
                        process.destroy()
                        runCatching { process.inputStream.close() }
                        runCatching { process.errorStream.close() }
                        runCatching { process.outputStream.close() }
                    }
                },
                share = { output ->
                    val uri = output.getUriCompat(context)
                    context.startActivity(uri.toShareIntent(context, "text/plain"))
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            withUIContext { context.toast("Failed to get logs") }
        }
    }

    fun getDebugInfo(): String {
        return """
            App ID: ${BuildConfig.APPLICATION_ID}
            App version: ${BuildConfig.VERSION_NAME} (${BuildConfig.COMMIT_SHA}, ${BuildConfig.VERSION_CODE}, ${BuildConfig.BUILD_TIME})
            Build version: ${BuildConfig.COMMIT_COUNT}
            Installation ID: ${preferences.installationId().get()}
            Android version: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}; build ${Build.DISPLAY})
            Device brand: ${Build.BRAND}
            Device manufacturer: ${Build.MANUFACTURER}
            Device name: ${Build.DEVICE} (${Build.PRODUCT})
            Device model: ${Build.MODEL}
            WebView: ${WebViewUtil.getVersion(context)}
            Current time: ${OffsetDateTime.now(ZoneId.systemDefault())}
        """.trimIndent()
    }

    internal fun getExtensionsInfo(): String? {
        val extensionManager = resolvedExtensionManager
        val availableExtensions = extensionManager.availableExtensionsFlow.value.associateBy { it.pkgName }

        val extensionInfoList = extensionManager.installedExtensionsFlow.value
            .sortedBy { it.name }
            .mapNotNull {
                val availableExtension = availableExtensions[it.pkgName]
                val hasUpdate = (availableExtension?.versionCode ?: 0) > it.versionCode

                if (!hasUpdate && !it.isObsolete) return@mapNotNull null

                """
                    - ${it.name}
                      Installed: ${it.versionName} / Available: ${availableExtension?.versionName ?: "?"}
                      Orphaned: ${it.isObsolete}
                """.trimIndent()
            }

        return if (extensionInfoList.isNotEmpty()) {
            (listOf("Problematic extensions:") + extensionInfoList)
                .joinToString("\n")
        } else {
            null
        }
    }
}

internal suspend fun collectAndShareCrashLog(
    file: File,
    collect: suspend (File) -> Int,
    share: (File) -> Unit,
) {
    var handedOff = false
    try {
        val exitCode = withIOContext { collect(file) }
        check(exitCode == 0) { "Logcat exited with status $exitCode" }
        withUIContext {
            ensureActive()
            share(file)
            handedOff = true
        }
    } finally {
        if (!handedOff) {
            withContext(NonCancellable + Dispatchers.IO) { runCatching { file.delete() } }
        }
    }
}
