package tachiyomi.data.taste

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tachiyomi.data.Database
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.taste.model.CrossSourceGroupChanges
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceGroupPrimaryCandidate
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceIdentityReviewState
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.model.MangaTaste
import tachiyomi.domain.taste.model.MangaTasteClearReceipt
import tachiyomi.domain.taste.model.MangaTasteUndoReceipt
import tachiyomi.domain.taste.model.TagAlias
import tachiyomi.domain.taste.model.TagTaste
import tachiyomi.domain.taste.repository.TasteRepository
import java.util.WeakHashMap

// KMK -->
class TasteRepositoryImpl(
    private val handler: DatabaseHandler,
) : TasteRepository {

    // region manga_taste

    private val ratingWriteMutex = Mutex()
    private val ratingUndoReceipts = WeakHashMap<MangaTasteUndoReceipt, Unit>()
    private val ratingClearReceipts = WeakHashMap<MangaTasteClearReceipt, Unit>()

    override suspend fun getMangaTaste(mangaId: Long): MangaTaste? {
        return handler.awaitOneOrNull {
            manga_tasteQueries.getByMangaId(mangaId, mangaTasteMapper)
        }
    }

    override fun getMangaTasteAsFlow(mangaId: Long): Flow<MangaTaste?> {
        return handler.subscribeToOneOrNull {
            manga_tasteQueries.getByMangaId(mangaId, mangaTasteMapper)
        }
    }

    override suspend fun getAllMangaTastes(): List<MangaTaste> {
        return handler.awaitList {
            manga_tasteQueries.getAll(mangaTasteMapper)
        }
    }

    // KMK --> v0.7.29: reactive Flow for live Loved Manga updates
    override fun getAllMangaTastesAsFlow(): Flow<List<MangaTaste>> {
        return handler.subscribeToList {
            manga_tasteQueries.getAll(mangaTasteMapper)
        }
    }
    // KMK <--

    override suspend fun getMangaTaste(source: Long, url: String): MangaTaste? {
        return handler.awaitOneOrNull {
            manga_tasteQueries.getBySourceUrl(source, url, mangaTasteMapper)
        }
    }

    override fun getMangaTasteAsFlow(source: Long, url: String): Flow<MangaTaste?> {
        return handler.subscribeToOneOrNull {
            manga_tasteQueries.getBySourceUrl(source, url, mangaTasteMapper)
        }
    }

    override suspend fun upsertMangaTaste(taste: MangaTaste) {
        saveMangaTaste(taste, onlyIfAbsent = false, captureUndo = false)
    }

    override suspend fun insertMangaTasteIfAbsent(taste: MangaTaste): Boolean =
        saveMangaTaste(taste, onlyIfAbsent = true, captureUndo = false).first

    override suspend fun writeMangaTasteWithUndo(taste: MangaTaste, onlyIfAbsent: Boolean): MangaTasteUndoReceipt? =
        saveMangaTaste(taste, onlyIfAbsent, captureUndo = true).second

    private suspend fun saveMangaTaste(
        taste: MangaTaste,
        onlyIfAbsent: Boolean,
        captureUndo: Boolean,
    ): Pair<Boolean, MangaTasteUndoReceipt?> = mutateMangaTaste {
        require(taste.mangaId > 0L) { "A MangaTaste must reference a persisted Manga row" }
        val result = handler.await(inTransaction = true) {
            val previous = if (onlyIfAbsent || captureUndo) {
                manga_tasteQueries.getBySourceUrl(taste.source, taste.url, mangaTasteMapper).executeAsOneOrNull()
            } else {
                null
            }
            if (onlyIfAbsent) {
                if (previous != null || manga_tasteQueries.getByMangaId(taste.mangaId, mangaTasteMapper).executeAsOneOrNull() != null) {
                    return@await false to null
                }
            } else {
                manga_tasteQueries.deleteBySourceUrl(taste.source, taste.url)
            }
            manga_tasteQueries.upsert(
                mangaId = taste.mangaId,
                source = taste.source,
                url = taste.url,
                title = taste.title,
                rating = taste.rating.toLong(),
                createdAt = taste.createdAt,
                updatedAt = taste.updatedAt,
            )
            val receipt = if (captureUndo && previous?.rating != taste.rating) {
                val written = manga_tasteQueries.getByMangaId(taste.mangaId, mangaTasteMapper).executeAsOne()
                MangaTasteUndoReceipt(previous, written)
            } else {
                null
            }
            true to receipt
        }
        if (result.first) {
            invalidateMangaTasteReceipts(taste)
            result.second?.let { ratingUndoReceipts[it] = Unit }
        }
        result
    }

    override suspend fun undoMangaTaste(receipt: MangaTasteUndoReceipt): Boolean = mutateMangaTaste {
        if (receipt !in ratingUndoReceipts) return@mutateMangaTaste false
        val expected = receipt.written
        val restored = handler.await(inTransaction = true) {
            val current = manga_tasteQueries.getBySourceUrl(expected.source, expected.url, mangaTasteMapper).executeAsOneOrNull()
            if (current != expected) return@await false
            val previous = receipt.previous
            if (previous == null) {
                manga_tasteQueries.deleteBySourceUrl(expected.source, expected.url)
            } else {
                manga_tasteQueries.restoreRating(
                    rating = previous.rating.toLong(),
                    createdAt = previous.createdAt,
                    updatedAt = previous.updatedAt,
                    mangaId = expected.mangaId,
                    source = expected.source,
                    url = expected.url,
                )
            }
            true
        }
        ratingUndoReceipts.remove(receipt)
        restored
    }

    override suspend fun deleteMangaTaste(mangaId: Long) = mutateMangaTaste {
        handler.await { manga_tasteQueries.delete(mangaId) }
        ratingUndoReceipts.keys.removeAll { it.written.mangaId == mangaId }
        ratingClearReceipts.keys.removeAll { it.deleted.mangaId == mangaId }
        Unit
    }

    override suspend fun deleteMangaTaste(source: Long, url: String) = mutateMangaTaste {
        handler.await { manga_tasteQueries.deleteBySourceUrl(source, url) }
        ratingUndoReceipts.keys.removeAll { it.written.source == source && it.written.url == url }
        ratingClearReceipts.keys.removeAll { it.deleted.source == source && it.deleted.url == url }
        Unit
    }

    override suspend fun deleteMangaTasteWithUndo(source: Long, url: String): MangaTasteClearReceipt? = mutateMangaTaste {
        val deleted = handler.await(inTransaction = true) {
            val previous = manga_tasteQueries.getBySourceUrl(source, url, mangaTasteMapper).executeAsOneOrNull()
                ?: return@await null
            manga_tasteQueries.deleteBySourceUrl(source, url)
            previous
        } ?: return@mutateMangaTaste null
        invalidateMangaTasteReceipts(deleted)
        MangaTasteClearReceipt(deleted).also { ratingClearReceipts[it] = Unit }
    }

    override suspend fun undoMangaTasteClear(receipt: MangaTasteClearReceipt): Boolean = mutateMangaTaste {
        if (receipt !in ratingClearReceipts) return@mutateMangaTaste false
        val deleted = receipt.deleted
        val restored = handler.await(inTransaction = true) {
            val manga = mangasQueries.getMangaById(deleted.mangaId).executeAsOneOrNull()
            if (manga == null || manga.source != deleted.source || manga.url != deleted.url) return@await false
            if (manga_tasteQueries.getBySourceUrl(deleted.source, deleted.url).executeAsOneOrNull() != null ||
                manga_tasteQueries.getByMangaId(deleted.mangaId).executeAsOneOrNull() != null
            ) {
                return@await false
            }
            manga_tasteQueries.upsert(
                mangaId = deleted.mangaId,
                source = deleted.source,
                url = deleted.url,
                title = deleted.title,
                rating = deleted.rating.toLong(),
                createdAt = deleted.createdAt,
                updatedAt = deleted.updatedAt,
            )
            true
        }
        ratingClearReceipts.remove(receipt)
        restored
    }

    override suspend fun deleteAllMangaTastes() = mutateMangaTaste {
        handler.await { manga_tasteQueries.deleteAll() }
        ratingUndoReceipts.clear()
        ratingClearReceipts.clear()
    }

    private fun invalidateMangaTasteReceipts(taste: MangaTaste) {
        ratingUndoReceipts.keys.removeAll {
            val written = it.written
            written.mangaId == taste.mangaId || (written.source == taste.source && written.url == taste.url)
        }
        ratingClearReceipts.keys.removeAll {
            val deleted = it.deleted
            deleted.mangaId == taste.mangaId || (deleted.source == taste.source && deleted.url == taste.url)
        }
    }

    // Keep database commit and receipt bookkeeping ordered even if the caller is cancelled.
    // Weak keys let receipts expire with Action History entries and snackbars.
    private suspend fun <T> mutateMangaTaste(block: suspend () -> T): T =
        ratingWriteMutex.withLock { withContext(NonCancellable) { block() } }

    // endregion

    // region tag_taste

    override suspend fun getTagTaste(normalizedTag: String): TagTaste? {
        return handler.awaitOneOrNull {
            tag_tasteQueries.getByNormalizedTag(normalizedTag, tagTasteMapper)
        }
    }

    override suspend fun getAllTagTastes(): List<TagTaste> {
        return handler.awaitList {
            tag_tasteQueries.getAll(tagTasteMapper)
        }
    }

    override fun getAllTagTastesAsFlow(): Flow<List<TagTaste>> {
        return handler.subscribeToList {
            tag_tasteQueries.getAllAsFlow(tagTasteMapper)
        }
    }

    override suspend fun upsertTagTaste(tagTaste: TagTaste) {
        handler.await(inTransaction = true) {
            tag_tasteQueries.upsert(
                normalizedTag = tagTaste.normalizedTag,
                displayName = tagTaste.displayName,
                preference = tagTaste.preference.toLong(),
                createdAt = tagTaste.createdAt,
                updatedAt = tagTaste.updatedAt,
            )
        }
    }

    override suspend fun deleteTagTaste(normalizedTag: String) {
        handler.await { tag_tasteQueries.delete(normalizedTag) }
    }

    // endregion

    // region tag_alias

    override suspend fun getAllTagAliases(): List<TagAlias> {
        return handler.awaitList {
            tag_aliasQueries.getAll(tagAliasMapper)
        }
    }

    override suspend fun getTagAliasByNormalized(normalizedAlias: String): TagAlias? {
        return handler.awaitOneOrNull {
            tag_aliasQueries.getByNormalizedAlias(normalizedAlias, tagAliasMapper)
        }
    }

    override suspend fun upsertTagAlias(alias: TagAlias) {
        handler.await(inTransaction = true) {
            tag_aliasQueries.upsert(
                alias = alias.alias,
                normalizedAlias = alias.normalizedAlias,
                groupKey = alias.groupKey,
                displayName = alias.displayName,
            )
        }
    }

    override suspend fun deleteTagAlias(alias: String) {
        handler.await { tag_aliasQueries.delete(alias) }
    }

    // endregion

    // KMK --> v0.7.0: Phase 4 – manga_cross_source_link region

    override suspend fun getCrossSourceMangaLinksByGroupId(groupId: String): List<CrossSourceMangaLink> {
        return handler.awaitList {
            manga_cross_source_linkQueries.getByGroupId(groupId, crossSourceMangaLinkMapper)
        }
    }

    override suspend fun getCrossSourceMangaLinkBySourceUrl(source: Long, url: String): CrossSourceMangaLink? {
        return handler.awaitOneOrNull {
            manga_cross_source_linkQueries.getBySourceUrl(source, url, crossSourceMangaLinkMapper)
        }
    }

    override suspend fun getAllCrossSourceMangaLinks(): List<CrossSourceMangaLink> {
        return handler.awaitList {
            manga_cross_source_linkQueries.getAll(crossSourceMangaLinkMapper)
        }
    }

    override fun getAllCrossSourceMangaLinksAsFlow(): Flow<List<CrossSourceMangaLink>> =
        handler.subscribeToList { manga_cross_source_linkQueries.getAll(crossSourceMangaLinkMapper) }

    override suspend fun upsertCrossSourceMangaLinks(links: List<CrossSourceMangaLink>) =
        restoreCrossSourceGroupState(links, emptyList(), emptyList(), emptyList())

    override suspend fun deleteCrossSourceMangaLink(source: Long, url: String) =
        restoreCrossSourceGroupState(emptyList(), listOf(source to url), emptyList(), emptyList())

    override suspend fun deleteCrossSourceMangaLinksByGroupId(groupId: String) {
        writeGroupState(linkKeys = { it }) {
            manga_cross_source_linkQueries.deleteByGroupId(groupId)
        }
    }

    override suspend fun deleteAllCrossSourceMangaLinks() {
        writeGroupState(linkKeys = { it }) {
            manga_cross_source_linkQueries.deleteAll()
        }
    }

    override suspend fun deleteCrossSourceGroupCompletely(groupId: String) {
        writeGroupState(
            linkKeys = { it },
            primaryKeys = { watched -> watched.intersect(setOf(groupId)) },
        ) {
            manga_cross_source_linkQueries.deleteByGroupId(groupId)
            manga_cross_source_group_primaryQueries.deleteByGroupId(groupId)
        }
    }

    override suspend fun restoreCrossSourceGroupState(
        linkUpserts: List<CrossSourceMangaLink>,
        linkDeletes: List<Pair<Long, String>>,
        primaryUpserts: List<CrossSourceGroupPrimary>,
        primaryDeletes: List<String>,
    ) {
        writeGroupState(
            linkKeys = { watched ->
                (
                    linkUpserts.asSequence().map { CrossSourceRecordKey(it.source, it.url) } +
                        linkDeletes.asSequence().map { (source, url) -> CrossSourceRecordKey(source, url) }
                    )
                    .filter { it in watched }
                    .toSet()
            },
            primaryKeys = { watched ->
                (primaryUpserts.asSequence().map { it.groupId } + primaryDeletes.asSequence())
                    .filter { it in watched }
                    .toSet()
            },
        ) {
            for (link in linkUpserts) {
                manga_cross_source_linkQueries.upsert(
                    source = link.source,
                    url = link.url,
                    groupId = link.groupId,
                    title = link.title,
                    createdAt = link.createdAt,
                    updatedAt = link.updatedAt,
                )
            }
            for ((source, url) in linkDeletes) {
                manga_cross_source_linkQueries.deleteBySourceUrl(source, url)
            }
            for (primary in primaryUpserts) {
                manga_cross_source_group_primaryQueries.upsert(
                    groupId = primary.groupId,
                    source = primary.source,
                    url = primary.url,
                    updatedAt = primary.updatedAt,
                )
            }
            for (groupId in primaryDeletes) {
                manga_cross_source_group_primaryQueries.deleteByGroupId(groupId)
            }
        }
    }

    /** Compare only semantic values and publish changes when the outermost transaction commits. */
    private suspend fun writeGroupState(
        linkKeys: (Set<CrossSourceRecordKey>) -> Set<CrossSourceRecordKey> = { emptySet() },
        primaryKeys: (Set<String>) -> Set<String> = { emptySet() },
        write: Database.() -> Unit,
    ) {
        handler.await(inTransaction = true) {
            fun groupOf(key: CrossSourceRecordKey) = manga_cross_source_linkQueries.getBySourceUrl(key.source, key.url).executeAsOneOrNull()?.group_id
            fun primaryOf(id: String) = manga_cross_source_group_primaryQueries.getByGroupId(id).executeAsOneOrNull()?.let { it.source to it.url }
            transaction {
                val publish = CrossSourceGroupChanges.observeWrite { watched ->
                    val beforeLinks = watched.links.takeIf { it.isNotEmpty() }?.let(linkKeys).orEmpty().associateWith(::groupOf)
                    val beforePrimaries = watched.primaries.takeIf { it.isNotEmpty() }?.let(primaryKeys).orEmpty().associateWith(::primaryOf)
                    write()
                    val changedLinks = beforeLinks.filter { (key, group) -> groupOf(key) != group }.keys
                    val changedPrimaries = beforePrimaries.filter { (id, primary) -> primaryOf(id) != primary }.keys
                    CrossSourceGroupChanges.Keys(changedLinks, changedPrimaries)
                }
                if (publish != null) afterCommit(publish)
            }
        }
    }

    // endregion KMK <--

    // KMK --> v0.8.0: manga_cross_source_group_primary region

    override suspend fun getCrossSourceGroupPrimary(groupId: String): CrossSourceGroupPrimary? {
        return handler.awaitOneOrNull {
            manga_cross_source_group_primaryQueries.getByGroupId(groupId, crossSourceGroupPrimaryMapper)
        }
    }

    override suspend fun getAllCrossSourceGroupPrimaries(): List<CrossSourceGroupPrimary> {
        return handler.awaitList {
            manga_cross_source_group_primaryQueries.getAll(crossSourceGroupPrimaryMapper)
        }
    }

    override suspend fun upsertCrossSourceGroupPrimary(primary: CrossSourceGroupPrimary) =
        restoreCrossSourceGroupState(emptyList(), emptyList(), listOf(primary), emptyList())

    override fun observeLinkedSourceIds(): Flow<List<Long>> = handler.subscribeToList {
        manga_cross_source_linkQueries.linkedSourceIds()
    }

    override suspend fun getCrossSourceGroupPrimaryCandidates(sourceId: Long): List<CrossSourceGroupPrimaryCandidate> = handler.awaitList {
        manga_cross_source_linkQueries.primaryCandidatesBySource(sourceId, ::CrossSourceGroupPrimaryCandidate)
    }

    override suspend fun failOverCrossSourceGroupPrimary(
        expected: CrossSourceGroupPrimaryCandidate,
        replacement: CrossSourceGroupPrimary,
        stillEligible: () -> Boolean,
    ): Boolean {
        val groupId = expected.groupId
        require(replacement.groupId == groupId && replacement.source != expected.source)
        var changed = false
        writeGroupState(primaryKeys = { it.intersect(setOf(groupId)) }) {
            val current = manga_cross_source_group_primaryQueries.getByGroupId(groupId, crossSourceGroupPrimaryMapper)
                .executeAsOneOrNull()
            if (current != expected.stored) return@writeGroupState
            val links = manga_cross_source_linkQueries
            if (current == null) {
                val first = links.firstByGroupId(groupId).executeAsOneOrNull()
                if (first?.source != expected.source || first.url != expected.url) return@writeGroupState
            }
            if (links.getBySourceUrl(expected.source, expected.url).executeAsOneOrNull()?.group_id != groupId ||
                links.getBySourceUrl(replacement.source, replacement.url).executeAsOneOrNull()?.group_id != groupId ||
                !stillEligible()
            ) {
                return@writeGroupState
            }
            manga_cross_source_group_primaryQueries.upsert(groupId, replacement.source, replacement.url, replacement.updatedAt)
            changed = true
        }
        return changed
    }

    override suspend fun deleteCrossSourceGroupPrimary(groupId: String) =
        restoreCrossSourceGroupState(emptyList(), emptyList(), emptyList(), listOf(groupId))

    override suspend fun deleteAllCrossSourceGroupPrimaries() {
        writeGroupState(primaryKeys = { it }) {
            manga_cross_source_group_primaryQueries.deleteAll()
        }
    }

    // endregion KMK <--

    // region manga_cross_source_identity_decision

    override suspend fun getCrossSourceIdentityDecision(pair: CrossSourceIdentityPair): CrossSourceIdentityDecision? {
        val canonical = CrossSourceIdentityDecisionPolicy.canonicalPair(pair.left, pair.right)
        return handler.awaitOneOrNull {
            manga_cross_source_identity_decisionQueries.getByPair(
                canonical.left.source,
                canonical.left.url,
                canonical.right.source,
                canonical.right.url,
                crossSourceIdentityDecisionMapper,
            )
        }
    }

    override suspend fun getAllCrossSourceIdentityDecisions(): List<CrossSourceIdentityDecision> {
        return handler.awaitList {
            manga_cross_source_identity_decisionQueries.getAll(crossSourceIdentityDecisionMapper)
        }
    }

    override fun getAllCrossSourceIdentityDecisionsAsFlow(): Flow<List<CrossSourceIdentityDecision>> =
        handler.subscribeToList { manga_cross_source_identity_decisionQueries.getAll(crossSourceIdentityDecisionMapper) }

    override suspend fun upsertCrossSourceIdentityDecisions(decisions: List<CrossSourceIdentityDecision>) {
        require(decisions.size <= CrossSourceIdentityDecisionPolicy.MAX_TRANSFER_ROWS)
        val now = System.currentTimeMillis()
        val canonical = decisions
            .map(CrossSourceIdentityDecisionPolicy::canonicalize)
            .groupBy { it.pair }
            .map { (_, rows) -> rows.reduce(CrossSourceIdentityDecisionPolicy::merge) }
        require(canonical.all { CrossSourceIdentityDecisionPolicy.isValid(it, now) })
        handler.await(inTransaction = true) {
            for (decision in canonical) {
                upsertCrossSourceIdentityDecision(decision)
            }
        }
    }

    override suspend fun replaceCrossSourceIdentityDecision(
        expected: CrossSourceIdentityDecision?,
        replacement: CrossSourceIdentityDecision?,
    ): Boolean = replaceCrossSourceIdentityDecisions(
        listOf(tachiyomi.domain.taste.model.CrossSourceIdentityReplacement(expected, replacement)),
    )

    override suspend fun replaceCrossSourceIdentityDecisions(
        replacements: List<tachiyomi.domain.taste.model.CrossSourceIdentityReplacement>,
    ): Boolean {
        if (replacements.isEmpty()) return false
        require(replacements.size <= CrossSourceIdentityDecisionPolicy.MAX_TRANSFER_ROWS)
        val canonical = replacements.map { change ->
            val pair = change.replacement?.pair ?: change.expected?.pair
                ?: throw IllegalArgumentException("Identity replacement must name a pair")
            Triple(
                CrossSourceIdentityDecisionPolicy.canonicalPair(pair.left, pair.right),
                change.expected?.let(CrossSourceIdentityDecisionPolicy::canonicalize),
                change.replacement?.let(CrossSourceIdentityDecisionPolicy::canonicalize),
            )
        }
        require(canonical.map { it.first }.distinct().size == canonical.size)
        val now = System.currentTimeMillis()
        require(
            canonical.all { (_, _, replacement) ->
                replacement == null || CrossSourceIdentityDecisionPolicy.isValid(replacement, now)
            },
        )
        return handler.await(inTransaction = true) {
            for ((pair, expected, _) in canonical) {
                val current = manga_cross_source_identity_decisionQueries.getByPair(
                    pair.left.source,
                    pair.left.url,
                    pair.right.source,
                    pair.right.url,
                    crossSourceIdentityDecisionMapper,
                ).executeAsOneOrNull()
                if (current != expected) return@await false
            }
            for ((pair, _, replacement) in canonical) {
                if (replacement == null) {
                    manga_cross_source_identity_decisionQueries.deleteByPair(
                        pair.left.source,
                        pair.left.url,
                        pair.right.source,
                        pair.right.url,
                    )
                } else {
                    upsertCrossSourceIdentityDecision(replacement)
                }
            }
            true
        }
    }

    override suspend fun tombstoneAllCrossSourceIdentityDecisions(updatedAt: Long) {
        require(updatedAt > 0L && updatedAt <= System.currentTimeMillis() + CrossSourceIdentityDecisionPolicy.MAX_FUTURE_SKEW_MS)
        handler.await(inTransaction = true) {
            manga_cross_source_identity_decisionQueries.tombstoneAll(updatedAt)
        }
    }

    private fun tachiyomi.data.Database.upsertCrossSourceIdentityDecision(decision: CrossSourceIdentityDecision) {
        manga_cross_source_identity_decisionQueries.upsert(
            leftSource = decision.pair.left.source,
            leftUrl = decision.pair.left.url,
            rightSource = decision.pair.right.source,
            rightUrl = decision.pair.right.url,
            decision = decision.decision.name,
            decisionVersion = decision.decisionVersion.toLong(),
            evidenceVersion = decision.evidenceVersion.toLong(),
            reasonCodes = CrossSourceIdentityDecisionPolicy.encodeReasonCodes(decision.reasonCodes),
            reviewState = decision.reviewState.name,
            createdAt = decision.createdAt,
            updatedAt = decision.updatedAt,
            deletedAt = decision.deletedAt,
        )
    }

    // endregion

    // region recommendation_disabled_source

    override suspend fun getAllDisabledSourceIds(): List<Long> {
        return handler.awaitList { recommendation_disabled_sourceQueries.getAll() }
    }

    override fun getAllDisabledSourceIdsAsFlow(): Flow<List<Long>> {
        return handler.subscribeToList { recommendation_disabled_sourceQueries.getAllAsFlow() }
    }

    override suspend fun disableSource(sourceId: Long) {
        handler.await { recommendation_disabled_sourceQueries.insert(sourceId) }
    }

    override suspend fun enableSource(sourceId: Long) {
        handler.await { recommendation_disabled_sourceQueries.delete(sourceId) }
    }

    // endregion
}

private val mangaTasteMapper = {
        mangaId: Long,
        source: Long,
        url: String,
        title: String,
        rating: Long,
        createdAt: Long,
        updatedAt: Long,
    ->
    MangaTaste(
        mangaId = mangaId,
        source = source,
        url = url,
        title = title,
        rating = rating.toInt(),
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

private val tagTasteMapper = {
        normalizedTag: String,
        displayName: String,
        preference: Long,
        createdAt: Long,
        updatedAt: Long,
    ->
    TagTaste(
        normalizedTag = normalizedTag,
        displayName = displayName,
        preference = preference.toInt(),
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

private val tagAliasMapper = { alias: String, normalizedAlias: String, groupKey: String, displayName: String ->
    TagAlias(
        alias = alias,
        normalizedAlias = normalizedAlias,
        groupKey = groupKey,
        displayName = displayName,
    )
}

// KMK --> v0.7.0: Phase 4
private val crossSourceMangaLinkMapper = {
        source: Long,
        url: String,
        groupId: String,
        title: String,
        createdAt: Long,
        updatedAt: Long,
    ->
    CrossSourceMangaLink(
        source = source,
        url = url,
        groupId = groupId,
        title = title,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
// KMK <--

// KMK --> v0.8.0
private val crossSourceGroupPrimaryMapper = { groupId: String, source: Long, url: String, updatedAt: Long ->
    CrossSourceGroupPrimary(
        groupId = groupId,
        source = source,
        url = url,
        updatedAt = updatedAt,
    )
}
// KMK <--

private val crossSourceIdentityDecisionMapper = {
        leftSource: Long,
        leftUrl: String,
        rightSource: Long,
        rightUrl: String,
        decision: String,
        decisionVersion: Long,
        evidenceVersion: Long,
        reasonCodes: String,
        reviewState: String,
        createdAt: Long,
        updatedAt: Long,
        deletedAt: Long?,
    ->
    CrossSourceIdentityDecision(
        pair = CrossSourceIdentityPair(
            CrossSourceRecordKey(leftSource, leftUrl),
            CrossSourceRecordKey(rightSource, rightUrl),
        ),
        decision = CrossSourceIdentityDecisionValue.valueOf(decision),
        decisionVersion = decisionVersion.toInt(),
        evidenceVersion = evidenceVersion.toInt(),
        reasonCodes = requireNotNull(CrossSourceIdentityDecisionPolicy.decodeReasonCodes(reasonCodes)) {
            "Invalid cross-source identity reason codes"
        },
        reviewState = CrossSourceIdentityReviewState.valueOf(reviewState),
        createdAt = createdAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
    )
}
// KMK <--
