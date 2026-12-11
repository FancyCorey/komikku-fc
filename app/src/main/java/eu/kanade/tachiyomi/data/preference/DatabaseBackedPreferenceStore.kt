package eu.kanade.tachiyomi.data.preference

import eu.kanade.domain.source.service.SourcePreferences
import exh.recs.matching.GroupJoinConfirmations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.util.system.logcat

// KMK -->
/**
 * Keeps large app data in the database instead of the main settings file.
 *
 * Android loads the whole settings file into memory and rewrites all of it on every settings change, so a few lists of saved data
 * made every toggle in the app write close to a megabyte. These keys behave exactly like settings to the rest of the app, backups
 * included, but are stored in the database. Values move over from the settings file the first time they are read.
 */
class DatabaseBackedPreferenceStore(
    private val delegate: PreferenceStore,
    private val backend: Backend,
    private val keys: Map<String, Kind> = MOVED_KEYS,
    private val writeScope: CoroutineScope = defaultWriteScope(),
) : PreferenceStore by delegate {

    enum class Kind { STRING, STRING_SET }

    /** Where the values are stored. */
    interface Backend {
        fun loadAll(): Map<String, String>

        /** Saves [values] and removes the keys in [removed], all together. */
        fun write(values: Map<String, String>, removed: Set<String>)
    }

    private val lock = Any()
    // Never hold the mutation lock during disk I/O. A UI edit can supersede an in-flight commit.
    private val revisions = mutableMapOf<String, Long>()
    private val unsaved = mutableSetOf<String>()
    private val unknownSets = mutableSetOf<String>()
    private val fallback = mutableSetOf<String>()
    private val unreadable = mutableSetOf<String>()
    private val pendingKeys = keys.keys.associateWith { Preference.appStateKey("pending_$it") }
    private val state by lazy { MutableStateFlow(load()) }

    /** Values committed during a database outage take precedence over old database rows. An ordinary
     * XML copy is older than the database. A pending deletion must survive a restart as well.
     */
    private fun load(): Map<String, String> {
        val settings = delegate.getAll()
        val stored = try {
            backend.loadAll().filterKeys { it in keys }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Could not read saved app data" }
            fallback.addAll(keys.keys)
            emptyMap()
        }
        val result = stored.toMutableMap()
        val removed = mutableSetOf<String>()
        val cleanup = mutableSetOf<String>()
        val pending = mutableSetOf<String>()
        for ((key, kind) in keys) {
            val raw = settings[key]
            val xml = when (kind) {
                Kind.STRING -> raw as? String
                Kind.STRING_SET -> (raw as? Set<*>)?.takeIf { set -> set.all { it is String } }
                    ?.filterIsInstance<String>()?.toSet()?.let(::encodeSet)
            }
            val journal = settings[pendingKeys.getValue(key)]
            when {
                journal == DELETED -> {
                    result.remove(key)
                    removed += key
                    pending += key
                }
                journal is String && journal.startsWith(ADDED) && kind == Kind.STRING_SET -> {
                    // The app could only see the new pins during an outage. Preserve existing ones too.
                    runCatching {
                        val original = stored[key]?.let(::decodeSet).orEmpty()
                        result[key] = encodeSet(original + decodeSet(journal.drop(1)))
                        pending += key
                    }.onFailure { unreadable += key }
                }
                journal is String && journal.startsWith(SAVED) -> {
                    result[key] = journal.drop(1)
                    pending += key
                }
                journal != null && journal != "" -> unreadable += key
                key in stored -> Unit
                xml != null -> result[key] = xml
                raw != null -> unreadable += key
            }
            if (kind == Kind.STRING_SET && key in result && runCatching { decodeSet(result.getValue(key)) }.isFailure) {
                unreadable += key
            }
            if (xml != null && key !in unreadable) cleanup += key
        }
        val ownership = GroupJoinConfirmations.PREFERENCE_KEY
        val legacy = GroupJoinConfirmations.LEGACY_PREFERENCE_KEY
        if (ownership in keys && ownership !in unreadable && settings[legacy] is String) {
            if (ownership !in result && ownership !in removed) result[ownership] = settings[legacy] as String
            cleanup += legacy
        }
        if (result[ownership]?.let { !GroupJoinConfirmations.isValidLog(it) } == true) {
            unreadable += ownership
            cleanup.remove(legacy)
            cleanup.remove(ownership)
        }
        if (fallback.isNotEmpty()) {
            // Never mistake missing XML for authoritative empty ownership or a complete backup.
            unknownSets.addAll(
                keys.filter { (key, kind) ->
                    kind == Kind.STRING_SET && key !in pending && key !in unreadable
                }.keys,
            )
            unknownSets.addAll(pending.filter { (settings[pendingKeys.getValue(it)] as? String)?.startsWith(ADDED) == true })
            unreadable.addAll(keys.keys)
            return result
        }
        val moved = result.filter { (key, value) -> key !in unreadable && stored[key] != value }
        try {
            if (moved.isNotEmpty() || removed.isNotEmpty()) backend.write(moved, removed)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Keeping original settings until migration succeeds" }
            fallback.addAll(keys.keys)
            return result
        }
        cleanup.forEach { delegate.getString(it).delete() }
        // Acknowledge replay durably before a newer write can make the pending value stale.
        for (key in pending - unreadable) {
            val record = delegate.getString(pendingKeys.getValue(key))
            if (runCatching { record.commit("") }.getOrDefault(false)) record.delete() else fallback += key
        }
        return result
    }

    internal fun isReadable(key: String): Boolean {
        state.value // Initialize the migration before inspecting its result.
        return key !in unreadable
    }

    internal fun checkBackupReadable(): Map<String, *> {
        check(keys.keys.all { Preference.isAppState(it) || isReadable(it) }) { "App settings are unavailable" }
        val current = state
        return synchronized(lock) {
            val (snapshot, outstanding) = synchronized(revisions) { current.value to unsaved.toList() }
            for (key in outstanding) {
                if (Preference.isAppState(key)) continue
                check(persist(key, snapshot[key])) { "App settings could not be saved" }
                markSaved(key, snapshot[key])
            }
            merged(snapshot)
        }
    }

    private fun markSaved(key: String, saved: String?) {
        synchronized(revisions) {
            if (state.value[key] == saved) unsaved.remove(key)
        }
    }

    private fun persist(key: String, value: String?): Boolean {
        if (key !in fallback) {
            try {
                if (value == null) backend.write(emptyMap(), setOf(key)) else backend.write(mapOf(key to value), emptySet())
                return true
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Saving a pending setting for recovery" }
                fallback += key
            }
        }
        // Keep using this record until the next startup so a recovered database cannot outrun it.
        return try {
            val record = when {
                value == null -> DELETED
                key in unknownSets -> ADDED + value
                else -> SAVED + value
            }
            delegate.getString(pendingKeys.getValue(key)).commit(record)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Could not save a pending setting" }
            false
        }
    }

    private fun enqueue(key: String, value: String?) {
        val current = state
        synchronized(revisions) {
            revisions[key] = (revisions[key] ?: 0L) + 1L
            unsaved += key
            current.update { if (value == null) it - key else it + (key to value) }
        }
        writeScope.launch {
            synchronized(lock) {
                // A queued write must never reapply an older value after a commit.
                val latest = synchronized(revisions) {
                    if (key !in unsaved) return@launch
                    state.value[key]
                }
                if (persist(key, latest)) {
                    markSaved(key, latest)
                } else {
                    logcat(LogPriority.ERROR) { "Saved app data could not be written" }
                }
            }
        }
    }

    private inner class Stored<T>(
        private val key: String,
        private val default: T,
        private val encode: (T) -> String,
        private val decode: (String) -> T,
    ) : Preference<T> {
        override fun key() = key
        override fun get(): T = state.value[key]?.let { runCatching { decode(it) }.getOrNull() } ?: default
        override fun set(value: T) = enqueue(key, encode(value))
        override fun commit(value: T): Boolean {
            val encoded = encode(value)
            val current = state
            return synchronized(lock) {
                val before = synchronized(revisions) { revisions[key] }
                if (!persist(key, encoded)) return@synchronized false
                synchronized(revisions) {
                    if (before == revisions[key]) {
                        current.update { it + (key to encoded) }
                        unsaved.remove(key)
                    }
                }
                true
            }
        }
        override fun isSet() = key in state.value
        override fun delete() = enqueue(key, null)
        override fun defaultValue() = default
        override fun changes(): Flow<T> = state.map { get() }.distinctUntilChanged()
        override fun stateIn(scope: CoroutineScope): StateFlow<T> = changes().stateIn(scope, SharingStarted.Eagerly, get())
    }

    override fun getString(key: String, defaultValue: String): Preference<String> {
        if (keys[key] != Kind.STRING) return delegate.getString(key, defaultValue)
        return Stored(key, defaultValue, { it }, { it })
    }

    override fun getStringSet(key: String, defaultValue: Set<String>): Preference<Set<String>> {
        if (keys[key] != Kind.STRING_SET) return delegate.getStringSet(key, defaultValue)
        return Stored(key, defaultValue, ::encodeSet, ::decodeSet)
    }

    override fun commitStrings(values: Map<String, String>): Boolean {
        val (moved, others) = values.entries.partition { keys[it.key] == Kind.STRING }
        val savedOthers = others.isEmpty() || delegate.commitStrings(others.associate { it.key to it.value })
        return moved.fold(savedOthers) { ok, (key, value) -> getString(key).commit(value) && ok }
    }

    /** Backups and restores see these keys as ordinary settings. */
    override fun getAll(): Map<String, *> = merged(state.value)

    private fun merged(stored: Map<String, String>): Map<String, *> {
        val decoded = stored.mapNotNull { (key, value) ->
            key to when (keys[key]) {
                Kind.STRING_SET -> runCatching { decodeSet(value) }.getOrNull() ?: return@mapNotNull null
                else -> value
            }
        }.toMap()
        return delegate.getAll().filterKeys { it !in keys && it !in pendingKeys.values } + decoded
    }

    companion object {
        private const val ADDED = ">"
        private const val SAVED = "+"
        private const val DELETED = "-"

        const val PREVIEW_KEY = "recommendation_for_you_preview_snapshot"

        val MOVED_KEYS: Map<String, Kind> = mapOf(
            GroupJoinConfirmations.PREFERENCE_KEY to Kind.STRING,
            PREVIEW_KEY to Kind.STRING,
            "source_evaluation_continuation_cursor" to Kind.STRING,
            "recommendation_pinned_source_ids" to Kind.STRING_SET,
            Preference.appStateKey("download_folder_ownership") to Kind.STRING_SET,
            SourcePreferences.SAME_NAME_GROUPS_KEPT_APART_PREF_KEY to Kind.STRING_SET,
        )

        private val setSerializer = ListSerializer(String.serializer())
        internal fun encodeSet(value: Set<String>): String = Json.encodeToString(setSerializer, value.sorted())
        internal fun decodeSet(value: String): Set<String> = Json.decodeFromString(setSerializer, value).toSet()

        // One write at a time, in the order they were made.
        @OptIn(ExperimentalCoroutinesApi::class)
        private fun defaultWriteScope() = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    }
}
// KMK <--
