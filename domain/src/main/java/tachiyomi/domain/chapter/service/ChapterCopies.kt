package tachiyomi.domain.chapter.service

import tachiyomi.domain.chapter.model.Chapter

/**
 * KMK: the chapters to leave out so each chapter number is listed for one group only. A group's own chapters with the
 * same number all stay, as do chapters without a number, so parts and notices don't go missing.
 *
 * Kept is the group whose chapter was read or started, so reading progress stays visible. Then the preferred group,
 * the one most read so far, and the one with the most chapters.
 */
fun List<Chapter>.copiesFromOtherGroups(preferredGroup: String?): Set<Long> {
    val byGroup = groupBy { it.group }
    val readCounts = byGroup.mapValues { (_, chapters) -> chapters.count { it.read } }
    return filter { it.isRecognizedNumber }
        .groupBy { it.chapterNumber }
        .values
        .flatMapTo(hashSetOf()) { sameNumber ->
            val groups = sameNumber.groupBy { it.group }
            if (groups.size == 1) return@flatMapTo emptyList()
            val kept = groups.entries.minWith(
                compareByDescending<Map.Entry<String, List<Chapter>>> { (_, copies) -> copies.any { it.read } }
                    .thenByDescending { (_, copies) -> copies.any { it.lastPageRead > 0 } }
                    .thenByDescending { (_, copies) -> copies.any { it.bookmark } }
                    .thenByDescending { (group) -> group == preferredGroup?.trim() }
                    .thenByDescending { (group) -> readCounts.getValue(group) }
                    .thenByDescending { (group) -> byGroup.getValue(group).size }
                    .thenBy { (_, copies) -> copies.minOf { it.sourceOrder } },
            )
            (sameNumber - kept.value.toSet()).map { it.id }
        }
}

private val Chapter.group: String
    get() = scanlator.orEmpty().trim()
