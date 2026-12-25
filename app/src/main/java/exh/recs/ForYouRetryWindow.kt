package exh.recs

import eu.kanade.tachiyomi.network.HttpException
import exh.recs.evaluation.SourceAutoRecheckPolicy.InstalledSourceIdentity
import exh.recs.memory.RecommendationRetryClassifier
import tachiyomi.core.common.preference.Preference
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

// Record source identity and deadlines, never error messages or URLs.
internal class ForYouRetryWindow(private val preference: Preference<Set<String>>) {
    data class Entry(val failures: Int, val until: Long, val automatic: Boolean, val serverWait: Boolean, val cause: ForYouSourceFailurePolicy.Cause) {
        fun held(limit: Int) = !automatic || failures > limit
    }

    private fun key(id: Long, identity: InstalledSourceIdentity?) =
        listOf(id, identity?.pkgName, identity?.signatureHash, identity?.versionCode).joinToString("|", postfix = "|")

    data class Snapshot(
        val active: Map<Long, Entry> = emptyMap(),
        val expired: Map<Long, Entry> = emptyMap(),
    )

    private fun decode(value: String): Entry? {
        val parts = value.split('|')
        if (parts.size != 5) return null
        val failures = parts[0].toIntOrNull() ?: return null
        val until = parts[1].toLongOrNull() ?: return null
        val cause = ForYouSourceFailurePolicy.Cause.entries.firstOrNull { it.name == parts[4] } ?: return null
        return Entry(failures, until, parts[2] == "true", parts[3] == "true", cause)
    }

    fun snapshot(ids: List<Long>, installed: Map<Long, InstalledSourceIdentity>, now: Long): Snapshot {
        val rows = preference.get()
        if (rows.isEmpty()) return Snapshot()
        val idsByKey = ids.associateBy { key(it, installed[it]).dropLast(1) }
        val active = mutableMapOf<Long, Entry>()
        val expired = mutableMapOf<Long, Entry>()
        for (row in rows) {
            val parts = row.split('|', limit = 5)
            if (parts.size != 5) continue
            val id = idsByKey[parts.take(4).joinToString("|")] ?: continue
            val entry = decode(parts[4]) ?: continue
            // Earlier versions kept a blocked source out for good. Those entries are due for a check now.
            if (entry.until > now && entry.until != Long.MAX_VALUE) active[id] = entry else expired[id] = entry
        }
        return Snapshot(active, expired)
    }

    fun record(id: Long, identity: InstalledSourceIdentity?, now: Long, error: Throwable?): Entry? = synchronized(lock) {
        val rows = preference.get()
        val key = key(id, identity)
        val old = rows.firstOrNull { it.startsWith(key) }
            ?.let { decode(it.removePrefix(key)) }
            // A source that kept failing keeps its count, so the next wait is longer.
            ?.takeIf { it.until > now || (!it.serverWait && it.held(ForYouAutomaticRetryPolicy.MAX_AUTOMATIC_RETRIES)) }
        val next = error?.let { classify(ForYouSourceFailurePolicy.original(it), now, old?.failures ?: 0) }
        val others = rows.filterNotTo(mutableSetOf()) { it.startsWith(key) }
        if (next != null) others.add(key + listOf(next.failures, next.until, next.automatic, next.serverWait, next.cause.name).joinToString("|"))
        if (others != rows) preference.set(others)
        next
    }

    companion object {
        const val HOUR = 3_600_000L
        const val DAY = 24 * HOUR
        private val lock = Any()

        private fun classify(error: Throwable, now: Long, previous: Int): Entry {
            val cause = ForYouSourceFailurePolicy.cause(error)
            val http = error as? HttpException
            val deadline = http?.retryAfter?.trim()?.let { value ->
                value.toLongOrNull()?.takeIf { it in 0..(Long.MAX_VALUE - now) / 1000 }?.let { now + it * 1000 }
                    ?: runCatching { ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
            }
            val wait = if (deadline == null) http?.code == 429 else deadline > now
            val retryable = RecommendationRetryClassifier.isRetryable(RecommendationRetryClassifier.classify(error), 0)
            val temporary = !wait && cause != ForYouSourceFailurePolicy.Cause.SITE_CHECK &&
                error !is java.io.FileNotFoundException && error !is javax.net.ssl.SSLException &&
                (error is ForYouSourceTimeoutException || retryable)
            val failures = (previous + 1).coerceAtMost(100)
            // The first wait covers one load with its automatic retries. Each failed check after that waits longer.
            val checks = failures - ForYouAutomaticRetryPolicy.MAX_AUTOMATIC_RETRIES - 1
            val until = when {
                wait -> deadline ?: (now + HOUR)
                !temporary || checks > 1 -> now + DAY
                checks == 1 -> now + 4 * HOUR
                else -> now + HOUR
            }
            return Entry(failures, until, temporary, wait, cause)
        }
    }
}
