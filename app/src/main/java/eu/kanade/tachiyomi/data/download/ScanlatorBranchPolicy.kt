package eu.kanade.tachiyomi.data.download

import tachiyomi.domain.chapter.model.Chapter

// KMK v0.9.0 -->
/**
 * Downloads for a series published by several scanlators ("branches"): the same chapter number exists once per branch, and
 * "Download unread" used to queue every copy (832 chapters for 114 numbers in one series on the user's tablet).
 */
object ScanlatorBranchPolicy {

    /**
     * A branch as the "From one scanlator" dialog shows it: what is left to download, unread or all, with the lowest and highest
     * recognised chapter number of each, and whether it is the branch the user reads.
     */
    data class Branch(
        val name: String,
        val unreadLeft: Int,
        val allLeft: Int,
        val unreadRange: ClosedFloatingPointRange<Double>? = null,
        val allRange: ClosedFloatingPointRange<Double>? = null,
        val readByUser: Boolean = false,
    ) {
        fun left(unreadOnly: Boolean): Int = if (unreadOnly) unreadLeft else allLeft
        fun range(unreadOnly: Boolean): ClosedFloatingPointRange<Double>? = if (unreadOnly) unreadRange else allRange
    }

    /** The dialog's order: the branch the user reads, then by chapters left (most first), branches with nothing left last. */
    fun ordered(branches: List<Branch>, unreadOnly: Boolean): List<Branch> =
        branches.sortedWith(
            compareByDescending<Branch> { it.readByUser }
                .thenByDescending { it.left(unreadOnly) > 0 }
                .thenByDescending { it.left(unreadOnly) }
                .thenBy { it.name.lowercase() },
        )

    private fun rangeOf(chapters: List<Chapter>): ClosedFloatingPointRange<Double>? {
        val numbers = chapters.map { it.chapterNumber }.filter { it >= 0 }
        return if (numbers.isEmpty()) null else numbers.min()..numbers.max()
    }

    fun branchName(chapter: Chapter): String = chapter.scanlator?.trim().orEmpty()

    fun hasSeveralBranches(chapters: Collection<Chapter>): Boolean = chapters.mapTo(HashSet()) { branchName(it) }.size > 1

    /**
     * The branch the user reads: the one of the chapter read most recently ([readAt] by chapter id), otherwise the one with the
     * most read chapters, otherwise null.
     */
    fun preferredBranch(chapters: Collection<Chapter>, readAt: Map<Long, Long>): String? {
        chapters.filter { (readAt[it.id] ?: 0L) > 0L }.maxByOrNull { readAt[it.id] ?: 0L }?.let { return branchName(it) }
        return chapters.filter { it.read }.groupingBy { branchName(it) }.eachCount().maxByOrNull { it.value }?.key
    }

    /**
     * One copy of each chapter number from [candidates], in their order. A number is skipped when any copy in [all] is read
     * or is in [present] (downloaded or queued). For each remaining number the copy from [preferred] is taken, otherwise the
     * first one. Chapters without a recognised number are kept. With a single branch [candidates] are returned unchanged.
     */
    fun oneCopyPerNumber(candidates: List<Chapter>, all: Collection<Chapter>, present: Set<Long>, preferred: String?): List<Chapter> {
        if (!hasSeveralBranches(all)) return candidates
        val covered = all.filter { it.chapterNumber >= 0 && (it.read || it.id in present) }.mapTo(HashSet()) { it.chapterNumber }
        val byNumber = candidates.filter { it.chapterNumber >= 0 && it.chapterNumber !in covered }.groupBy { it.chapterNumber }
        val chosen = byNumber.values.mapTo(HashSet()) { copies ->
            (copies.firstOrNull { branchName(it) == preferred } ?: copies.first()).id
        }
        return candidates.filter { it.chapterNumber < 0 || it.id in chosen }
    }

    fun hasSeveralBranchNames(available: Set<String>): Boolean = available.distinctBy { it.trim() }.size > 1

    fun onlyShownBranch(available: Set<String>, excluded: Set<String>): String? {
        if (available.none { it in excluded }) return null
        return (available - excluded).map { it.trim() }.distinct().singleOrNull()
    }

    /** Keep raw database keys, including exclusions for scanlators temporarily absent from the source. */
    fun excludeOtherBranches(available: Set<String>, excluded: Set<String>, selected: String): Set<String> =
        (available + excluded).filterTo(mutableSetOf()) { it.trim() != selected }

    /** The branches with what is left to download in each; [present] are downloaded or queued chapter ids. */
    fun branches(all: Collection<Chapter>, present: Set<Long>, preferred: String? = null): List<Branch> =
        all.groupBy { branchName(it) }
            .map { (name, chapters) ->
                val left = chapters.filter { it.id !in present }
                val unread = left.filter { !it.read }
                Branch(
                    name = name,
                    unreadLeft = unread.size,
                    allLeft = left.size,
                    unreadRange = rangeOf(unread),
                    allRange = rangeOf(left),
                    readByUser = name == preferred,
                )
            }
            .sortedBy { it.name.lowercase() }

    /** The chapters of [branch] to download: not downloaded or queued, unread only when [unreadOnly]. */
    fun chaptersOf(branch: String, all: Collection<Chapter>, present: Set<Long>, unreadOnly: Boolean): List<Chapter> =
        all.filter { branchName(it) == branch && it.id !in present && (!unreadOnly || !it.read) }
}
// KMK <--
