package eu.kanade.tachiyomi.data.sync.optional

import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackedWork
import eu.kanade.tachiyomi.data.backup.models.BackupLocalTrackingExclusion
import okio.ByteString.Companion.encodeUtf8
import java.net.URI

private val privatePart = Regex(
    """(?i)(?:^|/)(?:auth|tokens?|sessions?|accounts?|users?|login|private|api[_-]?key|signed)(?:/|$)|[?#\\]|%(?:00|25|3f|23|5c|2f)|[;=]""",
)

internal fun portableAddress(address: String): Boolean {
    if (address.isBlank() || privatePart.containsMatchIn(address)) return false
    val uri = runCatching { URI(address) }.getOrNull() ?: return false
    if (uri.isAbsolute || uri.rawAuthority != null || address.startsWith("//")) return false
    val path = uri.path ?: return false
    return !privatePart.containsMatchIn(path) && path.none { it.isISOControl() } &&
        path.split('/').none { it == "." || it == ".." }
}

// Keep a mixed group intact locally if any edition uses a file or non-portable address.
private fun BackupLocalTrackedWork.portable(): Boolean =
    sources.isNotEmpty() && sources.all { it.source > 0 && portableAddress(it.url) } &&
        (!hasLastChapterSource || lastChapterSource > 0) &&
        (lastChapterUrl.isEmpty() || portableAddress(lastChapterUrl)) &&
        sourceProgress.all {
            it.source > 0 && portableAddress(it.url) && portableAddress(it.chapterUrl) &&
                (if (it.hasInheritedFrom) it.inheritedFromSource > 0 && portableAddress(it.inheritedFromUrl) else it.inheritedFromUrl.isEmpty())
        }

private fun BackupLocalTrackingExclusion.portable() = source > 0 && portableAddress(url)

internal fun TrackingSnapshot.portableOnly() = copy(
    works = works.filter { it.portable() },
    exclusions = exclusions.filter { it.portable() },
)

// If a previously portable work acquired a private URL, keep the accepted remote
// record untouched. It must not appear as an untrack or overwrite the local version.
internal class LocalOnly(original: TrackingSnapshot) {
    private val hidden = original.works.filterNot { it.portable() }
    private val ids = hidden.mapTo(hashSetOf()) { it.id }
    private val keys = hidden.flatMap { it.sources }.mapTo(hashSetOf()) { it.source to it.url }

    private fun retained(work: BackupLocalTrackedWork) =
        work.id in ids || work.sources.any { (it.source to it.url) in keys }

    fun visible(value: TrackingSnapshot) = value.copy(
        works = value.works.filterNot(::retained),
        removed = value.removed.filterNot { it in ids },
        exclusions = value.exclusions.filterNot { (it.source to it.url) in keys },
    )

    fun preserve(value: TrackingSnapshot, remote: TrackingSnapshot?): TrackingSnapshot {
        if (remote == null || hidden.isEmpty()) return value
        return value.copy(
            works = (value.works + remote.works.filter(::retained)).sortedBy { it.id },
            removed = (value.removed + remote.removed.filter { it in ids }).sorted(),
            exclusions = value.exclusions + remote.exclusions.filter { (it.source to it.url) in keys },
        )
    }
}

internal fun TrackingSnapshot.withLocalOnly(original: TrackingSnapshot): TrackingSnapshot {
    val retained = original.works.filterNot { it.portable() }
    val reserved = retained.mapTo(hashSetOf()) { it.id }
    require(works.none { it.id in reserved } && removed.none { it in reserved })
    return copy(
        works = works + retained,
        exclusions = exclusions + original.exclusions.filterNot { it.portable() },
    )
}

internal fun String.revision() = encodeUtf8().sha256().hex()

// A copied or rolled-back file is not a common ancestor just because its lineage still matches.
internal fun TrackingWire.descendsFrom(rawBase: String, incoming: String): Boolean =
    rawBase == incoming || rawBase.revision() in ancestors

internal fun TrackingSnapshot.previewAgainst(current: TrackingSnapshot): List<String> {
    val before = current.works.associateBy { it.id }
    val after = works.associateBy { it.id }
    fun BackupLocalTrackedWork.label() = buildString {
        append(title)
        append(" · ")
        append(status.replace('_', ' ').lowercase())
        if (hasLastChapterNumber) append(" · Ch. $lastChapterNumber")
        if (sources.size > 1) append(" · " + sources.joinToString { it.title })
    }
    return buildList {
        for (work in current.works) if (work.id !in after) add("− " + work.label())
        for (work in works) {
            val prior = before[work.id]
            if (prior == null) {
                add("+ " + work.label())
            } else if (prior != work) {
                add(prior.label() + " → " + work.label())
            }
        }
    }
}
