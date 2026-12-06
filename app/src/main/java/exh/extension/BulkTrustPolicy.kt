package exh.extension

import eu.kanade.tachiyomi.extension.model.Extension

// KMK -->

/** Rules for trusting several reviewed extensions at once. Trust is still saved one extension at a time. */
object BulkTrustPolicy {

    /** The review screen is offered only when there is more than one extension to trust. */
    const val MIN_FOR_REVIEW = 2

    /** What was reviewed: a newer version or a different signature is a different extension. */
    fun identity(extension: Extension.Untrusted) = "${extension.pkgName}:${extension.versionCode}:${extension.signatureHash}"

    /** The signing key most of the list shares; null when no key is shared by more than one extension. */
    fun commonKey(extensions: List<Extension.Untrusted>): String? = extensions
        .groupingBy { it.signatureHash }
        .eachCount()
        .filterValues { it > 1 }
        .maxByOrNull { it.value }
        ?.key

    /** A short, readable form of a signing key. */
    fun shortKey(signatureHash: String): String =
        if (signatureHash.length <= 10) signatureHash else "${signatureHash.take(4)}…${signatureHash.takeLast(4)}"

    data class Decision(val toTrust: List<Extension.Untrusted>, val listChanged: Boolean)

    /**
     * Trust only what was reviewed and ticked, and only while it is still untrusted exactly as reviewed. Anything that
     * changed, or anything new that was never shown, is left for another review.
     */
    fun decide(
        reviewed: List<Extension.Untrusted>,
        ticked: Set<String>,
        current: List<Extension.Untrusted>,
    ): Decision {
        val currentIds = current.mapTo(mutableSetOf(), ::identity)
        val reviewedIds = reviewed.mapTo(mutableSetOf(), ::identity)
        val toTrust = reviewed.filter { identity(it) in ticked && identity(it) in currentIds }
        val changed = reviewed.any { identity(it) in ticked && identity(it) !in currentIds } ||
            current.any { identity(it) !in reviewedIds }
        return Decision(toTrust, changed)
    }
}

// KMK <--
