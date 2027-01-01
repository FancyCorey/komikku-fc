package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.models.Backup
import okio.ByteString.Companion.encodeUtf8

// KMK: confirmation is bound to the account, file and exact set of library events.
internal object DriveRemovalGuard {
    data class Review(val here: Int, val cloud: Int, val fingerprint: String)

    fun review(scope: String, local: Backup, remote: Backup, merged: Backup): Review? {
        val removals = merged.backupManga.filterNot { it.favorite }.associateBy { it.source to it.url }
        if (removals.isEmpty()) return null
        val events = mutableListOf<String>()
        var large = false
        fun count(side: String, backup: Backup): Int {
            var total = 0
            var removed = 0
            for (row in backup.backupManga) {
                if (!row.favorite) continue
                total++
                val event = removals[row.source to row.url] ?: continue
                removed++
                events.add("$side|${row.source}|${row.url.encodeUtf8().sha256().hex()}|${row.favoriteModifiedAt}|${event.favoriteModifiedAt}")
            }
            if (removed > 0 && (removed == total || removed >= 50 || (removed >= 5 && removed * 5 >= total))) large = true
            return removed
        }
        val here = count("local", local)
        val cloud = count("cloud", remote)
        if (!large) return null
        return Review(here, cloud, ("$scope\u0000" + events.sorted().joinToString()).encodeUtf8().sha256().hex())
    }

    // The settings screen knows the owner before Drive resolves the file. Keep only hashes in memory.
    fun owner(account: String, deviceId: String, options: SyncSettings): String =
        listOf(account, deviceId, options.ordinaryIdentity()).joinToString("\u0000").encodeUtf8().sha256().hex()

    private var currentOwner: String? = null
    private var pendingReview: Review? = null
    private var approved: Review? = null
    private var generation = 0L

    @Synchronized
    fun pending(owner: String): Review? = pendingReview?.takeIf { owner == currentOwner }

    @Synchronized
    fun approve(owner: String, item: Review): Boolean {
        // Even an identical replacement review invalidates a dialog left open by a previous run.
        if (currentOwner != owner || pendingReview !== item) return false
        pendingReview = null
        approved = item
        return true
    }

    /** Call once per doSync, before the first read. Never recreate this inside the 412 retry loop. */
    @Synchronized
    fun beginSync(owner: String): Session {
        val grant = approved?.takeIf { currentOwner == owner }
        approved = null
        pendingReview = null
        currentOwner = owner
        generation++
        return SyncSession(generation, grant)
    }

    interface Session {
        /** Use the full journal scope (including file ID) on every attempt. */
        fun check(scope: String, local: Backup, remote: Backup, merged: Backup)
    }

    private class SyncSession(private val run: Long, private var grant: Review?) : Session {
        override fun check(scope: String, local: Backup, remote: Backup, merged: Backup) {
            val item = review(scope, local, remote, merged)
            synchronized(DriveRemovalGuard) {
                if (run != generation || pendingReview != null || approved != null) {
                    throw DriveFailure(DriveIssue.CONFLICT)
                }
                if (item == null) {
                    grant = null
                } else if (item != grant) {
                    grant = null
                    pendingReview = item
                    throw DriveFailure(DriveIssue.REMOVALS)
                }
            }
        }
    }
}
