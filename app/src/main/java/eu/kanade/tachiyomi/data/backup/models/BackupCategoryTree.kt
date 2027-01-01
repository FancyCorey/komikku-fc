package eu.kanade.tachiyomi.data.backup.models

import eu.kanade.tachiyomi.data.sync.service.snapshotRow
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.subCategoriesOf

// KMK: categories are matched between a backup and a device by name. Two main categories can each have a
// sub-category with the same name, so a sub-category is matched by its main category and its name.

private const val SEPARATOR = "\u001F"

private fun keyOf(parent: String?, name: String) = if (parent.isNullOrEmpty()) name else parent + SEPARATOR + name

/** The name of a main category, or the main category's name and the name of a sub-category. */
internal val BackupCategory.key: String get() = keyOf(parent, name)

internal fun BackupCategory.copy(order: Long = this.order, id: Long = this.id, key: String = this.key) = BackupCategory(
    name = key.substringAfter(SEPARATOR),
    order = order,
    id = id,
    flags = flags,
    hidden = hidden,
    parent = key.substringBefore(SEPARATOR, ""),
)

/**
 * The saved category for each one in a backup. When a backup doesn't say where a category belongs, because it comes
 * from an older version or another app, or when it was a main category then, the one it is now is used, so restoring
 * never undoes an arrangement.
 *
 * @param isSync the backup was merged with this device, so a category that is in neither place it would be expected
 * in was moved.
 */
internal fun matchCategories(
    backup: List<BackupCategory>,
    saved: List<Category>,
    isSync: Boolean = false,
): Map<BackupCategory, Category> {
    val byId = saved.associateBy { it.id }
    val byKey = saved.filterNot { it.isSystemCategory }.associateBy { keyOf(byId[it.parentId]?.name, it.name) }
    val exact = backup.mapNotNull { category -> byKey[category.key]?.let { category to it } }.toMap()
    val taken = exact.values.mapTo(hashSetOf()) { it.id }
    val free = byKey.values.filterNot { it.id in taken }.groupBy { it.name }
    val unmatched = backup.filterNot { it in exact }
    val demand = unmatched.groupingBy { it.name }.eachCount()
    return exact + unmatched.mapNotNull { category ->
        // A single flat entry cannot tell us which of two different paths it belongs to.
        // Keep it intact and create both paths instead of reparenting the same row twice.
        if (demand[category.name] != 1) return@mapNotNull null
        val candidates = free[category.name].orEmpty()
        val match = when {
            isSync && category.parent != null -> candidates.singleOrNull()
            category.parent.isNullOrEmpty() -> candidates.singleOrNull()
            // A main category from before it was put in this one
            else -> candidates.find { it.parentId == null && saved.subCategoriesOf(it.id).isEmpty() }
        }
        match?.let { category to it }
    }
}

/** The category in [to] for each one in [from]: at the same place, or else the only one with that name. */
internal fun matchBackupCategories(from: List<BackupCategory>, to: List<BackupCategory>): Map<BackupCategory, BackupCategory> {
    val byKey = to.associateBy { it.key }
    val taken = from.mapNotNullTo(hashSetOf()) { category -> category.key.takeIf { it in byKey } }
    val free = to.filterNot { it.key in taken }.groupBy { it.name }
    val demand = from.filterNot { it.key in byKey }.groupingBy { it.name }.eachCount()
    return from.mapNotNull { category ->
        val match = byKey[category.key] ?: free[category.name]?.singleOrNull()?.takeIf { demand[category.name] == 1 }
        match?.let { category to it }
    }.toMap()
}

/** The same two or three snapshots, agreeing on where each category belongs. */
internal class AlignedCategories(val base: Backup?, val local: Backup, val remote: Backup)

/**
 * Moving a category into or out of a main category on one device moves it on the others, instead of leaving a second
 * one behind. A device on an older version doesn't know about sub-categories, so what it sends is read with the
 * arrangement on this device.
 */
internal fun alignCategories(base: Backup?, local: Backup, remote: Backup): AlignedCategories {
    val knownBase = base?.withKeys { it.key }
    val knownLocal = local.withKeys { it.key }
    val knownRemote = remote.withPlaces(knownLocal, knownBase)

    val moves = findMoves(knownBase?.keys(), knownLocal.keys(), knownRemote.keys())
    fun moved(key: String) = moves[key] ?: key

    // Two devices can each move one, leaving three levels. The lowest one becomes a main category.
    val merged = (knownLocal.keys() + knownRemote.keys()).mapTo(hashSetOf(), ::moved)
    fun settled(key: String): String {
        val place = moved(key)
        val main = place.substringBefore(SEPARATOR, "")
        return if (main.isNotEmpty() && main !in merged) place.substringAfter(SEPARATOR) else place
    }

    return AlignedCategories(
        knownBase?.withKeys { settled(it.key) },
        knownLocal.withKeys { settled(it.key) },
        knownRemote.withKeys { settled(it.key) },
    )
}

private fun Backup.keys() = backupCategories.mapTo(linkedSetOf()) { it.key }

private fun Backup.withKeys(key: (BackupCategory) -> String) =
    copy(backupCategories = backupCategories.map { it.copy(key = key(it)) })

private fun findMoves(base: Set<String>?, local: Set<String>, remote: Set<String>): Map<String, String> {
    fun String.name() = substringAfter(SEPARATOR)
    val moves = mutableMapOf<String, String>()
    for (name in (local + remote).mapTo(linkedSetOf()) { it.name() }) {
        fun Set<String>.named() = filterTo(linkedSetOf()) { it.name() == name }
        val here = local.named()
        val there = remote.named()
        if (base == null) {
            // Nothing says which side moved it. Keep it in a main category rather than taking it out.
            val a = here.singleOrNull() ?: continue
            val b = there.singleOrNull() ?: continue
            if (a != b) if (SEPARATOR in b) moves[a] = b else moves[b] = a
            continue
        }
        val before = base.named()
        fun Set<String>.target(): Pair<String, String>? {
            val from = (before - this).singleOrNull() ?: return null
            val to = (this - before).singleOrNull() ?: return null
            return from to to
        }
        val localMove = here.target()
        // If both devices moved it, the shared one wins, as for app settings
        val remoteMove = there.target()
        if (localMove != null) moves[localMove.first] = localMove.second
        if (remoteMove != null) {
            moves[remoteMove.first] = remoteMove.second
            if (localMove?.first == remoteMove.first && localMove.second != remoteMove.second) {
                moves[localMove.second] = remoteMove.second
            }
        }
    }
    return moves
}

/** Fills in where categories from an older version belong. */
private fun Backup.withPlaces(local: Backup, base: Backup?): Backup {
    if (backupCategories.none { it.parent == null }) return withKeys { it.key }
    fun places(name: String) = local.keys().filter { it.substringAfter(SEPARATOR) == name }
        .ifEmpty { base?.keys().orEmpty().filter { it.substringAfter(SEPARATOR) == name } }

    val claimed = backupCategories.filter { it.parent != null }.mapTo(hashSetOf()) { it.key }
    val orders = backupCategories.mapTo(hashSetOf()) { it.order }
    val ids = backupCategories.mapTo(hashSetOf()) { it.id }
    val added = mutableListOf<BackupCategory>()
    // An older version merges categories with the same name into one
    val split = mutableMapOf<Long, Map<String, Long>>()
    val placed = backupCategories.map { category ->
        if (category.parent != null) return@map category.copy()
        val places = places(category.name).filterNot { it in claimed }
        claimed += places
        if (places.size > 1) {
            split[category.order] = places.mapIndexed { index, key ->
                val order = if (index == 0) category.order else generateSequence(0L) { it + 1 }.first(orders::add)
                if (index > 0) {
                    val id = generateSequence(1L) { it + 1 }.first(ids::add)
                    added += category.copy(order = order, id = id, key = key)
                }
                key to order
            }.toMap()
        }
        category.copy(key = places.firstOrNull() ?: category.name)
    }
    if (split.isEmpty()) return copy(backupCategories = placed)

    fun Backup.memberships(): Map<Pair<Long, String>, Set<String>> {
        val keys = backupCategories.associate { it.order to it.key }
        return backupManga.associate { row -> (row.source to row.url) to row.categories.mapNotNullTo(hashSetOf()) { keys[it] } }
    }
    val here = local.memberships()
    val before = base?.memberships().orEmpty()
    return copy(
        backupCategories = placed + added,
        backupManga = backupManga.map { row ->
            if (row.categories.none { it in split }) return@map row
            val id = row.source to row.url
            val categories = row.categories.flatMap { order ->
                val places = split[order] ?: return@flatMap listOf(order)
                val known = here[id].orEmpty() + before[id].orEmpty()
                places.filterKeys { it in known }.values.ifEmpty { listOf(places.values.first()) }
            }
            row.snapshotRow().apply { this.categories = categories }
        },
    )
}
