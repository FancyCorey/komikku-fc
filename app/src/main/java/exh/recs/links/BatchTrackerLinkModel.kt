package exh.recs.links

import android.app.Application
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.AddTracks
import eu.kanade.domain.track.interactor.BatchProgressScope
import eu.kanade.domain.track.interactor.ReuseConfirmedGroupTrackerLink
import eu.kanade.domain.track.interactor.ReuseConfirmedGroupTrackerLink.Decision
import eu.kanade.domain.track.interactor.TrackerBindNotStartedException
import eu.kanade.tachiyomi.data.track.AutomaticTrackerSearch
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.TrackerRegistrationResult
import eu.kanade.tachiyomi.data.track.isTrackerBindNotStarted
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import exh.util.recordSuccessfulTrackerBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

// KMK -->
/** Trackers that can be linked from the bulk page. Self-hosted trackers link by source on their own. */
internal fun linkableTrackers(manager: TrackerManager = Injekt.get()): List<Tracker> =
    manager.loggedInTrackers().filter { it !is EnhancedTracker && it.id != TrackerManager.MDLIST }

internal object TrackerMatchPolicy {
    const val MAX_NAMES = 4

    fun normalize(title: String): String = title.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    // Keep the query boundary: two rows in one response are not independent evidence.
    private const val SHORT_TITLE_LENGTH = 5

    /** What the searches establish about one manga on one tracker. */
    sealed interface Verdict {
        data class Match(val entry: TrackSearch) : Verdict

        /** Every search completed and none named the manga. */
        data object NoMatch : Verdict

        /** Possible matches the app can't tell apart, or a search that didn't return all its results. */
        data object NeedsChoice : Verdict
    }

    fun confidentMatch(
        names: List<String>,
        responses: List<List<TrackSearch>>,
        submitted: List<String> = names,
        editionTitles: Collection<String> = names,
    ): TrackSearch? = (decide(names, responses, submitted, editionTitles) as? Verdict.Match)?.entry

    /**
     * [names] starts with the manga's own title ([ownTitle]), then the other names its group knows it by. [complete]
     * says, per search, whether the tracker returned every result. Without it, every search counts as complete.
     */
    fun decide(
        names: List<String>,
        responses: List<List<TrackSearch>>,
        submitted: List<String> = names,
        editionTitles: Collection<String> = names,
        complete: List<Boolean> = responses.map { true },
        ownTitle: String = names.firstOrNull().orEmpty(),
        creators: List<String> = emptyList(),
    ): Verdict {
        if (names.isEmpty() || names.size != responses.size || submitted.size != names.size || complete.size != names.size) {
            return Verdict.NoMatch
        }
        val keys = names.map(::normalize)
        if (keys.any { it.isEmpty() }) return Verdict.NoMatch
        val editions = editionTitles.mapTo(mutableSetOf(), ::normalize)
        // A shortened query (MyAnimeList sends 64 characters) didn't search for the whole title
        val searchedOwnTitle = normalize(ownTitle) == keys[0] && normalize(submitted[0]) == keys[0]
        fun Verdict.checkPrimaryNumber(): Verdict {
            if (this !is Verdict.Match) return this
            val primary = numbers(entry.title)
            return if (primary.isNotEmpty() && primary != numbers(ownTitle)) Verdict.NeedsChoice else this
        }
        if (searchedOwnTitle) verifiedTitleMatch(keys, responses, submitted, editions, complete)?.let { return it.checkPrimaryNumber() }
        // A later page could hold another entry with the same name, or the right one
        if (complete.any { !it }) return Verdict.NeedsChoice
        val verdict = evidenceMatch(keys, responses, submitted, editions)
        if (verdict != Verdict.NoMatch || !searchedOwnTitle) return verdict.checkPrimaryNumber()
        return onlyTitleResult(keys, responses, ownTitle, creators) ?: verdict
    }

    /**
     * Services often list a manga under another language's title. When a complete search for the manga's full title
     * finds a single entry, that entry is the match unless something points to a different one: another name's search
     * that misses it, or signs of a remake, sequel or novel ([mayBeAnotherEdition]). Then the reader picks.
     */
    private fun onlyTitleResult(
        keys: List<String>,
        responses: List<List<TrackSearch>>,
        ownTitle: String,
        creators: List<String>,
    ): Verdict? {
        val entry = responses[0].singleOrNull() ?: return null
        if (entry.remote_id <= 0 || keys[0].length <= SHORT_TITLE_LENGTH || normalize(entry.title).length <= SHORT_TITLE_LENGTH) return null
        val contradicted = responses.any { results -> results.isNotEmpty() && results.none { it.remote_id == entry.remote_id } }
        return if (contradicted || mayBeAnotherEdition(entry, ownTitle, creators)) Verdict.NeedsChoice else Verdict.Match(entry)
    }

    /** A redone manga usually keeps its name, so compare what still differs: numbers, edition words, type and creators. */
    private fun mayBeAnotherEdition(entry: TrackSearch, ownTitle: String, creators: List<String>): Boolean {
        fun editionWords(title: String) = EDITION_WORD.findAll(title).map { it.value.lowercase(Locale.ROOT) }.toSet()
        val expected = numbers(ownTitle)
        val primary = numbers(entry.title)
        // A translated title can omit a number, but an alias cannot override a conflicting primary number.
        if (primary != expected && (primary.isNotEmpty() || entry.alternativeTitles.none { numbers(it) == expected })) return true
        if (editionWords(entry.title) != editionWords(ownTitle)) return true
        if (entry.publishing_type.contains("novel", ignoreCase = true)) return true
        // Services order and spell names differently: one shared part is enough. Names in another script prove nothing.
        val own = nameParts(creators)
        val listed = nameParts(entry.authors + entry.artists)
        return own.isNotEmpty() && listed.isNotEmpty() && own.none { it in listed }
    }

    private fun nameParts(names: List<String>): Set<String> = names.flatMapTo(mutableSetOf()) { name ->
        val plain = Normalizer.normalize(name, Normalizer.Form.NFD).replace(COMBINING_MARK, "").lowercase(Locale.ROOT)
        LATIN_NAME_PART.findAll(plain).map { it.value }
    }

    private fun numbers(title: String) = NUMBER.findAll(title).map { match ->
        val digits = buildString { match.value.codePoints().forEach { append(Character.digit(it, 10)) } }
        digits.trimStart('0').ifEmpty { "0" }
    }.toSet()

    private val NUMBER = Regex("\\p{Nd}+")
    private val EDITION_WORD = Regex(
        "\\b(remake|remade|remaster|remastered|reboot|redraw|redrawn|revised|new edition|sequel|gaiden|side story|spin-?off|" +
            "anthology|doujinshi|pilot|one-?shot|novel)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val COMBINING_MARK = Regex("\\p{M}+")
    private val LATIN_NAME_PART = Regex("[a-z]{2,}")

    private fun TrackSearch.evidence(keys: List<String>): List<String> =
        (listOf(normalize(title)) + alternativeTitles.map(::normalize)).filter { it in keys }

    /**
     * A complete search for the manga's own title that finds exactly one entry named exactly like it settles the
     * match. Unrelated results don't block it, and a broader search for another name, even one with more pages,
     * can't veto it on its own: only a result that names the manga (by its title or one of its group's names) and
     * points to a different entry can. Returns null when the title search can't settle the match by itself.
     */
    private fun verifiedTitleMatch(
        keys: List<String>,
        responses: List<List<TrackSearch>>,
        submitted: List<String>,
        editions: Set<String>,
        complete: List<Boolean>,
    ): Verdict? {
        if (!complete[0]) return null
        val own = keys[0]
        val named = responses[0].filter { own in it.evidence(keys) }
        if (named.isEmpty()) return null
        val candidate = named.first()
        if (candidate.remote_id <= 0 || named.any { it.remote_id != candidate.remote_id }) return Verdict.NeedsChoice
        var compact = own.length <= SHORT_TITLE_LENGTH
        val supportingQueries = mutableSetOf<String>()
        for ((index, results) in responses.withIndex()) {
            for (result in results) {
                val evidence = result.evidence(keys)
                if (evidence.isEmpty()) continue
                // Concrete evidence for another entry, even on an incomplete page
                if (result.remote_id != candidate.remote_id) return Verdict.NeedsChoice
                if (normalize(result.title).length <= SHORT_TITLE_LENGTH || evidence.all { it.length <= SHORT_TITLE_LENGTH }) {
                    compact = true
                }
                // A partial page can't vouch for a short title: the reader's entry could be on the next one
                if (complete[index] && keys[index] in editions && normalize(submitted[index]) == keys[index]) {
                    supportingQueries += keys[index]
                }
            }
        }
        // A short title is too easily shared: it still needs two different names to agree
        return if (!compact || supportingQueries.size >= 2) Verdict.Match(candidate) else Verdict.NeedsChoice
    }

    private fun evidenceMatch(
        keys: List<String>,
        responses: List<List<TrackSearch>>,
        submitted: List<String>,
        editions: Set<String>,
    ): Verdict {
        val supportingQueries = mutableSetOf<String>()
        var compact = keys.first().length <= SHORT_TITLE_LENGTH
        var match: TrackSearch? = null
        for ((index, results) in responses.withIndex()) {
            for (result in results) {
                val primary = normalize(result.title)
                val evidence = result.evidence(keys)
                if (evidence.isEmpty()) continue
                if (result.remote_id <= 0 || (match != null && match.remote_id != result.remote_id)) return Verdict.NeedsChoice
                if (primary.length <= SHORT_TITLE_LENGTH || evidence.all { it.length <= SHORT_TITLE_LENGTH }) compact = true
                if (keys[index] in editions && normalize(submitted[index]) == keys[index]) {
                    supportingQueries += keys[index]
                }
                if (match == null) match = result
            }
        }
        val singles = responses.mapNotNull { it.singleOrNull() }
        if (match != null) {
            val candidate = match
            // Matched only by another name: a search's only result pointing elsewhere may be the canonical entry
            if (singles.any { it.remote_id != candidate.remote_id }) return Verdict.NeedsChoice
            return if (!compact || supportingQueries.size >= 2) Verdict.Match(candidate) else Verdict.NeedsChoice
        }

        // Some services return only the canonical title. Require two independent, complete
        // searches to agree. A saved alias for the same edition is not a second vote.
        if (responses.any { it.size > 1 }) return Verdict.NoMatch
        val candidate = singles.firstOrNull() ?: return Verdict.NoMatch
        if (candidate.remote_id <= 0 || singles.any {
                it.remote_id != candidate.remote_id || it.tracker_id != candidate.tracker_id ||
                    normalize(it.title).length <= SHORT_TITLE_LENGTH
            }
        ) {
            return Verdict.NoMatch
        }
        val votes = responses.indices.filter { index ->
            responses[index].isNotEmpty() && keys[index] in editions && keys[index].length > SHORT_TITLE_LENGTH &&
                normalize(submitted[index]) == keys[index]
        }.map { keys[it] }.distinct()
        return if (votes.size >= 2) Verdict.Match(candidate) else Verdict.NoMatch
    }

    /** The title first, then the other names its group knows it by, without repeats. */
    fun searchNames(title: String, groupTitles: List<String>): List<String> =
        (listOf(title) + groupTitles).filter { normalize(it).isNotEmpty() }.distinctBy(::normalize).take(MAX_NAMES)
}

/** Verified group reuse takes precedence. Uncertain matches stay available for manual linking. */
internal object TrackerAutoLinker {
    data class Key(val mangaId: Long, val trackerId: Long)

    data class Run(
        val total: Int,
        val done: Int = 0,
        val linked: Int = 0,
        val notFound: Int = 0,
        val failed: Int = 0,
        val finished: Boolean = false,
        val needsReview: Int = 0,
        val reviewKeys: Set<Key> = emptySet(),
        internal val ids: Set<Long> = emptySet(),
        internal val revisions: Map<Long, Long> = emptyMap(),
        internal val failures: Set<Key> = emptySet(),
        // Possible matches the reader picks from, kept apart from searches that found nothing
        val needsChoice: Int = 0,
        val choiceKeys: Set<Key> = emptySet(),
    ) {
        fun matches(ids: List<Long>, trackers: List<Tracker>): Boolean =
            this.ids == ids.toSet() && sameAccounts(trackers)

        internal fun sameAccounts(trackers: List<Tracker>): Boolean =
            trackers.all { it.isLoggedIn } && revisions == trackers.associate { it.id to it.signInRevision }
    }

    /** NOT_FOUND: every search completed without a match. NEEDS_CHOICE: the reader picks among possible matches. */
    enum class Outcome { LINKED, NOT_FOUND, FAILED, NEEDS_REVIEW, NEEDS_CHOICE }

    const val SEARCHES_PER_TRACKER = 2

    private val mutableRun = MutableStateFlow<Run?>(null)
    val run: StateFlow<Run?> = mutableRun.asStateFlow()

    // Only definitive misses are account-scoped. A sign-in revision starts over with the process,
    // so unresolved writes must block the device's manga/service pair independently of that counter.
    internal class MissCache(
        private val capacity: Int = 256,
        private val lifetimeMs: Long = 10 * 60_000L,
        private val now: () -> Long = { System.nanoTime() / 1_000_000L },
    ) {
        private data class Miss(val revision: Long, val digest: ByteArray, val expiresAt: Long, val outcome: Outcome)

        private val entries = linkedMapOf<Key, Miss>()

        private fun digest(names: List<String>): ByteArray =
            MessageDigest.getInstance("SHA-256").digest(names.joinToString("\u0000").toByteArray())

        fun remember(key: Key, revision: Long, names: List<String>, outcome: Outcome = Outcome.NOT_FOUND) {
            entries.remove(key)
            entries[key] = Miss(revision, digest(names), now() + lifetimeMs, outcome)
            if (entries.size > capacity) entries.remove(entries.keys.first())
        }

        fun matches(key: Key, revision: Long, names: List<String>): Boolean = outcome(key, revision, names) != null

        /** How the search that is still remembered for these names ended. */
        fun outcome(key: Key, revision: Long, names: List<String>): Outcome? {
            val miss = entries[key] ?: return null
            return miss.outcome.takeIf {
                miss.revision == revision && miss.expiresAt > now() && miss.digest.contentEquals(digest(names))
            }
        }

        fun keys(revisions: Map<Long, Long>): Set<Key> {
            val time = now()
            return entries.filter { (key, miss) -> miss.expiresAt > time && miss.revision == revisions[key.trackerId] }.keys
        }

        fun expire(): Long? {
            val time = now()
            entries.entries.removeAll { it.value.expiresAt <= time }
            return entries.values.firstOrNull()?.let { it.expiresAt - time }
        }

        fun forget(key: Key) {
            entries.remove(key)
        }

        fun clear() = entries.clear()
    }

    private val missed = MissCache()
    private var expiry: Job? = null
    private val mutableTried = MutableStateFlow<Set<Key>>(emptySet())
    val tried: StateFlow<Set<Key>> = mutableTried.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Filter the collected keys again when the UI observes an account change, even before the next tap. */
    @Synchronized
    fun triedFor(trackers: List<Tracker>): Set<Key> {
        val revisions = trackers.associate { it.id to it.signInRevision }
        return missed.keys(revisions)
    }

    // One timer for all misses, so an open card becomes actionable again with no UI database reads.
    @Synchronized
    private fun publishMisses() {
        val wait = missed.expire()
        mutableTried.value = missed.keys(mutableRun.value?.revisions.orEmpty())
        if (wait != null && expiry == null) {
            expiry = scope.launch {
                delay(wait)
                synchronized(TrackerAutoLinker) {
                    expiry = null
                    publishMisses()
                }
            }
        }
    }

    @Synchronized
    private fun rememberMiss(key: Key, revision: Long, names: List<String>, outcome: Outcome) {
        missed.remember(key, revision, names, outcome)
        publishMisses()
    }

    @Synchronized
    private fun missedOutcome(key: Key, revision: Long, names: List<String>): Outcome? =
        missed.outcome(key, revision, names) ?: run {
            missed.forget(key)
            publishMisses()
            null
        }

    @Synchronized
    private fun stillMissed(key: Key, revision: Long, names: List<String>): Boolean {
        if (missed.matches(key, revision, names)) return true
        missed.forget(key)
        publishMisses()
        return false
    }

    /** A reader may have resolved an uncertain entry in the Trackers sheet without starting another batch. */
    internal suspend fun reconcileSaved(run: Run, tracks: List<Track>, linker: Linker = Linker()) {
        if (!run.finished || mutableRun.value !== run) return
        // A pick saved in the Trackers sheet settles that choice
        val choices = run.choiceKeys - tracks.mapTo(HashSet()) { Key(it.mangaId, it.trackerId) }
        var batch = run
        if (choices.size != run.choiceKeys.size) {
            synchronized(this) {
                if (mutableRun.value !== run) return
                batch = run.copy(linked = run.linked + run.choiceKeys.size - choices.size, needsChoice = choices.size, choiceKeys = choices)
                mutableRun.value = batch
            }
        }
        if (batch.reviewKeys.isEmpty()) return
        val remaining = try {
            withContext(Dispatchers.IO) {
                if (!batch.sameAccounts(linker.trackers())) return@withContext batch.reviewKeys
                val journal = linker.journal.value
                journal.reconcile(journal.pending(batch.reviewKeys), tracks)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        if (remaining.size == batch.reviewKeys.size) return
        synchronized(this) {
            if (mutableRun.value === batch) {
                mutableRun.value = batch.copy(
                    linked = batch.linked + batch.reviewKeys.size - remaining.size,
                    needsReview = remaining.size,
                    reviewKeys = remaining,
                )
            }
        }
    }

    fun start(mangaIds: List<Long>, linker: Linker = Linker()) {
        val batch = claim(mangaIds, linker, retry = false) ?: return
        scope.launch { execute(batch, linker) }
    }

    fun retry(ids: List<Long>) {
        val linker = Linker()
        val batch = claim(ids, linker, retry = true) ?: return
        scope.launch { execute(batch, linker) }
    }

    internal suspend fun linkAll(mangaIds: List<Long>, linker: Linker, retry: Boolean = false) {
        val batch = claim(mangaIds, linker, retry) ?: return
        execute(batch, linker)
    }

    // Reserve synchronously so even taps before the IO dispatcher starts see a running batch.
    @Synchronized
    private fun claim(ids: List<Long>, linker: Linker, retry: Boolean): Run? {
        val previous = mutableRun.value
        if (previous?.finished == false || ids.isEmpty()) return null
        val trackers = linker.trackers()
        if (trackers.isEmpty() || trackers.any { !it.isLoggedIn }) return null
        val batch = if (retry) {
            if (previous == null || previous.failures.isEmpty() || !previous.matches(ids, trackers)) return null
            previous.copy(
                total = previous.failures.size,
                done = 0,
                linked = 0,
                notFound = 0,
                failed = 0,
                finished = false,
            )
        } else {
            Run(total = 0, ids = ids.toSet(), revisions = trackers.associate { it.id to it.signInRevision })
        }
        mutableTried.value = triedFor(trackers)
        mutableRun.value = batch
        return batch
    }

    private val execution = Mutex()

    // Never publish a background result over an explicit batch or replace its Retry recipients.
    internal suspend fun linkSaved(
        request: LocalLinkRequest,
        linker: Linker,
        enabled: () -> Boolean,
        eligible: suspend () -> Boolean,
    ) {
        for (tracker in linker.trackers()) {
            val revision = request.revisions[tracker.id] ?: continue
            val key = Key(request.id, tracker.id)
            fun current() = enabled() && tracker.isLoggedIn && tracker.signInRevision == revision
            execution.withLock {
                if (!current() || !eligible()) return@withLock
                try {
                    if (request.joined != null) {
                        linker.linkJoined(request, tracker, revision, eligible, current = ::current)
                        return@withLock
                    }
                    val saved = linker.localTracks(listOf(request.id))
                    if (saved.any { it.mangaId == request.id && it.trackerId == tracker.id }) return@withLock
                    if (key in linker.journal.value.pending(setOf(key))) return@withLock
                    linker.linkOne(
                        request.id,
                        tracker,
                        Mutex(),
                        mutableSetOf(request.id),
                        revision,
                        eligible,
                        skipRecentMiss = request.manualGroupJoin == null,
                        guardMembership = request.manualGroupJoin != null,
                        current = ::current,
                    )
                } catch (e: CancellationException) {
                    currentCoroutineContext().ensureActive()
                } catch (_: Exception) {
                    // A service that cannot verify its entry must not block other signed-in services.
                }
            }
        }
    }

    private suspend fun execute(batch: Run, linker: Linker) = execution.withLock {
        executeBatch(batch, linker)
    }

    private suspend fun executeBatch(batch: Run, linker: Linker) {
        try {
            val trackers = linker.trackers()
            if (!batch.sameAccounts(trackers)) return
            val ids = batch.ids.toList()
            val pairs = ids.flatMap { id -> batch.revisions.keys.map { Key(id, it) } }.toSet()
            val candidates = batch.failures.ifEmpty { pairs }
            var reviews = batch.reviewKeys
            val linked = try {
                // Read markers first so an unavailable local database cannot turn a review into Retry.
                reviews = linker.journal.value.pending(pairs)
                val saved = linker.localTracks(ids)
                reviews = linker.journal.value.reconcile(reviews, saved)
                saved.mapTo(HashSet()) { Key(it.mangaId, it.trackerId) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                val failures = candidates - reviews - mutableTried.value
                mutableRun.value = batch.copy(
                    total = failures.size + reviews.size,
                    done = failures.size + reviews.size,
                    needsReview = reviews.size,
                    reviewKeys = reviews,
                    failed = failures.size,
                    failures = failures,
                )
                return
            }
            // Recheck suppressed pairs on the worker before building the allowed sibling set.
            val remembered = mutableSetOf<Key>()
            val pending = (candidates - reviews - linked).filterNot { key ->
                if (key !in mutableTried.value) return@filterNot false
                val names = try {
                    linker.currentNames(key.mangaId)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
                when (missedOutcome(key, batch.revisions.getValue(key.trackerId), names)) {
                    null -> false
                    // Still waiting for the reader's pick: report it again instead of skipping it silently
                    Outcome.NEEDS_CHOICE -> {
                        remembered += key
                        true
                    }
                    else -> true
                }
            }
            // A retry keeps earlier choices in its totals. One the reader already picked counts as linked.
            val carried = batch.choiceKeys
            val choices = carried - linked + remembered
            mutableRun.value = batch.copy(
                total = pending.size + reviews.size + remembered.size + carried.size,
                done = reviews.size + remembered.size + carried.size,
                linked = batch.linked + carried.count { it in linked },
                needsReview = reviews.size,
                reviewKeys = reviews,
                needsChoice = choices.size,
                choiceKeys = choices,
                failures = emptySet(),
            )
            coroutineScope {
                for (tracker in trackers.distinctBy { it.id }) {
                    val expectedRevision = batch.revisions.getValue(tracker.id)
                    val limits = Semaphore(SEARCHES_PER_TRACKER)
                    val binding = Mutex()
                    val pairs = pending.filter { it.trackerId == tracker.id }
                    val recipientIds = pairs.map { it.mangaId }.toMutableSet()
                    for (key in pairs) {
                        launch {
                            val outcome = limits.withPermit {
                                linker.linkOne(key.mangaId, tracker, binding, recipientIds, expectedRevision) {
                                    tracker.isLoggedIn && tracker.signInRevision == expectedRevision &&
                                        batch.sameAccounts(linker.trackers())
                                }
                            }
                            record(key, outcome)
                        }
                    }
                }
            }
        } finally {
            mutableRun.value = mutableRun.value?.copy(finished = true)
        }
    }

    @Synchronized
    private fun record(key: Key, outcome: Outcome) {
        val current = checkNotNull(mutableRun.value)
        val progress = current.copy(done = current.done + 1)
        mutableRun.value = when (outcome) {
            Outcome.LINKED -> progress.copy(linked = current.linked + 1)
            Outcome.NOT_FOUND -> progress.copy(notFound = current.notFound + 1)
            Outcome.NEEDS_REVIEW -> progress.copy(
                needsReview = current.needsReview + 1,
                reviewKeys = current.reviewKeys + key,
            )
            Outcome.FAILED -> progress.copy(failed = current.failed + 1, failures = current.failures + key)
            Outcome.NEEDS_CHOICE -> progress.copy(needsChoice = current.needsChoice + 1, choiceKeys = current.choiceKeys + key)
        }
    }

    @Synchronized
    internal fun resetForTest() {
        expiry?.cancel()
        expiry = null
        mutableRun.value = null
        mutableTried.value = emptySet()
        missed.clear()
    }

    /** One exclusive marker per pending write. Never export these device-local database IDs. */
    class ReviewJournal(private val directory: File) {
        private fun marker(key: Key) = File(directory, "${key.mangaId}.${key.trackerId}")

        fun pending(pairs: Set<Key>): Set<Key> {
            check(directory.isDirectory || directory.mkdirs() || directory.isDirectory)
            val names = checkNotNull(directory.list()).toHashSet()
            return pairs.filterTo(mutableSetOf()) { marker(it).name in names }
        }

        fun reserve(key: Key, remoteId: Long): Boolean {
            val file = marker(key)
            if (!file.createNewFile()) return false
            try {
                file.outputStream().use {
                    it.write(remoteId.toString().toByteArray())
                    it.fd.sync()
                }
            } catch (e: Exception) {
                // Nothing has been submitted yet.
                file.delete()
                throw e
            }
            return true
        }

        fun clear(key: Key): Boolean = marker(key).delete()

        fun reconcile(pending: Set<Key>, tracks: List<Track>): Set<Key> {
            if (pending.isEmpty()) return pending
            val saved = tracks.associateBy { Key(it.mangaId, it.trackerId) }
            return pending.filterTo(mutableSetOf()) { key ->
                val local = saved[key] ?: return@filterTo true
                // A different manual choice does not prove the attempted remote entry was saved.
                val file = marker(key)
                if (!file.exists()) return@filterTo false
                file.readText().toLongOrNull() != local.remoteId || (!clear(key) && file.exists())
            }
        }
    }

    open class Linker(
        private val tracks: Lazy<TrackRepository> = lazy { Injekt.get() },
        private val getManga: Lazy<GetManga> = lazy { Injekt.get() },
        private val groupLinks: Lazy<GetCrossSourceMangaLinks> = lazy { Injekt.get() },
        private val identities: Lazy<CrossSourceIdentityAuthorizationResolver> = lazy { Injekt.get() },
        private val groupLink: Lazy<ReuseConfirmedGroupTrackerLink> = lazy {
            ReuseConfirmedGroupTrackerLink(Injekt.get(), Injekt.get(), Injekt.get(), Injekt.get<SourcePreferences>())
        },
        private val addTracks: Lazy<AddTracks> = lazy { Injekt.get() },
        internal val journal: Lazy<ReviewJournal> = lazy {
            ReviewJournal(File(Injekt.get<Application>().noBackupFilesDir, "tracker-auto-link"))
        },
        private val searchTimeoutMs: Long = 20_000,
        private val allowAlias: (Long) -> Boolean = { true },
    ) {
        open fun trackers(): List<Tracker> = linkableTrackers()

        internal open fun automaticGroups() = AutomaticGroupTrackerLinks(
            groupLinks.value,
            identities.value,
            getManga.value,
            Injekt.get(),
            tracks.value,
            allowAlias,
        )

        suspend fun linkJoined(
            request: LocalLinkRequest,
            tracker: Tracker,
            revision: Long,
            eligible: suspend () -> Boolean,
            current: () -> Boolean,
        ) {
            val groups = automaticGroups()
            val group = groups.resolve(request) ?: return
            val keys = group.members.keys.mapTo(mutableSetOf()) { Key(it, tracker.id) }
            if (journal.value.pending(keys).isNotEmpty()) return
            val saved = groups.bindings(group, tracker)
            suspend fun active() = current() && eligible() && current()
            if (!active()) return
            if (saved.isNotEmpty()) {
                if (saved.map { it.mangaId }.containsAll(group.members.keys)) return
                val verified = groups.verify(saved, tracker) ?: return
                groups.share(request, group, tracker, saved, verified, ::active)
                return
            }

            // Only a group without any saved entry may search. A miss never takes precedence over reuse.
            val key = Key(request.id, tracker.id)
            if (key in triedFor(listOf(tracker)) && stillMissed(key, revision, group.names)) return
            suspend fun unchanged() = active() && groups.resolve(request) == group && groups.bindings(group, tracker).isEmpty()
            val binding = BatchProgressScope.GroupBinding(
                names = group.names,
                readingChapter = group.readingChapter,
                persist = { groups.share(request, group, tracker, emptyList(), it, ::active) },
                stillLinked = { savedRow ->
                    active() && groups.resolve(request) == group && groups.bindings(group, tracker).let { rows ->
                        rows.map { it.mangaId }.toSet() == group.members.keys &&
                            rows.all { it.remoteId == savedRow.remoteId && it.libraryId == savedRow.libraryId }
                    }
                },
            )
            linkOne(
                request.id, tracker, Mutex(), group.members.keys.toMutableSet(), revision, ::unchanged, binding,
                editionTitles = group.editionTitles.values,
                current = current,
            )
        }

        suspend fun localTracks(mangaIds: List<Long>): List<Track> = tracks.value.getTracksByMangaIds(mangaIds)

        private suspend fun linked(key: Key): Boolean =
            localTracks(listOf(key.mangaId)).any { it.mangaId == key.mangaId && it.trackerId == key.trackerId }

        internal suspend fun currentNames(mangaId: Long): List<String> {
            val manga = getManga.value.await(mangaId) ?: return emptyList()
            return TrackerMatchPolicy.searchNames(manga.title, groupTitles(manga))
        }

        suspend fun linkOne(
            mangaId: Long,
            tracker: Tracker,
            binding: Mutex,
            recipientIds: MutableSet<Long>,
            expectedRevision: Long,
            eligible: suspend () -> Boolean = { true },
            group: BatchProgressScope.GroupBinding? = null,
            editionTitles: Collection<String>? = null,
            skipRecentMiss: Boolean = false,
            guardMembership: Boolean = false,
            current: () -> Boolean,
        ): Outcome {
            val key = Key(mangaId, tracker.id)
            return try {
                if (!current() || !eligible() || !current()) return Outcome.FAILED
                if (group == null) {
                    val reuse = groupLink.value.tryReuse(mangaId, tracker) { current() && eligible() && current() }
                    when (reuse) {
                        Decision.LINKED -> return Outcome.LINKED
                        Decision.BLOCKED -> return Outcome.FAILED
                        Decision.NO_LINK -> Unit
                    }
                }
                if (linked(key)) return if (group == null) Outcome.LINKED else Outcome.FAILED
                // Automatic group requests revalidate the entire snapshot, including names, through eligible().
                suspend fun queryNames() = group?.names ?: currentNames(mangaId)
                val names = queryNames()
                if (names.isEmpty()) return Outcome.FAILED
                if (skipRecentMiss && key in triedFor(listOf(tracker))) {
                    missedOutcome(key, expectedRevision, names)?.let { return it }
                }
                // The verified-title rule relies on the manga's own title, so it is part of the snapshot too
                suspend fun ownTitle() = if (group != null) editionTitles?.firstOrNull() else getManga.value.await(mangaId)?.title
                val ownTitle = ownTitle()
                suspend fun stillEligible() =
                    current() && eligible() && queryNames() == names && ownTitle() == ownTitle && current()
                val submitted = mutableListOf<String>()
                val responses = mutableListOf<List<TrackSearch>>()
                val complete = mutableListOf<Boolean>()
                for ((index, name) in names.withIndex()) {
                    // An earlier search may have suspended while the reader rejected this version.
                    if (index > 0 && queryNames() != names) return Outcome.FAILED
                    if (!current() || !eligible() || !current()) return Outcome.FAILED
                    val searchContext = AutomaticTrackerSearch(::stillEligible)
                    val hits = withTimeoutOrNull(searchTimeoutMs) {
                        withContext(searchContext) { tracker.search(name) }
                    } ?: return Outcome.FAILED
                    if (hits.any { it.tracker_id != tracker.id }) return Outcome.FAILED
                    // A later page of the title search could hold another entry with the same name. The other names
                    // can't settle that, so the reader picks. An incomplete search is never cached as a miss.
                    if (index == 0 && searchContext.hasMoreResults) {
                        return if (current() && eligible() && current()) Outcome.NEEDS_CHOICE else Outcome.FAILED
                    }
                    submitted += searchContext.submittedQuery ?: name
                    responses.add(hits)
                    complete += !searchContext.hasMoreResults
                }
                if (!current() || !eligible() || !current()) return Outcome.FAILED
                if (ownTitle() != ownTitle) return Outcome.FAILED
                val creators = getManga.value.await(mangaId)?.let { listOfNotNull(it.author, it.artist) }.orEmpty()
                val verdict = TrackerMatchPolicy.decide(
                    names,
                    responses,
                    submitted,
                    editionTitles ?: names,
                    complete,
                    ownTitle.orEmpty(),
                    creators,
                )
                // A sibling's bind can share its link while these searches are in flight.
                binding.withLock {
                    when {
                        !current() -> Outcome.FAILED
                        queryNames() != names || !eligible() -> Outcome.FAILED
                        !current() -> Outcome.FAILED
                        verdict == TrackerMatchPolicy.Verdict.NoMatch -> {
                            rememberMiss(key, expectedRevision, names, Outcome.NOT_FOUND)
                            Outcome.NOT_FOUND
                        }
                        verdict == TrackerMatchPolicy.Verdict.NeedsChoice -> {
                            if (complete.all { it }) rememberMiss(key, expectedRevision, names, Outcome.NEEDS_CHOICE)
                            Outcome.NEEDS_CHOICE
                        }
                        else -> bind(
                            tracker,
                            (verdict as TrackerMatchPolicy.Verdict.Match).entry,
                            mangaId,
                            recipientIds.toSet(),
                            expectedRevision,
                            current,
                            ::stillEligible,
                            group,
                            guardMembership,
                        ).also {
                            // A later sibling must not propagate a different entry into this unresolved pair.
                            if (it == Outcome.NEEDS_REVIEW) recipientIds.remove(mangaId)
                        }
                    }
                }
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                Outcome.FAILED
            } catch (_: Exception) {
                Outcome.FAILED
            }
        }

        open suspend fun groupTitles(manga: Manga): List<String> {
            val groupId = groupLinks.value.awaitBySourceUrl(manga.source, manga.url)?.groupId ?: return emptyList()
            val members = groupLinks.value.awaitByGroupId(groupId)
            check(members.any { it.source == manga.source && it.url == manga.url && it.groupId == groupId })
            return identities.value.confirmedGroupMembers(manga.source, manga.url, members)
                .filter { it.source != manga.source || it.url != manga.url }
                .filter { allowAlias(it.source) && it.title != it.groupId && it.title != it.url }
                .map { it.title }
        }

        private suspend fun bind(
            tracker: Tracker,
            match: TrackSearch,
            mangaId: Long,
            recipientIds: Set<Long>,
            expectedRevision: Long,
            current: () -> Boolean,
            eligible: suspend () -> Boolean,
            group: BatchProgressScope.GroupBinding?,
            guardMembership: Boolean,
        ): Outcome {
            val key = Key(mangaId, tracker.id)
            val writer = addTracks.value
            suspend fun validateLinks(saved: Track?) = group != null || groupLink.value.canDispatch(mangaId, tracker, saved, recipientIds)
            match.manga_id = mangaId
            // Reserve before dispatch. A process death after acceptance must never permit another bind.
            if (!journal.value.reserve(key, match.remote_id)) return Outcome.NEEDS_REVIEW
            val skip = try {
                when {
                    linked(key) -> if (group == null) Outcome.LINKED else Outcome.FAILED
                    !eligible() || !validateLinks(null) || !current() -> Outcome.FAILED
                    else -> null
                }
            } catch (e: Exception) {
                journal.value.clear(key)
                throw e
            }
            if (skip != null) {
                journal.value.clear(key)
                return skip
            }
            val result = try {
                val progress = BatchProgressScope(
                    tracks.value,
                    mangaId,
                    tracker.id,
                    match.remote_id,
                    recipientIds,
                    eligible,
                    group,
                    ::validateLinks,
                    guardMembership,
                    current,
                )
                withContext(progress) {
                    writer.bind(
                        tracker,
                        match,
                        mangaId,
                        recipientIds = recipientIds,
                        expectedRevision = expectedRevision,
                    )
                }
            } catch (_: TrackerBindNotStartedException) {
                return if (journal.value.clear(key)) Outcome.FAILED else Outcome.NEEDS_REVIEW
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                return Outcome.NEEDS_REVIEW
            } catch (e: Exception) {
                // OkHttp wraps interceptor failures. Only a proven pre-dispatch refusal is retryable.
                if (e.isTrackerBindNotStarted()) {
                    return if (journal.value.clear(key)) Outcome.FAILED else Outcome.NEEDS_REVIEW
                }
                // A lost response cannot prove that the service rejected the request.
                return Outcome.NEEDS_REVIEW
            }
            if (result == TrackerRegistrationResult.Linked) {
                journal.value.clear(key)
                try {
                    recordSuccessfulTrackerBinding(
                        evaluationModeEnabled = Injekt.get<SourcePreferences>().evaluationMode().get(),
                        mangaId = mangaId,
                        trackerId = tracker.id,
                        remoteId = match.remote_id,
                    )
                } catch (e: CancellationException) {
                    currentCoroutineContext().ensureActive()
                } catch (_: Exception) {
                    // The link is saved; only its history entry is missing.
                }
            }
            return when (result) {
                TrackerRegistrationResult.Linked -> Outcome.LINKED
                TrackerRegistrationResult.RemoteAcceptedLocalSaveFailed -> Outcome.NEEDS_REVIEW
            }
        }
    }
}

/** Which of [trackers] each title is linked on. */
internal fun trackerLinks(tracks: List<Track>, mangaIds: Collection<Long>, trackers: List<Tracker>): Map<Long, Set<Long>> {
    val ids = mangaIds.toSet()
    val trackerIds = trackers.map { it.id }.toSet()
    return tracks.filter { it.mangaId in ids && it.trackerId in trackerIds }
        .groupBy { it.mangaId }
        .mapValues { (_, list) -> list.map { it.trackerId }.toSet() }
}
// KMK <--
