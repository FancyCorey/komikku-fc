package exh.recs.links

import androidx.compose.runtime.Immutable
import exh.recs.matching.GroupTrackingMembershipCoordinator
import exh.util.GroupUndoJournal
import exh.util.GroupUndoRecorder
import exh.util.RatedLinkKey
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.RestoreCrossSourceGroupState
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceRecordKey

// KMK 0.9.6: change the main source of many groups at once, and fold a source that a group lists more than once

/** One entry of a group, with what decides between entries of the same source. */
internal data class MainSourceEntry(
    val groupId: String,
    val key: CrossSourceRecordKey,
    val inLibrary: Boolean,
    val savedChapters: Long,
    val addedAt: Long,
)

/** The library entry first, then the one with the most saved chapters, then the newest. */
internal val repeatedEntryOrder: Comparator<MainSourceEntry> =
    compareByDescending<MainSourceEntry> { it.inLibrary }
        .thenByDescending { it.savedChapters }
        .thenByDescending { it.addedAt }

/** @param main the entry the app shows as the group's main, chosen by the user or not. */
internal data class MainSourceGroup(val groupId: String, val main: CrossSourceRecordKey, val entries: List<MainSourceEntry>)

internal fun mainSourceGroups(entries: List<MainSourceEntry>, stored: List<CrossSourceGroupPrimary>): List<MainSourceGroup> {
    val primaries = stored.associate { it.groupId to CrossSourceRecordKey(it.source, it.url) }
    return entries.groupBy { it.groupId }.map { (id, members) ->
        // The same fallback as the group page and the catalogue: a missing choice means the first entry.
        val main = members.find { it.key == primaries[id] } ?: members.first()
        MainSourceGroup(id, main.key, members)
    }
}

internal data class MainSourceCount(val source: Long, val groups: Int)

internal data class MainSourceChange(val groupId: String, val from: CrossSourceRecordKey, val to: CrossSourceRecordKey)

/** @param without groups that do not have the new source. They keep their main. */
internal data class MainSourcePlan(
    val source: Long,
    val changes: List<MainSourceChange>,
    val already: Int,
    val without: List<String>,
)

@Immutable
internal class MainSourceChoices(
    val groups: List<MainSourceGroup>,
    val installed: Set<Long>,
    private val names: Map<Long, String>,
    private val languages: Map<Long, String> = emptyMap(),
) {
    /** Every main source in use, most groups first. */
    val mains: List<MainSourceCount> = groups.groupingBy { it.main.source }.eachCount().ranked()

    fun scope(from: Long?): List<MainSourceGroup> = if (from == null) groups else groups.filter { it.main.source == from }

    /** Installed sources those groups already have. */
    fun targets(from: Long?): List<MainSourceCount> = scope(from)
        .flatMap { group -> group.entries.map { it.key.source }.distinct() }
        .filter { it in installed && it != from }
        .groupingBy { it }.eachCount().ranked()

    fun plan(from: Long?, to: Long): MainSourcePlan {
        val (with, without) = scope(from).partition { group -> group.entries.any { it.key.source == to } }
        val (already, change) = with.partition { it.main.source == to }
        return MainSourcePlan(
            source = to,
            changes = change.map { group ->
                val best = group.entries.filter { it.key.source == to }.sortedWith(repeatedEntryOrder).first()
                MainSourceChange(group.groupId, group.main, best.key)
            },
            already = already.size,
            without = without.map { it.groupId },
        )
    }

    /** The source's name, with its language when another source here has the same name. */
    fun name(source: Long): String? {
        val name = names[source] ?: return null
        val shared = shown.count { names[it]?.collisionKey() == name.collisionKey() } > 1
        val language = languages[source]?.takeIf { shared && it.isNotBlank() } ?: return name
        return "$name ($language)"
    }

    private val shown: Set<Long> by lazy { groups.flatMapTo(mutableSetOf()) { group -> group.entries.map { it.key.source } } }

    private fun Map<Long, Int>.ranked() = map { (source, count) -> MainSourceCount(source, count) }
        .sortedWith(compareByDescending<MainSourceCount> { it.groups }.thenBy { names[it.source]?.collisionKey().orEmpty() }.thenBy { it.source })
}

/** Saves every change in one transaction with one undo entry, or nothing when a group changed after it was reviewed. */
internal suspend fun saveGroupMainSources(
    changes: List<MainSourceChange>,
    primaries: GetCrossSourceGroupPrimary,
    write: RestoreCrossSourceGroupState,
    read: suspend (ids: List<String>, stored: List<CrossSourceGroupPrimary>) -> List<MainSourceGroup>,
): LinkGroupMutationResult = GroupTrackingMembershipCoordinator.withMembershipLock {
    val ids = changes.map { it.groupId }.toSet()
    val stored = primaries.awaitAll().filter { it.groupId in ids }
    val current = read(ids.toList(), stored).associateBy { it.groupId }
    val unchanged = changes.isNotEmpty() && changes.all { change ->
        current[change.groupId]?.let { group -> group.main == change.from && group.entries.any { it.key == change.to } } == true
    }
    if (!unchanged) return@withMembershipLock LinkGroupMutationResult(false, stale = true)
    val entry = GroupUndoRecorder.buildSetPrimariesEntry(
        previous = stored.associateBy { it.groupId },
        chosen = changes.associate { it.groupId to RatedLinkKey(it.to.source, it.to.url) },
    )
    val now = System.currentTimeMillis()
    write.await(
        linkUpserts = emptyList(),
        linkDeletes = emptyList(),
        primaryUpserts = changes.map { CrossSourceGroupPrimary(it.groupId, it.to.source, it.to.url, now) },
        primaryDeletes = emptyList(),
    )
    entry?.let(GroupUndoJournal::record)
    LinkGroupMutationResult(true, entry?.id)
}

/** What a group page shows for one source: one entry, and the others behind it. */
internal data class GroupSourceEntries(val shown: LinkGroupMember, val repeats: List<LinkGroupMember>)

internal fun LinkGroup.bySource(): List<GroupSourceEntries> = members.groupBy { it.link.source }.values.map { entries ->
    val ranked = entries.sortedWith { a, b -> repeatedEntryOrder.compare(a.mainSourceEntry(), b.mainSourceEntry()) }
    val shown = primary?.takeIf { it in entries } ?: ranked.first()
    GroupSourceEntries(shown, ranked - shown)
}

private fun LinkGroupMember.mainSourceEntry() = MainSourceEntry(
    groupId = link.groupId,
    key = CrossSourceRecordKey(link.source, link.url),
    inLibrary = manga?.favorite == true,
    savedChapters = savedChapters,
    addedAt = link.createdAt,
)
