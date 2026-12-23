// KMK --> v0.9.6: Comick tracker ported from Mihon (mihonapp/mihon, Apache-2.0) and adapted to Komikku.
package eu.kanade.tachiyomi.data.track.comick

import java.util.Base64

// Comick identifies titles by 8-character HIDs. Each decodes to exactly 48 bits, so the numeric remote ID that tracks
// store is reversible (never a hash) and matches Mihon's, so backups move between the apps.
internal fun String.asHidToLong(): Long {
    require(this.length == 8) { "HID must be 8 characters for decoding, got ${this.length}" }
    return Base64.getUrlDecoder()
        .decode(this)
        .fold(0L) { acc, b ->
            (acc shl 8) or (b.toLong() and 0xFF)
        }
}

internal fun Long.toHid(): String {
    require(this in 0 until (1L shl 48)) { "Long not in 48-bit range for HID conversion" }
    return Base64.getUrlEncoder()
        .encodeToString(
            ByteArray(6) {
                (this shr (8 * (5 - it))).toByte()
            },
        )
}

internal fun Long.toApiListStatus() = when (this) {
    Comick.READING -> 1
    Comick.COMPLETED -> 2
    Comick.ON_HOLD -> 3
    Comick.DROPPED -> 4
    Comick.PLAN_TO_READ -> 5
    else -> throw NotImplementedError("Unknown status: $this")
}

internal fun Long.fromApiListStatus() = when (this) {
    1L -> Comick.READING
    2L -> Comick.COMPLETED
    3L -> Comick.ON_HOLD
    4L -> Comick.DROPPED
    5L -> Comick.PLAN_TO_READ
    else -> throw NotImplementedError("Unknown status: $this")
}

/** The user approved the sign-in without a permission Komikku needs to keep their list in sync. */
class ComickMissingScopesException(message: String) : Exception(message)
// KMK <--
