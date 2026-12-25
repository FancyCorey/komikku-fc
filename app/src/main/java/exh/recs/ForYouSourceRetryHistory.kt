package exh.recs

import exh.recs.evaluation.SourceAutoRecheckPolicy.InstalledSourceIdentity
import tachiyomi.core.common.preference.Preference

/** For You retry counts belong to one installed version of one source. */
internal class ForYouSourceRetryHistory(private val preference: Preference<Set<String>>) {

    data class Snapshot(val hidden: Set<Long>, val updated: Set<Long>, val recorded: Set<Long>)

    fun snapshot(installed: Map<Long, InstalledSourceIdentity>): Snapshot {
        if (installed.isEmpty()) return Snapshot(emptySet(), emptySet(), emptySet())
        val records = preference.get()
        val held = records.filterTo(hashSetOf()) { it.endsWith("|$MAX_RETRIES") }
        val heldOwners = held.mapTo(hashSetOf()) { it.substringBeforeLast('|').substringBeforeLast('|') + "|" }
        val hidden = installed.keys.filterTo(mutableSetOf()) { (key(it, installed.getValue(it)) + MAX_RETRIES) in held }
        val recorded = records.mapNotNullTo(mutableSetOf()) { it.substringBefore('|').toLongOrNull() }
        val updated = installed.keys.filterTo(mutableSetOf()) {
            it !in hidden && ownerKey(it, installed.getValue(it)) in heldOwners
        }
        return Snapshot(hidden, updated, recorded)
    }

    /** Returns true when the result must be hidden instead of published as a row. */
    fun recordResult(
        sourceId: Long,
        identity: InstalledSourceIdentity,
        succeeded: Boolean,
        failedRetry: Boolean,
    ): Boolean = synchronized(writeLock) {
        val records = preference.get()
        val versionKey = key(sourceId, identity)
        val matching = records.filter { it.startsWith(versionKey) }
        val retries = matching.maxOfOrNull { it.substringAfterLast('|').toIntOrNull()?.coerceIn(0, MAX_RETRIES) ?: 0 } ?: 0
        // Only a search that works ends the rest. An older request that fails late cannot restart the count.
        if (retries == MAX_RETRIES && !succeeded) return@synchronized true
        val next = when {
            succeeded -> 0
            failedRetry -> retries + 1
            else -> retries
        }
        // Keep a newer version's result if an older request finishes concurrently.
        val owner = ownerKey(sourceId, identity)
        val expired = records.filter { entry ->
            entry.startsWith(owner) &&
                entry.removePrefix(owner).substringBefore('|').toLongOrNull()?.let { it < identity.versionCode } == true
        }
        val retained = records - matching.toSet() - expired.toSet()
        val updated = if (next > 0) retained + (versionKey + next) else retained
        if (updated != records) preference.set(updated)
        next == MAX_RETRIES
    }

    private fun key(sourceId: Long, identity: InstalledSourceIdentity) =
        ownerKey(sourceId, identity) + identity.versionCode + "|"

    private fun ownerKey(sourceId: Long, identity: InstalledSourceIdentity) =
        "$sourceId|${identity.pkgName}|${identity.signatureHash}|"

    private companion object {
        const val MAX_RETRIES = 3
        val writeLock = Any()
    }
}
