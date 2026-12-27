package eu.kanade.tachiyomi.extension.model

import dev.icerock.moko.resources.StringResource
import tachiyomi.i18n.kmk.KMR

/** KMK: why an extension that is installed can't be used. */
enum class ExtensionLoadProblem(val explanation: StringResource) {
    NEEDS_UPDATE(KMR.strings.ext_not_loaded_needs_update),
    NEEDS_NEWER_APP(KMR.strings.ext_not_loaded_needs_newer_app),
    BROKEN(KMR.strings.ext_not_loaded_broken),
    BLOCKED(KMR.strings.ext_not_loaded_blocked),
    ;

    companion object {
        fun ofLibVersion(version: Double?, supported: List<Double>): ExtensionLoadProblem = when {
            version == null -> BROKEN
            version > supported.max() -> NEEDS_NEWER_APP
            else -> NEEDS_UPDATE
        }

        /** Code written for another version of the app fails to link, while a damaged file misses its own classes. */
        fun ofError(error: Throwable): ExtensionLoadProblem =
            if (generateSequence(error) { it.cause }.take(5).any { it is LinkageError }) NEEDS_UPDATE else BROKEN
    }
}

/** @param extension what to show and uninstall. Its code was never run, or stopped with an error. */
data class ExtensionNotLoaded(val extension: Extension.Untrusted, val problem: ExtensionLoadProblem)
