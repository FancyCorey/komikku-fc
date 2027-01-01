package eu.kanade.tachiyomi.data.sync.optional

import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWork
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkList
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkSource
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWorkSourceProgress
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackingExclusion
import okio.ByteString.Companion.encodeUtf8
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import java.time.Instant
import java.time.ZoneOffset

internal object TrackingMerge {
    /**
     * Unresolved choices leave a preview only. Apply the snapshot once every choice has been resolved.
     * A null remote is an unavailable snapshot. A missing remote work needs a tombstone to supersede the baseline.
     */
    fun merge(
        base: TrackingSnapshot?,
        local: TrackingSnapshot,
        remote: TrackingSnapshot?,
        picks: Map<String, Pick> = emptyMap(),
    ): TrackingPlan = Merge(base, local, remote, picks).run()

    private enum class Side { BASE, LOCAL, REMOTE }

    private data class Edition(val source: Long, val url: String) : Comparable<Edition> {
        override fun compareTo(other: Edition): Int = compareValuesBy(this, other, Edition::source, Edition::url)
    }

    private data class Row(val side: Side, val work: BackupLocalTrackedWork) {
        val editions = work.sources.mapTo(hashSetOf()) { it.edition }
        val omitsEditions = !work.hasSources && editions.isEmpty()
        val verified = work.sources.asSequence()
            .filter { it.source > 0 && it.url.isNotBlank() && it.confirmation == LocalTrackedWorkSourceConfirmation.USER_CONFIRMED.name }
            .map { it.edition }
            .toSet()
    }

    // Index all claims to detect ownership collisions. Only confirmed, portable editions can establish a match.
    private fun components(rows: List<Row>): List<List<Row>> {
        val byId = mutableMapOf<String, MutableList<Int>>()
        val byEdition = mutableMapOf<Edition, MutableList<Int>>()
        rows.forEachIndexed { index, row ->
            byId.getOrPut(row.work.id) { mutableListOf() }.add(index)
            row.editions.forEach { byEdition.getOrPut(it) { mutableListOf() }.add(index) }
        }
        val visited = BooleanArray(rows.size)
        return buildList {
            rows.indices.forEach { seed ->
                if (visited[seed]) return@forEach
                val queue = ArrayDeque<Int>()
                fun enqueue(index: Int) {
                    if (!visited[index]) {
                        visited[index] = true
                        queue.addLast(index)
                    }
                }
                enqueue(seed)
                add(
                    buildList {
                        while (queue.isNotEmpty()) {
                            val row = rows[queue.removeFirst()]
                            add(row)
                            byId.remove(row.work.id)?.forEach(::enqueue)
                            row.editions.forEach { edition -> byEdition.remove(edition)?.forEach(::enqueue) }
                        }
                    },
                )
            }
        }
    }

    private class Merge(
        private val base: TrackingSnapshot?,
        private val local: TrackingSnapshot,
        private val remote: TrackingSnapshot?,
        private val picks: Map<String, Pick>,
    ) {
        private val baseRemoved = base?.removed.orEmpty().toSet()
        private val remoteRemoved = remote?.removed.orEmpty().toSet()
        private val removed = (baseRemoved + local.removed + remoteRemoved).toMutableSet()
        private val localRemoved = local.removed.toSet()
        private val inheritedExclusions = base?.exclusions.orEmpty().mapTo(hashSetOf()) { it.edition }
        private val localExclusions = local.exclusions.mapTo(hashSetOf()) { it.edition }
        private val remoteExclusions = (remote ?: base)?.exclusions.orEmpty().mapTo(hashSetOf()) { it.edition }
        // A complete snapshot can clear an exclusion on an edition that stays detached.
        private val excluded = (localExclusions + remoteExclusions).filterTo(hashSetOf()) {
            it !in inheritedExclusions || (it in localExclusions && it in remoteExclusions)
        }
        private val approvedAttachments = hashSetOf<Edition>()
        private val conflicts = mutableListOf<TrackingChoice>()

        fun run(): TrackingPlan {
            val rows = buildList {
                addRows(Side.BASE, base)
                addRows(Side.LOCAL, local)
                addRows(Side.REMOTE, remote)
            }
            val localById = local.works.associateBy { it.id }
            val works = components(rows).flatMap(::mergeComponent).map { work ->
                val current = localById[work.id] ?: return@map work
                work.copy(createdAt = current.createdAt, updatedAt = maxOf(work.updatedAt, current.createdAt))
            }.sortedBy { it.id }
            removed.removeAll(works.map { it.id }.toSet())
            return TrackingPlan(
                snapshot = TrackingSnapshot(
                    works = works,
                    exclusions = excluded.sorted().map { BackupLocalTrackingExclusion(it.source, it.url) },
                    removed = removed.sorted(),
                    version = local.version,
                ),
                conflicts = conflicts.sortedWith(compareBy(TrackingChoice::title, TrackingChoice::id)),
            )
        }

        private fun MutableList<Row>.addRows(side: Side, snapshot: TrackingSnapshot?) {
            val tombstones = when (side) {
                Side.BASE -> baseRemoved
                Side.LOCAL -> localRemoved
                Side.REMOTE -> remoteRemoved
            }
            snapshot?.works.orEmpty().asSequence()
                .filterNot { it.id in tombstones }
                .map { it.ordered() }
                .distinct()
                .sortedBy { it.id }
                .mapTo(this) { Row(side, it) }
        }

        private fun mergeComponent(rows: List<Row>): List<BackupLocalTrackedWork> {
            val previous = rows.filter { it.side == Side.BASE }
            val here = rows.filter { it.side == Side.LOCAL }
            val there = rows.filter { it.side == Side.REMOTE }
            val before = previous.singleOrNull()
            val localRow = here.singleOrNull()
            val remoteRow = there.singleOrNull()
            val ids = rows.mapTo(sortedSetOf()) { it.work.id }
            val title = (localRow ?: before ?: remoteRow)?.work?.title ?: rows.minOf { it.work.title }
            val choices = Choices(ids.first(), title, picks, conflicts)

            if (previous.size > 1 || here.size > 1 || there.size > 1 || rows.any { !validChildren(it.work) } || !verifiedComponent(rows)) {
                val remoteIds = there.mapTo(hashSetOf()) { it.work.id }
                val remoteEditions = there.flatMapTo(hashSetOf()) { it.editions }
                val remoteRows = there + previous.filter { row ->
                    row.work.id !in remoteRemoved && row.work.id !in remoteIds && row.editions.none { it in remoteEditions }
                }
                val localValid = uniqueOwnership(here)
                val remoteValid = uniqueOwnership(remoteRows)
                val pick = choices.pick(
                    "ownership",
                    if (localValid) groupLabel("this device", here) else "Tracking entries on this device overlap",
                    if (remoteValid) groupLabel("the other device", remoteRows) else "Tracking entries on the other device overlap",
                    localAllowed = localValid,
                    remoteAllowed = remoteValid,
                )
                val selected = when {
                    pick == Pick.REMOTE -> remoteRows
                    localValid -> here
                    else -> emptyList()
                }
                val works = if (pick != null && uniqueOwnership(previous) && localValid && remoteValid) {
                    transferEditionEdits(previous, here, remoteRows, selected, choices)
                } else {
                    selected.map { it.work }
                }
                return finish(ids, works, keepMembership = true, retire = pick != null)
            }

            // Prefer the accepted ID, unless the other device retired it and supplied its verified replacement.
            val canonical = when {
                before != null && (before.work.id !in remoteRemoved || remoteRow == null) -> before.work.id
                remoteRow != null -> remoteRow.work.id
                before != null -> before.work.id
                else -> checkNotNull(localRow).work.id
            }
            val b = before?.work
            val l = localRow?.work
            val r = remoteRow?.work
            val remoteDeleted = r == null && canonical in remoteRemoved
            // Two omissions cannot supersede a live baseline without a tombstone.
            val localDeleted = l == null && (canonical in localRemoved || (b != null && r != null))
            val staleLocal = l != null && l.id in baseRemoved && !sameWork(l, b)
            val staleRemote = r != null && r.id in baseRemoved && !sameWork(r, b)

            if (localDeleted && r != null) {
                val pick = choices.pick(
                    if (staleRemote) "older-copy" else "removal",
                    "Stop tracking on both devices",
                    "Keep tracking · ${r.summary()}",
                )
                val retained = if (pick == Pick.LOCAL) null else r.copy(id = canonical)
                return finish(ids, listOfNotNull(retained), keepMembership = true, retire = pick != null)
            }

            val selected = when {
                staleLocal || staleRemote -> {
                    val fallback = if (remoteDeleted || localDeleted) null else b
                    val localValue = l ?: if (localDeleted) null else fallback
                    val remoteValue = r ?: if (remoteDeleted) null else fallback
                    val result = choices.workChoice("older-copy", localValue, remoteValue)
                    return finish(ids, listOfNotNull(result?.copy(id = canonical)), keepMembership = true)
                }
                remoteDeleted && l != null && !sameWork(l, b) -> {
                    val result = choices.workChoice("removal", l, null)
                    return finish(ids, listOfNotNull(result?.copy(id = canonical)), keepMembership = true)
                }
                remoteDeleted || localDeleted -> null
                l == null || r == null -> l ?: r ?: b
                b == null -> {
                    if (sameWork(l, r)) {
                        l
                    } else {
                        choices.workChoice("first-sync", l, r)
                    }
                }
                else -> mergeWork(b, l, r, choices)
            }
            if (selected != null && selected.sources.isEmpty() && b?.sources?.isNotEmpty() == true) {
                // Independent membership removals can otherwise leave an orphan work.
                val result = choices.workChoice("empty-group", l, r ?: b)
                return finish(ids, listOfNotNull(result?.copy(id = canonical)), keepMembership = true)
            }
            val withExclusions = selected?.let {
                reconcileExclusions(it.copy(id = canonical), l, r, choices)
            }
            return finish(ids, listOfNotNull(withExclusions))
        }

        private fun verifiedComponent(rows: List<Row>): Boolean {
            if (rows.size == 1) {
                val row = rows.single()
                // A Local folder path does not identify the same edition on another device.
                return row.side != Side.REMOTE || row.editions.none { it.source == 0L }
            }
            // At most one row per side here. Every connection needs a verified shared edition
            // or continuity of an accepted ID when a payload omits its membership.
            val first = rows.first()
            val connected = rows.filter { it == first || verifiedMatch(first, it) }
            return rows.all { row -> connected.any { verifiedMatch(it, row) } }
        }

        private fun verifiedMatch(left: Row, right: Row): Boolean =
            left === right || left.verified.any { it in right.verified } ||
                (
                    left.work.id == right.work.id && (
                        left.editions == right.editions ||
                            left.omitsEditions || right.omitsEditions
                        ) && (left.side == Side.BASE || right.side == Side.BASE)
                    )

        private fun uniqueOwnership(rows: List<Row>): Boolean {
            val ids = mutableSetOf<String>()
            val editions = mutableSetOf<Edition>()
            return rows.all { row -> validChildren(row.work) && ids.add(row.work.id) && row.editions.all(editions::add) }
        }

        private fun validChildren(work: BackupLocalTrackedWork): Boolean =
            work.sources.distinctBy { it.edition }.size == work.sources.size &&
                work.sourceProgress.distinctBy { it.edition }.size == work.sourceProgress.size &&
                work.lists.distinctBy { it.name.lowercase() }.size == work.lists.size

        private fun groupLabel(device: String, rows: List<Row>): String = buildString {
            if (rows.isEmpty()) {
                append("Stop tracking these works and discard their status, progress, scores, dates, and lists")
            } else {
                append("Use the groups from $device, including each group's status, reading position, score, dates, and lists.")
                append(" Its listed editions stay tracked, even if the other layout excludes them.")
                append(" Edition details with a verified match and shared history can carry over.")
                append(" Other details from the layout you leave behind will be lost.")
                rows.sortedBy { it.work.id }.forEach { row ->
                    val work = row.work
                    append("\n\n${work.title} · ${work.summary()}")
                    val progress = work.sourceProgress.associateBy { it.edition }
                    work.sources.forEach { source ->
                        append("\n${source.title} · ${editionProgressLabel(progress[source.edition])}")
                    }
                }
            }
        }

        private fun verifiedMembers(rows: List<Row>): Map<Edition, Member> = buildMap {
            rows.forEach { row ->
                row.work.members().forEach { (edition, member) ->
                    if (edition in row.verified) put(edition, member)
                }
            }
        }

        private fun transferEditionEdits(
            previous: List<Row>,
            here: List<Row>,
            there: List<Row>,
            selected: List<Row>,
            choices: Choices,
        ): List<BackupLocalTrackedWork> {
            val base = verifiedMembers(previous)
            val local = verifiedMembers(here)
            val remote = verifiedMembers(there)
            return selected.map { row ->
                val work = row.work
                val original = work.members()
                val merged = original.mapValues { (edition, member) ->
                    val b = base[edition]
                    val l = local[edition]
                    val r = remote[edition]
                    if (edition in row.verified && b != null && l != null && r != null) {
                        mergeEdition(b, l, r, choices, edition)
                    } else {
                        member
                    }
                }
                if (merged == original) return@map work
                val aggregate = work.progressOption()
                val knownEdition = aggregate.edition
                val edition = knownEdition ?: original.keys.singleOrNull()?.takeIf { aggregate.position == Progress() }
                val oldProgress = edition?.let { original[it]?.progress }
                val newProgress = edition?.let { merged[it]?.progress }
                val followsEdition = aggregate.position == Progress() ||
                    (oldProgress != null && aggregate.position.copy(at = 0) == oldProgress.position().copy(at = 0))
                val updated = if (edition != null && followsEdition && oldProgress?.content() != newProgress?.content()) {
                    work.withProgress(newProgress?.position() ?: Progress())
                } else {
                    work
                }
                updated.withMembers(merged.values.mapNotNull { it.source }, merged.values.mapNotNull { it.progress })
            }
        }

        private fun finish(
            ids: Set<String>,
            works: List<BackupLocalTrackedWork>,
            keepMembership: Boolean = false,
            retire: Boolean = true,
        ): List<BackupLocalTrackedWork> {
            // Retire aliases as well, so a device returning with one cannot recreate a second work.
            val active = works.mapTo(hashSetOf()) { it.id }
            if (retire) ids.filterTo(removed) { it !in active }
            if (keepMembership) {
                works.forEach { work -> work.sources.forEach { excluded.remove(it.edition) } }
            }
            return works
        }

        private fun reconcileExclusions(
            work: BackupLocalTrackedWork,
            localWork: BackupLocalTrackedWork?,
            remoteWork: BackupLocalTrackedWork?,
            choices: Choices,
        ): BackupLocalTrackedWork? {
            val localEditions = localWork?.sources.orEmpty().mapTo(hashSetOf()) { it.edition }
            val remoteEditions = remoteWork?.sources.orEmpty().mapTo(hashSetOf()) { it.edition }
            val allowed = work.sources.filter { source ->
                val edition = source.edition
                if (edition in approvedAttachments) return@filter true
                if (edition !in localExclusions && edition !in remoteExclusions) return@filter true
                val localTracks = edition in localEditions && edition !in localExclusions
                val remoteTracks = edition in remoteEditions && edition !in remoteExclusions
                val keep = when {
                    localTracks && remoteTracks -> true
                    !localTracks && !remoteTracks -> false
                    else -> choices.useRemote(
                        "exclusion",
                        if (localTracks) "Track ${source.title}" else "Keep ${source.title} excluded from tracking",
                        if (remoteTracks) "Track ${source.title}" else "Keep ${source.title} excluded from tracking",
                        edition,
                    ) == remoteTracks
                }
                if (keep) {
                    excluded.remove(edition)
                } else {
                    excluded.add(edition)
                }
                keep
            }
            if (allowed.size == work.sources.size) return work
            if (allowed.isEmpty()) return null
            return work.withMembers(allowed, work.sourceProgress)
        }

        private fun mergeWork(
            base: BackupLocalTrackedWork,
            local: BackupLocalTrackedWork,
            remote: BackupLocalTrackedWork,
            choices: Choices,
        ): BackupLocalTrackedWork {
            val name = choices.field("Title", base.name(), local.name(), remote.name(), { it.first })
            val status = choices.field("Status", base.status, local.status, remote.status, ::statusLabel)
            val score = choices.field("Score", base.score(), local.score(), remote.score(), { it?.let { "$it / 100" } ?: "No score" })
            val dates = mergeDates(base, local, remote, choices)
            val localProgress = local.progressOption()
            val remoteProgress = remote.progressOption()
            val sharedLabel = localProgress.label() == remoteProgress.label()
            val distinctEditions = listOfNotNull(localProgress.edition, remoteProgress.edition).distinct().sorted()
            val progress = choices.field(
                "Reading progress",
                base.progressOption(),
                localProgress,
                remoteProgress,
                {
                    val edition = if (sharedLabel && distinctEditions.size > 1) {
                        val index = distinctEditions.indexOfFirst { edition -> edition == it.edition }
                        if (index >= 0) " · Edition ${index + 1}" else ""
                    } else {
                        ""
                    }
                    it.label() + edition
                },
            ) { it.position.copy(at = 0) }.position
            val members = mergeMembers(base, local, remote, choices)
            val lists = mergeLists(base, local, remote, choices)
            val sources = members.mapNotNull { it.source }
            val removedProgress = (local.sourceProgress + remote.sourceProgress + base.sourceProgress)
                .filter { it.source == progress.source && it.chapterUrl == progress.url }
            val attached = sources.mapTo(hashSetOf()) { it.edition }
            val aggregate = if (removedProgress.isNotEmpty() && removedProgress.none { it.edition in attached }) {
                Progress()
            } else {
                progress
            }
            return local.copy(
                title = name.first,
                normalizedTitle = name.second,
                status = status,
                score = score ?: 0.0,
                hasScore = score != null,
                scoreScaleVersion = 1,
                startDate = dates.start ?: 0L,
                hasStartDate = dates.start != null,
                finishDate = dates.finish ?: 0L,
                hasFinishDate = dates.finish != null,
                lists = lists,
                hasLists = local.hasLists || remote.hasLists || base.hasLists || lists.isNotEmpty(),
                createdAt = base.createdAt,
                updatedAt = maxOf(base.updatedAt, local.updatedAt, remote.updatedAt),
                hasSources = local.hasSources || remote.hasSources || base.hasSources || members.any { it.source != null },
                hasSourceProgress = local.hasSourceProgress || remote.hasSourceProgress || base.hasSourceProgress ||
                    members.any { it.progress != null },
            ).withProgress(aggregate).withMembers(
                sources,
                members.mapNotNull { it.progress },
            )
        }

        private fun mergeDates(
            base: BackupLocalTrackedWork,
            local: BackupLocalTrackedWork,
            remote: BackupLocalTrackedWork,
            choices: Choices,
        ): Dates {
            val b = base.dates()
            val l = local.dates()
            val r = remote.dates()
            // If independent edits would invert the dates, choose a valid pair in one decision.
            val start = threeWay(b.start, l.start, r.start)
            val finish = threeWay(b.finish, l.finish, r.finish)
            val starts = if (start is Decision.Value) listOf(start.value) else listOf(l.start, r.start)
            val finishes = if (finish is Decision.Value) listOf(finish.value) else listOf(l.finish, r.finish)
            if (starts.any { s -> finishes.any { f -> s != null && f != null && s > f } }) {
                return if (choices.useRemote("dates", l.label(), r.label())) r else l
            }
            return Dates(
                choices.resolve("Start date", start, l.start, r.start, ::dateLabel),
                choices.resolve("Finish date", finish, l.finish, r.finish, ::dateLabel),
            )
        }

        private fun mergeMembers(
            base: BackupLocalTrackedWork,
            local: BackupLocalTrackedWork,
            remote: BackupLocalTrackedWork,
            choices: Choices,
        ): List<Member> {
            val b = base.members()
            val l = local.members(base)
            val r = remote.members(base)
            return (b.keys + l.keys + r.keys).sorted().map { edition ->
                val before = b[edition] ?: Member()
                val here = l[edition] ?: Member()
                val there = r[edition] ?: Member()
                val title = (here.source ?: there.source ?: before.source)?.title ?: "Edition"
                if (here.source == null || there.source == null) {
                    val changedAggregate = when {
                        here.source != null -> local.changedProgressFor(base, edition)
                        there.source != null -> remote.changedProgressFor(base, edition)
                        else -> false
                    }
                    val decision = if (before.source != null && changedAggregate) {
                        Decision.Conflict
                    } else {
                        threeWay(before.content(), here.content(), there.content())
                    }
                    val member = when {
                        decision == Decision.Conflict -> {
                            if (choices.useRemote("member", here.label(title), there.label(title), edition)) there else here
                        }
                        decision == Decision.Value(here.content()) -> here
                        else -> there
                    }
                    // Choosing to retain an edited member also resolves the exclusion from its removal.
                    if (decision == Decision.Conflict && member.source != null) {
                        approvedAttachments.add(edition)
                        excluded.remove(edition)
                    }
                    member
                } else {
                    mergeEdition(before, here, there, choices, edition)
                }
            }
        }

        private fun mergeEdition(
            base: Member,
            local: Member,
            remote: Member,
            choices: Choices,
            edition: Edition,
        ): Member {
            val here = checkNotNull(local.source)
            val there = checkNotNull(remote.source)
            val source = mergeSource(base.source, here, there, choices, edition)
            val progress = choices.field(
                "Edition progress",
                base.progress,
                local.progress,
                remote.progress,
                { "${source.title} · ${editionProgressLabel(it)}" },
                edition,
            ) { it?.content() }
            return Member(source, progress)
        }

        private fun mergeSource(
            base: BackupLocalTrackedWorkSource?,
            local: BackupLocalTrackedWorkSource,
            remote: BackupLocalTrackedWorkSource,
            choices: Choices,
            edition: Edition,
        ): BackupLocalTrackedWorkSource {
            val title = choices.field("Edition title", base?.title, local.title, remote.title, { it.orEmpty() }, edition)
                ?: local.title
            val confirmation = choices.field(
                "Edition confirmation",
                base?.verification(),
                local.verification(),
                remote.verification(),
                { if (it?.first == LocalTrackedWorkSourceConfirmation.USER_CONFIRMED.name) "Confirmed edition" else "Suggested edition" },
                edition,
            ) ?: local.verification()
            val optedOut = choices.field(
                "Shared progress",
                base?.inheritanceOptedOut,
                local.inheritanceOptedOut,
                remote.inheritanceOptedOut,
                { if (it == true) "Keep $title's progress separate" else "Share progress for $title" },
                edition,
            )
            return local.copy(
                title = title,
                confirmation = confirmation.first,
                confidence = confirmation.second,
                inheritanceOptedOut = optedOut == true,
                createdAt = base?.createdAt ?: local.createdAt,
                updatedAt = maxOf(local.updatedAt, remote.updatedAt),
            )
        }

        private fun mergeLists(
            base: BackupLocalTrackedWork,
            local: BackupLocalTrackedWork,
            remote: BackupLocalTrackedWork,
            choices: Choices,
        ): List<BackupLocalTrackedWorkList> {
            val b = base.lists.associateBy { it.name.lowercase() }
            val l = local.lists.takeIf { local.hasLists || it.isNotEmpty() }?.associateBy { it.name.lowercase() } ?: b
            val r = remote.lists.takeIf { remote.hasLists || it.isNotEmpty() }?.associateBy { it.name.lowercase() } ?: b
            return (b.keys + l.keys + r.keys).sorted().mapNotNull { key ->
                choices.field(
                    "Tracking list",
                    b[key],
                    l[key],
                    r[key],
                    { it?.name ?: "Remove from tracking list" },
                    detail = key,
                ) { it?.name }
            }
        }
    }

    private sealed interface Decision<out T> {
        data class Value<T>(val value: T) : Decision<T>
        data object Conflict : Decision<Nothing>
    }

    private fun <T> threeWay(base: T, local: T, remote: T): Decision<T> = when {
        local == remote || remote == base -> Decision.Value(local)
        local == base -> Decision.Value(remote)
        else -> Decision.Conflict
    }

    private class Choices(
        private val anchor: String,
        private val title: String,
        private val picks: Map<String, Pick>,
        private val conflicts: MutableList<TrackingChoice>,
    ) {
        fun useRemote(field: String, local: String, remote: String, edition: Edition? = null, detail: String = ""): Boolean =
            pick(field, local, remote, edition, detail) == Pick.REMOTE

        fun pick(
            field: String,
            local: String,
            remote: String,
            edition: Edition? = null,
            detail: String = "",
            localAllowed: Boolean = true,
            remoteAllowed: Boolean = true,
        ): Pick? {
            val id = id(field, edition, detail)
            val pick = picks[id]
            if (pick == null || (pick == Pick.LOCAL && !localAllowed) || (pick == Pick.REMOTE && !remoteAllowed)) {
                conflicts += TrackingChoice(id, title, local, remote)
                return null
            }
            return pick
        }

        private fun id(field: String, edition: Edition?, detail: String): String {
            val key = listOf(anchor, field, edition?.source.toString(), edition?.url.orEmpty(), detail)
                .joinToString("") { "${it.length}:$it" }
            return key.encodeUtf8().sha256().hex()
        }

        fun workChoice(field: String, local: BackupLocalTrackedWork?, remote: BackupLocalTrackedWork?): BackupLocalTrackedWork? =
            if (useRemote(field, local.summary(), remote.summary())) remote else local

        fun <T> field(
            label: String,
            base: T,
            local: T,
            remote: T,
            describe: (T) -> String,
            edition: Edition? = null,
            detail: String = "",
        ): T = field(label, base, local, remote, describe, edition, detail) { it }

        fun <T, K> field(
            label: String,
            base: T,
            local: T,
            remote: T,
            describe: (T) -> String,
            edition: Edition? = null,
            detail: String = "",
            content: (T) -> K,
        ): T {
            val b = content(base)
            val l = content(local)
            val r = content(remote)
            return when {
                l == r || r == b -> local
                l == b -> remote
                useRemote(label, "$label · ${describe(local)}", "$label · ${describe(remote)}", edition, detail) -> remote
                else -> local
            }
        }

        fun <T> resolve(label: String, decision: Decision<T>, local: T, remote: T, describe: (T) -> String): T =
            when (decision) {
                is Decision.Value -> decision.value
                Decision.Conflict -> if (useRemote(label, "$label · ${describe(local)}", "$label · ${describe(remote)}")) remote else local
            }
    }

    private data class Progress(
        val source: Long? = null,
        val number: Double? = null,
        val url: String = "",
        val label: String = "",
        val at: Long = 0,
    )

    private data class ProgressOption(val position: Progress, val edition: Edition?, val editionTitle: String?) {
        fun label(): String = listOfNotNull(
            progressLabel(position),
            editionTitle,
            safeChapterLabel(position.label, position.number),
        ).joinToString(" · ")
    }

    private data class Dates(val start: Long?, val finish: Long?) {
        fun label(): String = "Start ${dateLabel(start)} · Finish ${dateLabel(finish)}"
    }

    private data class Member(
        val source: BackupLocalTrackedWorkSource? = null,
        val progress: BackupLocalTrackedWorkSourceProgress? = null,
    ) {
        fun content() = Member(source?.content(), progress?.content())
        fun label(title: String): String = if (source == null) {
            "Remove $title from this tracking group"
        } else {
            "Keep $title in this tracking group · ${editionProgressLabel(progress)}"
        }
    }

    private val BackupLocalTrackedWorkSource.edition get() = Edition(source, url)
    private val BackupLocalTrackedWorkSourceProgress.edition get() = Edition(source, url)
    private val BackupLocalTrackingExclusion.edition get() = Edition(source, url)

    private fun BackupLocalTrackedWorkSource.content() = copy(createdAt = 0, updatedAt = 0, hasSource = source > 0 || hasSource)

    private fun BackupLocalTrackedWorkSourceProgress.content() = copy(
        chapterNumber = chapterNumber.takeIf { hasChapterNumber } ?: 0.0,
        progressAt = 0,
        inheritedFromSource = inheritedFromSource.takeIf { hasInheritedFrom } ?: 0,
        inheritedFromUrl = inheritedFromUrl.takeIf { hasInheritedFrom }.orEmpty(),
        updatedAt = 0,
        hasSource = source > 0 || hasSource,
    )

    private fun BackupLocalTrackedWorkSource.verification() = confirmation to confidence

    private fun BackupLocalTrackedWork.name() = title to normalizedTitle

    private fun BackupLocalTrackedWork.score(): Double? = when {
        !hasScore -> null
        scoreScaleVersion == 0 -> score.takeIf { it > 0 }?.times(10)
        else -> score
    }

    private fun BackupLocalTrackedWork.dates() = Dates(startDate.takeIf { hasStartDate }, finishDate.takeIf { hasFinishDate })

    private fun BackupLocalTrackedWork.progress() = Progress(
        source = lastChapterSource.takeIf { hasLastChapterSource || it > 0 },
        number = lastChapterNumber.takeIf { hasLastChapterNumber },
        url = lastChapterUrl,
        label = lastChapterLabel,
        at = lastProgressAt,
    )

    private fun BackupLocalTrackedWorkSourceProgress.position() = Progress(
        source = source,
        number = chapterNumber.takeIf { hasChapterNumber },
        url = chapterUrl,
        label = chapterLabel,
        at = progressAt,
    )

    private fun BackupLocalTrackedWork.progressOption(): ProgressOption {
        val position = progress()
        val candidates = sources.filter { it.source == position.source }
        val exact = sourceProgress.filter { it.source == position.source && it.chapterUrl == position.url }.singleOrNull()
        val edition = if (exact == null) candidates.singleOrNull() else candidates.firstOrNull { it.edition == exact.edition }
        return ProgressOption(position, edition?.edition, edition?.title)
    }

    private fun BackupLocalTrackedWork.changedProgressFor(base: BackupLocalTrackedWork, edition: Edition): Boolean =
        progress().source == edition.source && progress().copy(at = 0) != base.progress().copy(at = 0)

    private fun BackupLocalTrackedWork.members(fallback: BackupLocalTrackedWork? = null): Map<Edition, Member> {
        val members = sources.takeIf { hasSources || it.isNotEmpty() } ?: fallback?.sources.orEmpty()
        val history = sourceProgress.takeIf { hasSourceProgress || it.isNotEmpty() } ?: fallback?.sourceProgress.orEmpty()
        val progress = history.associateBy { it.edition }
        return members.associate { it.edition to Member(it, progress[it.edition]) }
    }

    private fun BackupLocalTrackedWork.withProgress(progress: Progress) = copy(
        lastChapterSource = progress.source ?: 0,
        hasLastChapterSource = progress.source != null,
        lastChapterNumber = progress.number ?: 0.0,
        hasLastChapterNumber = progress.number != null,
        lastChapterUrl = progress.url,
        lastChapterLabel = progress.label,
        lastProgressAt = progress.at,
    )

    private fun BackupLocalTrackedWork.withMembers(
        sources: List<BackupLocalTrackedWorkSource>,
        progress: List<BackupLocalTrackedWorkSourceProgress>,
    ): BackupLocalTrackedWork {
        val editions = sources.mapTo(hashSetOf()) { it.edition }
        val result = copy(sources = sources, sourceProgress = progress.filter { it.edition in editions })
        val aggregate = this.progress()
        val lastSource = aggregate.source ?: return result
        val matching = progress.filter { it.source == lastSource && it.chapterUrl == aggregate.url }
        val removedAggregate = matching.isNotEmpty() && matching.none { it.edition in editions }
        return if (removedAggregate || sources.none { it.source == lastSource }) result.withProgress(Progress()) else result
    }

    private fun BackupLocalTrackedWork.ordered() = copy(
        sources = sources.distinct().sortedBy { it.edition },
        lists = lists.distinct().sortedWith(compareBy({ it.name.lowercase() }, { it.name })),
        sourceProgress = sourceProgress.distinct().sortedBy { it.edition },
    )

    private fun sameWork(a: BackupLocalTrackedWork?, b: BackupLocalTrackedWork?): Boolean =
        a?.content(b) == b?.content()

    private fun BackupLocalTrackedWork.content(fallback: BackupLocalTrackedWork? = null): BackupLocalTrackedWork {
        val members = members(fallback).values
        val lists = lists.takeIf { hasLists || it.isNotEmpty() } ?: fallback?.lists.orEmpty()
        val dates = dates()
        return copy(
            id = "",
            createdAt = 0,
            updatedAt = 0,
            sources = members.mapNotNull { it.source?.content() }.sortedBy { it.edition },
            lists = lists.map { it.copy(createdAt = 0) },
            sourceProgress = members.mapNotNull { it.progress?.content() }.sortedBy { it.edition },
            hasSources = true,
            hasLists = true,
            hasSourceProgress = true,
            score = score() ?: 0.0,
            hasScore = score() != null,
            scoreScaleVersion = 1,
            startDate = dates.start ?: 0,
            finishDate = dates.finish ?: 0,
        ).withProgress(progress().copy(at = 0))
    }

    private fun BackupLocalTrackedWork?.summary(): String {
        if (this == null) return "Do not track this manga"
        return buildList {
            add(statusLabel(status))
            add(progressOption().label())
            score()?.let { add("Score $it / 100") }
            if (hasStartDate || hasFinishDate) add(dates().label())
            if (lists.isNotEmpty()) add(lists.joinToString { it.name })
            add("${sources.size} linked editions")
            sources.asSequence().map { it.title }.distinct().take(2).forEach { add(it) }
        }.joinToString(" · ")
    }

    private fun statusLabel(status: String): String =
        status.lowercase().replace('_', ' ').replaceFirstChar { it.titlecase() }

    private fun dateLabel(value: Long?): String =
        value?.let { Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate().toString() } ?: "not set"

    private fun progressLabel(progress: Progress): String = when {
        progress.number != null -> "Chapter ${progress.number}"
        progress.url.isNotBlank() || progress.label.isNotBlank() -> "Reading progress saved"
        else -> "No reading progress"
    }

    private fun editionProgressLabel(progress: BackupLocalTrackedWorkSourceProgress?): String =
        if (progress == null) "No reading progress" else ProgressOption(progress.position(), null, null).label()

    private fun safeChapterLabel(label: String, number: Double?): String? =
        label.takeIf {
            it.isNotBlank() && '/' !in it && '\\' !in it && "://" !in it &&
                it != "Chapter $number" && it != "Chapter ${number?.toLong()}"
        }
}
