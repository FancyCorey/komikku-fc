package eu.kanade.tachiyomi.data.sync.optional

import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.models.Backup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okio.ByteString.Companion.encodeUtf8
import tachiyomi.data.DatabaseHandler
import java.util.UUID

// One instance per sync. Re-plan on every remote revision, including a conditional-write retry.
internal class OptionalSync(
    private val db: DatabaseHandler,
    private val prefs: SyncPreferences,
    private val options: SyncSettings,
) {
    private val store = SyncStore.active(prefs, db)
    private var tracking: Accepted? = null
    private var pages: SavedShelf? = null
    var reviewRequired = false
        private set

    private data class Accepted(
        val local: TrackingSnapshot,
        val desired: TrackingSnapshot,
        val wire: String,
        val baseline: String?,
    )

    var trackingDeferred = false
        private set

    var savedFull = false
        private set

    fun checkConsent() {
        check(options == prefs.getSyncSettings() && store.scope == SyncStore.active(prefs, db).scope)
    }

    suspend fun prepare(ordinary: Backup, remote: Backup?): Backup {
        checkConsent()
        tracking = null
        pages = null
        reviewRequired = false
        savedFull = false
        val saved = if (options.savedPages) {
            try {
                val incoming = SavedShelf.decode(remote?.savedForYou)
                val local = SavedShelf.decode(store.read("pages"))
                val merged = local.merge(incoming)
                merged.encode().also { pages = merged }
            } catch (_: IllegalArgumentException) {
                // Capacity or an id collision: retain both shelves and let ordinary sync continue.
                savedFull = true
                remote?.savedForYou
            }
        } else {
            remote?.savedForYou
        }
        trackingDeferred = false
        if (options.trackedManga) {
            try {
                plan(remote?.syncedTracking)
            } catch (_: IllegalArgumentException) {
                // Incompatible or incomplete input must not erase the remote copy or stop library sync.
                trackingDeferred = true
                tracking = null
            }
        }
        currentCoroutineContext().ensureActive()
        checkConsent()
        return ordinary.copy(syncedTracking = tracking?.wire ?: remote?.syncedTracking, savedForYou = saved)
    }

    private suspend fun plan(incoming: String?) {
        val original = TrackingGraph.capture(db)
        val privacy = LocalOnly(original)
        val local = privacy.visible(original.portableOnly())
        TrackingGraph.validate(local)
        val prior = store.read("base")
        val remote = decode(incoming)
        val shared = remote?.snapshot?.let(privacy::visible)
        val base = prior?.let {
            val previous = checkNotNull(decode(it))
            privacy.visible(previous.snapshot).takeIf {
                remote != null && remote.lineage == previous.lineage && remote.descendsFrom(prior, checkNotNull(incoming))
            }
        }
        val record = store.read("review")?.let { Json.decodeFromString<ReviewRecord>(it) }
        if (prior == null && incoming == null && local == TrackingSnapshot()) {
            if (record != null) review(null)
            return
        }
        val token = approvalToken(store.scope, prior, Json.encodeToString(local), incoming)
        val pending = record?.takeIf { it.review.token == token }
        val approval = pending?.picks
        val choices = approval ?: pending?.priorPicks.orEmpty()
        val result = TrackingMerge.merge(base, local, shared, choices)
        if (result.conflicts.isNotEmpty() || (base == null && approval == null)) {
            reviewRequired = true
            val preview = TrackingReview(
                token,
                result.conflicts,
                local.works.size,
                shared?.works?.size ?: 0,
                result.snapshot.works.size,
                base == null,
                result.snapshot.previewAgainst(local) + local.previewAgainst(shared ?: TrackingSnapshot())
                    .filter { it.startsWith("+ ") }.map { "↑ " + it.drop(2) },
            )
            if (record?.review != preview || approval != null) review(ReviewRecord(preview, priorPicks = choices))
            return
        }
        val combined = privacy.preserve(result.snapshot, remote?.snapshot)
        TrackingGraph.validate(combined)
        val desired = result.snapshot.withLocalOnly(original)
        if (remote?.snapshot == combined && incoming == prior && record == null &&
            desired.copy(removed = emptyList()) == original
        ) {
            return
        }
        val lineage = remote?.lineage ?: UUID.randomUUID().toString()
        val ancestors = if (remote != null && incoming != null) {
            (listOf(incoming.revision()) + remote.ancestors).take(128)
        } else {
            emptyList()
        }
        val wire = if (remote?.snapshot == combined) {
            checkNotNull(incoming)
        } else {
            Json.encodeToString(TrackingWire(lineage, combined, 1, ancestors))
        }
        try {
            TrackingGraph.preflight(db, original, desired)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalStateException) {
            // A split can leave older history without a unique new owner. Give the reader
            // their full choice again; do not repeatedly submit an impossible approval.
            checkConsent()
            if (approval != null && pending != null) {
                val choicesAgain = TrackingMerge.merge(base, local, shared)
                val preview = pending.review.copy(
                    conflicts = choicesAgain.conflicts,
                    preview = listOf("Could not move earlier tracking details. Keep the current group or review it on this device.") +
                        choicesAgain.snapshot.previewAgainst(local),
                )
                review(ReviewRecord(preview))
                reviewRequired = true
            } else {
                trackingDeferred = true
            }
            return
        }
        require(wire.encodeToByteArray().size <= TRACKING_LIMIT)
        tracking = Accepted(original, desired, wire, prior)
    }

    private suspend fun review(record: ReviewRecord?) {
        db.await(inTransaction = true) {
            checkConsent()
            store.writeTo(this, "review", record?.let { Json.encodeToString(it) })
        }
        SyncReview.notifyChange()
    }

    // Never advance an ancestor on failed upload. Local edits during transport must survive.
    suspend fun finish() {
        checkConsent()
        val accepted = tracking
        if (accepted != null) {
            TrackingGraph.apply(db, accepted.local, accepted.desired) {
                checkConsent()
                check(store.readFrom(this, "base") == accepted.baseline)
                if (accepted.wire != accepted.baseline) store.writeTo(this, "base", accepted.wire)
                store.writeTo(this, "review", null)
            }
            SyncReview.notifyChange()
        }
        pages?.let { sent ->
            db.await(inTransaction = true) {
                checkConsent()
                val current = store.readFrom(this, "pages")
                val updated = SavedShelf.decode(current).merge(sent).encode()
                if (current != updated) store.writeTo(this, "pages", updated)
            }
            SavedPages.notifyChange()
        }
    }

    companion object {
        const val TRACKING_LIMIT = 12_000_000

        fun approvalToken(vararg parts: String?): String = parts.joinToString(":") {
            it?.encodeUtf8()?.sha256()?.hex() ?: "-"
        }.encodeUtf8().sha256().hex()

        fun decode(raw: String?): TrackingWire? {
            if (raw == null) return null
            require(raw.length <= TRACKING_LIMIT && raw.encodeToByteArray().size <= TRACKING_LIMIT)
            val wire = Json.decodeFromString<TrackingWire>(raw)
            require(wire.version == 1 && UUID.fromString(wire.lineage).toString() == wire.lineage)
            require(wire.ancestors.size <= 128 && wire.ancestors.all { it.length == 64 })
            TrackingGraph.validate(wire.snapshot)
            require(wire.snapshot.portableOnly() == wire.snapshot)
            return wire
        }
    }
}
