package eu.kanade.tachiyomi.data.sync.optional

import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.sync.SyncManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okio.ByteString.Companion.encodeUtf8
import tachiyomi.data.Database
import tachiyomi.data.DatabaseHandler
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK: device-only. The baseline must never be restored as an ordinary preference.
internal class SyncStore(val scope: String, val db: DatabaseHandler) {
    private fun prefix(section: String) = "kmk-sync:$scope:$section:"

    fun readFrom(database: Database, section: String): String? {
        val chunks = database.app_state_valueQueries.syncChunks(prefix(section) + "*").executeAsList()
        return if (chunks.isEmpty()) null else chunks.joinToString("")
    }

    suspend fun read(section: String) = db.await { readFrom(this, section) }

    // Below CursorWindow size, even for non-ASCII text. Never split a surrogate pair.
    fun writeTo(database: Database, section: String, value: String?) {
        val key = prefix(section)
        val queries = database.app_state_valueQueries
        queries.deleteSyncChunks(key + "*")
        if (value == null) return
        var start = 0
        while (start < value.length) {
            var end = minOf(start + 100_000, value.length)
            if (value[end - 1].isHighSurrogate()) end--
            require(end > start)
            queries.upsert(key + start.toString().padStart(10, '0'), value.substring(start, end))
            start = end
        }
    }

    companion object {
        fun active(prefs: SyncPreferences, db: DatabaseHandler = Injekt.get()): SyncStore {
            val identity = when (SyncManager.SyncService.fromInt(prefs.syncService.get())) {
                SyncManager.SyncService.GOOGLE_DRIVE -> listOf("drive", prefs.googleDriveAccount.get().trim().lowercase())
                SyncManager.SyncService.WEB_DAV -> listOf(
                    "dav",
                    prefs.webDavUrl.get(),
                    prefs.webDavFolder.get(),
                    prefs.webDavUsername.get(),
                )
                SyncManager.SyncService.SYNCYOMI -> listOf("yomi", prefs.clientHost.get(), prefs.clientAPIKey.get())
                else -> error("Sync disabled")
            }
            check(identity[1].isNotBlank() && (identity.first() != "yomi" || identity.last().isNotBlank()))
            return SyncStore(Json.encodeToString(identity).encodeUtf8().sha256().hex(), db)
        }
    }
}

internal object SyncReview {
    private val revision = MutableStateFlow(0L)
    val changed: StateFlow<Long> = revision

    fun notifyChange() = revision.update { it + 1 }

    suspend fun current(): TrackingReview? {
        val prefs = Injekt.get<SyncPreferences>()
        if (!prefs.isSyncEnabled() || !prefs.trackedMangaSyncEnabled().get()) return null
        val store = SyncStore.active(prefs)
        val raw = store.read("review") ?: return null
        check(SyncStore.active(prefs).scope == store.scope)
        val record = Json.decodeFromString<ReviewRecord>(raw)
        return record.review.copy(approved = record.picks != null)
    }

    suspend fun approve(
        token: String,
        picks: Map<String, Pick>,
        prefs: SyncPreferences = Injekt.get(),
        db: DatabaseHandler = Injekt.get(),
    ) {
        val store = SyncStore.active(prefs, db)
        store.db.await(inTransaction = true) {
            check(prefs.trackedMangaSyncEnabled().get() && SyncStore.active(prefs, db).scope == store.scope)
            val record = Json.decodeFromString<ReviewRecord>(checkNotNull(store.readFrom(this, "review")))
            check(record.review.token == token && record.picks == null)
            check(record.review.conflicts.map { it.id }.toSet() == picks.keys)
            store.writeTo(this, "review", Json.encodeToString(record.copy(picks = record.priorPicks + picks)))
        }
        notifyChange()
    }
}
