package eu.kanade.tachiyomi.ui.reader.timer

import android.app.Application
import android.content.SharedPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Checkpoints reader timers across normal closes and process death. */
object ReaderTimerSessionStore {

    private const val MAX_SESSIONS = 16
    private const val PREFS_NAME = "reader_timer_sessions"
    private const val SESSION_PREFIX = "session_"
    private const val SESSION_ORDER = "session_order"
    private const val FIELD_SEPARATOR = "|"
    private val preferences: SharedPreferences by lazy {
        Injekt.get<Application>().getSharedPreferences(PREFS_NAME, 0)
    }

    @Synchronized
    fun get(key: String): ReaderTimerSession? =
        preferences.getString(SESSION_PREFIX + key, null)?.let(::decode)

    @Synchronized
    fun put(key: String, session: ReaderTimerSession, replacingKey: String? = null) {
        if (session.phase == ReaderTimerPhase.IDLE) {
            remove(key)
            replacingKey?.let(::remove)
            return
        }

        val preferenceKey = SESSION_PREFIX + key
        val order = preferences.getString(SESSION_ORDER, null)?.split(',').orEmpty()
        // Older versions persisted entries but did not record their order.
        val legacy = if (order.isEmpty()) {
            preferences.all.keys.filter { it.startsWith(SESSION_PREFIX) && it != SESSION_ORDER }.sorted()
        } else {
            emptyList()
        }
        val previous = replacingKey?.let { SESSION_PREFIX + it }
        val (retained, evicted) = retainTimerCheckpoints(
            (legacy + order).filterNot { it == previous },
            preferenceKey,
            MAX_SESSIONS,
        )
        val editor = preferences.edit().putString(preferenceKey, encode(session))
        previous?.let { editor.remove(it) }
        evicted.forEach { editor.remove(it) }
        editor.putString(SESSION_ORDER, retained.joinToString(",")).apply()
    }

    @Synchronized
    fun remove(key: String) {
        val preferenceKey = SESSION_PREFIX + key
        if (!preferences.contains(preferenceKey)) return
        val editor = preferences.edit().remove(preferenceKey)
        preferences.getString(SESSION_ORDER, null)?.let { order ->
            editor.putString(SESSION_ORDER, order.split(',').filterNot { it == preferenceKey }.joinToString(","))
        }
        editor.apply()
    }

    private fun encode(session: ReaderTimerSession): String {
        val encoded = ReaderTimerStateCodec.encode(session)
        return listOf(
            encoded.phase,
            encoded.totalMs,
            encoded.elapsedMs,
            encoded.warningMinutesCsv,
            encoded.finishChapter,
            encoded.allowExtra,
            encoded.firedWarningsCsv,
            encoded.extraUsed,
            encoded.pausedFrom.orEmpty(),
            encoded.pauseReason.orEmpty(),
        ).joinToString(FIELD_SEPARATOR)
    }

    private fun decode(value: String): ReaderTimerSession? {
        val fields = value.split(FIELD_SEPARATOR)
        if (fields.size != 10) return null
        return ReaderTimerStateCodec.decode(
            phase = fields[0],
            totalMs = fields[1].toLongOrNull(),
            elapsedMs = fields[2].toLongOrNull(),
            warningMinutesCsv = fields[3],
            finishChapter = fields[4].toBooleanStrictOrNull(),
            allowExtra = fields[5].toBooleanStrictOrNull(),
            firedWarningsCsv = fields[6],
            extraUsed = fields[7].toBooleanStrictOrNull(),
            pausedFrom = fields[8].ifEmpty { null },
            pauseReason = fields[9].ifEmpty { null },
        ).takeUnless { it.phase == ReaderTimerPhase.IDLE && fields[0] != ReaderTimerPhase.IDLE.name }
    }
}

internal fun retainTimerCheckpoints(order: List<String>, key: String, limit: Int): Pair<List<String>, List<String>> {
    val updated = (order.filter { it.isNotEmpty() && it != key }.distinct() + key)
    return updated.takeLast(limit) to updated.dropLast(limit)
}

internal fun ReaderTimerSession.shouldCheckpointAfter(previous: ReaderTimerSession?): Boolean {
    if (previous == null) return true
    val comparable = previous.copy(elapsedActiveMs = elapsedActiveMs, lastResumeMonotonicMs = lastResumeMonotonicMs)
    return this != comparable || elapsedActiveMs - previous.elapsedActiveMs !in 0L until 5_000L
}
