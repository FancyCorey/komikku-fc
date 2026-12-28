package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import mihon.core.common.extensions.JsonObjectEmptyBytes

internal object DriveChapterMerge {
    fun merge(
        base: List<BackupChapter>,
        local: List<BackupChapter>,
        remote: List<BackupChapter>,
        priorLocal: List<BackupChapter> = emptyList(),
        pendingBookmarks: Set<String> = emptySet(),
    ): List<BackupChapter> {
        val ancestors = base.associateBy { it.url }
        val captured = priorLocal.associateBy { it.url }
        val left = local.associateBy { it.url }
        val right = remote.associateBy { it.url }
        return (left.keys + right.keys).map { url ->
            val a = left[url] ?: right.getValue(url)
            val b = right[url] ?: a
            val localToggle = captured[url]?.let { it.bookmark != a.bookmark || url in pendingBookmarks } == true
            mergeChapter(ancestors[url], a, b, localToggle)
        }
    }

    private fun mergeChapter(
        base: BackupChapter?,
        a: BackupChapter,
        b: BackupChapter,
        localToggle: Boolean,
    ): BackupChapter {
        val metadata = if (a.version >= b.version) a else b
        val read = mergeFlag(base?.read, a.read, b.read)
        // A read -> unread transition starts a new reading pass. Within a pass, opening
        // an earlier page cannot distinguish a deliberate rewind from a quick revisit.
        val page = when {
            a.read != b.read -> if (read == a.read) a.lastPageRead else b.lastPageRead
            base != null && base.read == read -> maxOf(base.lastPageRead, a.lastPageRead, b.lastPageRead)
            else -> maxOf(a.lastPageRead, b.lastPageRead)
        }
        // A local toggle after capture outranks the old baseline, even if a
        // different cloud edit changed the whole snapshot digest before retry.
        val bookmark = if (localToggle) {
            a.bookmark
        } else {
            mergeFlag(base?.bookmark, a.bookmark, b.bookmark)
        }
        val memo = mergeMemo(base, a, b, metadata)

        // Sync skips equal counters. Advance past any replica at the ceiling that
        // needs this state, but keep a replay of an already winning revision stable.
        val ceiling = maxOf(metadata.version, base?.version ?: metadata.version)
        fun needsUpdate(chapter: BackupChapter): Boolean {
            if (chapter.version != ceiling) return false
            return chapter.read != read || chapter.lastPageRead != page ||
                chapter.bookmark != bookmark || !chapter.memo.contentEquals(memo)
        }

        val advance = ceiling < Long.MAX_VALUE && (needsUpdate(a) || needsUpdate(b))
        return BackupChapter(
            url = metadata.url,
            name = metadata.name,
            scanlator = metadata.scanlator,
            read = read,
            bookmark = bookmark,
            lastPageRead = page,
            dateFetch = metadata.dateFetch,
            dateUpload = metadata.dateUpload,
            chapterNumber = metadata.chapterNumber,
            sourceOrder = metadata.sourceOrder,
            lastModifiedAt = maxOf(a.lastModifiedAt, b.lastModifiedAt),
            version = if (advance) ceiling + 1 else ceiling,
            memo = memo.copyOf(),
        )
    }

    // For disagreeing booleans exactly one side changed, unless bootstrapping.
    private fun mergeFlag(base: Boolean?, a: Boolean, b: Boolean): Boolean =
        if (base == true) a && b else a || b

    private fun mergeMemo(
        base: BackupChapter?,
        a: BackupChapter,
        b: BackupChapter,
        metadata: BackupChapter,
    ): ByteArray = when {
        a.memo.contentEquals(b.memo) || b.memo.contentEquals(base?.memo) -> a.memo
        a.memo.contentEquals(base?.memo) -> b.memo
        // Only bootstrap can treat an empty memo as missing. With a base it can be an explicit clear.
        base == null && (a.memo.isEmpty() || a.memo.contentEquals(JsonObjectEmptyBytes)) -> b.memo
        base == null && (b.memo.isEmpty() || b.memo.contentEquals(JsonObjectEmptyBytes)) -> a.memo
        // The extension owns this data and can fetch it again. Keep it with the metadata it came with.
        else -> metadata.memo
    }
}
