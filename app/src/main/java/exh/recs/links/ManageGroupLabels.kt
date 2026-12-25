package exh.recs.links

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import eu.kanade.tachiyomi.R
import exh.util.EvaluationModeFormatter
import exh.util.rememberEvaluationModeEnabled
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.pluralStringResource

internal data class ManagedEdition(
    val key: CrossSourceRecordKey,
    val title: String?,
    val sourceName: String?,
)

internal fun LinkGroupMember.managedEdition() = ManagedEdition(
    key = CrossSourceRecordKey(link.source, link.url),
    title = listOfNotNull(manga?.title, link.title).firstOrNull { it.isDisplayTitle(link.url) },
    sourceName = sourceName.displaySourceName(link.source),
)

internal fun LinkGroupCandidate.managedEdition() = ManagedEdition(
    key = CrossSourceRecordKey(manga.source, manga.url),
    title = manga.title.takeIf { it.isDisplayTitle(manga.url) },
    sourceName = sourceName.displaySourceName(manga.source),
)

internal fun String.displaySourceName(sourceId: Long): String? =
    trim().takeUnless { it.isEmpty() || it == sourceId.toString() }

internal fun String.isDisplayTitle(url: String): Boolean = isNotBlank() && trim() != url.trim()

internal fun String.collisionKey() = trim().catalogueCaseFold()

internal fun managedEditionNumbers(editions: List<ManagedEdition>): Map<CrossSourceRecordKey, Int> = editions
    .distinctBy { it.key }
    .groupBy { it.title?.collisionKey() to it.sourceName?.collisionKey() }
    .values
    .filter { it.size > 1 }
    .flatMap { duplicates ->
        duplicates.sortedWith(compareBy({ it.key.source }, { it.key.url }))
            .mapIndexed { index, edition -> edition.key to (index + 1) }
    }
    .toMap()

// KMK: Same-site duplicates usually come from a site changing its addresses, so name the differing address part.
internal fun String.addressHint(): String {
    val path = substringBefore('?').substringBefore('#').trim().trimEnd('/')
    val tail = path.substringAfterLast('/').ifBlank { path }
    return if (tail.length > ADDRESS_HINT_LENGTH) tail.take(ADDRESS_HINT_LENGTH - 1) + "…" else tail
}

internal fun managedEditionAddresses(editions: List<ManagedEdition>): Map<CrossSourceRecordKey, String> = editions
    .distinctBy { it.key }
    .groupBy { it.title?.collisionKey() to it.sourceName?.collisionKey() }
    .values
    .filter { it.size > 1 }
    .flatMap { duplicates ->
        val hints = duplicates.map { it.key to it.key.url.addressHint() }
        val distinct = hints.map { it.second.catalogueCaseFold() }.toSet()
        if (hints.any { it.second.isBlank() } || distinct.size < hints.size) emptyList() else hints
    }
    .toMap()

private const val ADDRESS_HINT_LENGTH = 28

@Composable
internal fun managedEditionLabels(
    editions: List<ManagedEdition>,
    repeatedTitle: String? = null,
): Map<CrossSourceRecordKey, String> {
    val masked = rememberEvaluationModeEnabled()
    val displayed = remember(editions, masked) {
        if (masked) editions.map { it.copy(sourceName = EvaluationModeFormatter.sourceLabel(it.key.source)) } else editions
    }
    val numbers = remember(displayed) { managedEditionNumbers(displayed) }
    // Masked evaluation mode hides source identity, which an address would reveal.
    val addresses = remember(displayed, masked) { if (masked) emptyMap() else managedEditionAddresses(displayed) }
    return displayed.distinctBy { it.key }.associate { edition ->
        edition.key to managedEditionLabel(edition, numbers[edition.key], repeatedTitle, addresses[edition.key])
    }
}

@Composable
internal fun managedEditionLabel(
    edition: ManagedEdition,
    number: Int?,
    repeatedTitle: String?,
    address: String? = null,
): String {
    val title = edition.title ?: stringResource(R.string.manage_group_unnamed_version)
    val source = edition.sourceName
    val ordinal = address?.let { stringResource(R.string.manage_group_version_address, it) }
        ?: number?.let { stringResource(R.string.manage_group_version_number, it) }
    val detail = if (source != null && ordinal != null) {
        stringResource(R.string.manage_group_label_detail, source, ordinal)
    } else {
        source ?: ordinal
    }
    return when {
        detail == null -> title
        title.equals(repeatedTitle, ignoreCase = true) -> detail
        else -> stringResource(R.string.manage_group_label_detail, title, detail)
    }
}

@Composable
internal fun managedGroupMemberLabel(member: LinkGroupMember, group: LinkGroup, repeatedTitle: String? = null): String {
    val edition = member.managedEdition()
    val editions = (group.members.map { it.managedEdition() } + edition).distinctBy { it.key }
    return managedEditionLabels(editions, repeatedTitle).getValue(edition.key)
}

@Composable
internal fun managedPrimaryCue(group: LinkGroup): String? = group.primary?.let {
    managedGroupMemberLabel(it, group, repeatedTitle = group.displayTitle())
}

@Composable
internal fun managedGroupSubtitle(group: LinkGroup): String {
    val size = group.links.distinctBy { it.source }.size
    val count = pluralStringResource(KMR.plurals.link_group_management_source_count, size, size)
    val cue = managedPrimaryCue(group) ?: return count
    return stringResource(R.string.kmk_manage_count_and_primary, count, cue)
}

internal data class ManagedGroupCaption(
    val title: String?,
    val primarySource: String? = null,
    val includes: String? = null,
    val number: Int? = null,
)

private fun LinkGroup.displayTitle(): String? = primary?.managedEdition()?.title?.takeUnless { it == groupId }
    ?: links.firstNotNullOfOrNull { link -> link.title.takeIf { it.isDisplayTitle(link.url) } }
        ?.takeUnless { it == groupId }

internal fun managedGroupCaption(
    group: LinkGroup,
    allGroups: List<LinkGroup>,
    sourceLabel: (ManagedEdition) -> String? = { it.sourceName },
): ManagedGroupCaption {
    val title = group.displayTitle()
    val peers = allGroups.filter { it.groupId != group.groupId && it.displayTitle()?.collisionKey() == title?.collisionKey() }
    if (peers.isEmpty()) return ManagedGroupCaption(title)

    val source = group.primary?.managedEdition()?.let(sourceLabel)
    if (source != null && peers.none { it.primary?.managedEdition()?.let(sourceLabel)?.collisionKey() == source.collisionKey() }) {
        return ManagedGroupCaption(title, primarySource = source)
    }

    val peerTitles = peers.flatMap { peer ->
        peer.links.mapNotNull { link -> link.title.takeIf { it.isDisplayTitle(link.url) } } +
            peer.members.mapNotNull { it.managedEdition().title }
    }.mapTo(mutableSetOf()) { it.collisionKey() }
    val includes = group.members.asSequence()
        .filter { it.link != group.primary?.link }
        .mapNotNull { it.managedEdition().title }
        .filter { it.collisionKey() != title?.collisionKey() && it.collisionKey() !in peerTitles }
        .sortedBy { it.collisionKey() }
        .firstOrNull()
    if (includes != null) return ManagedGroupCaption(title, includes = includes)

    // Rank against the complete catalogue so filtering and destination exclusion preserve the cue.
    val number = (allGroups.map { it.groupId } + group.groupId).distinct().sorted().indexOf(group.groupId) + 1
    return ManagedGroupCaption(title, number = number)
}

@Composable
private fun rememberManagedGroupCaption(group: LinkGroup, allGroups: List<LinkGroup>): ManagedGroupCaption {
    val masked = rememberEvaluationModeEnabled()
    return remember(group, allGroups, masked) {
        managedGroupCaption(group, allGroups) { edition ->
            if (masked) EvaluationModeFormatter.sourceLabel(edition.key.source) else edition.sourceName
        }
    }
}

@Composable
internal fun managedGroupLabel(group: LinkGroup, allGroups: List<LinkGroup>): String =
    managedGroupLabel(rememberManagedGroupCaption(group, allGroups))

@Composable
internal fun managedGroupLabel(caption: ManagedGroupCaption): String {
    val title = caption.title ?: stringResource(R.string.manage_group_unnamed_group)
    val detail = when {
        caption.primarySource != null -> stringResource(R.string.manage_group_primary_source, caption.primarySource)
        caption.includes != null -> stringResource(R.string.manage_group_includes, caption.includes)
        caption.number != null -> stringResource(R.string.manage_group_number, caption.number)
        else -> return title
    }
    return stringResource(R.string.manage_group_label_detail, title, detail)
}

@Composable
internal fun managedGroupReference(group: LinkGroup, allGroups: List<LinkGroup>): String {
    val caption = rememberManagedGroupCaption(group, allGroups)
    return managedGroupReference(caption, managedPrimaryCue(group))
}

@Composable
internal fun managedGroupReference(caption: ManagedGroupCaption, primaryCue: String?): String {
    val label = managedGroupLabel(caption)
    val cue = primaryCue ?: return label
    if (caption.primarySource == cue) return label
    return if (caption.title == cue) {
        managedGroupLabel(caption.copy(title = stringResource(R.string.manage_group_primary_reference, cue)))
    } else {
        stringResource(R.string.kmk_manage_count_and_primary, label, cue)
    }
}

internal fun managedConflictEditions(
    conflicts: List<LinkGroupConflict>,
    groups: List<LinkGroup>,
    sourceNames: Map<Long, String>,
): List<ManagedEdition> {
    val members = groups.flatMap { it.members }.map { it.managedEdition() }.associateBy { it.key }
    return conflicts.flatMap {
        listOf(it.pair.left to it.firstTitle, it.pair.right to it.secondTitle)
    }.map { (key, title) ->
        val edition = members[key] ?: ManagedEdition(key, title.takeIf { it.isDisplayTitle(key.url) }, sourceName = null)
        edition.copy(sourceName = edition.sourceName ?: sourceNames[key.source])
    }
}

@Composable
internal fun managedGroupConflictDescription(
    conflict: LinkGroupConflict,
    conflicts: List<LinkGroupConflict>,
    allGroups: List<LinkGroup>,
    sourceNames: Map<Long, String>,
): String {
    val editions = remember(conflicts, allGroups, sourceNames) {
        managedConflictEditions(conflicts, allGroups, sourceNames)
    }
    val labels = managedEditionLabels(editions)
    val unknown = stringResource(R.string.manage_group_unnamed_version)
    return stringResource(
        R.string.manage_group_conflict_pair,
        labels[conflict.pair.left] ?: unknown,
        labels[conflict.pair.right] ?: unknown,
    )
}
