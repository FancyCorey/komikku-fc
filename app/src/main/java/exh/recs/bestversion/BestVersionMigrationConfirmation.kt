package exh.recs.bestversion

import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.toPersistentSet
import mihon.domain.migration.models.MigrationFlag
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceMangaLink

internal data class BestVersionGroupSnapshot(
    val origin: CrossSourceMangaLink?,
    val target: CrossSourceMangaLink?,
    val members: Map<String, Set<CrossSourceMangaLink>>,
    val primaries: Map<String, CrossSourceGroupPrimary?>,
)

class BestVersionMigrationConfirmation internal constructor(
    val target: Manga,
    internal val originDateAdded: Long,
    private val flags: PersistentSet<MigrationFlag>,
    private val originHasNotes: Boolean,
    private val originHasCustomCover: Boolean,
    internal val groups: BestVersionGroupSnapshot? = null,
) {
    internal fun flagsFor(replace: Boolean): PersistentSet<MigrationFlag> =
        MigrationFlag.forOperation(flags, replace).toPersistentSet()

    internal fun matches(candidate: Manga): Boolean =
        target.id == candidate.id && target.source == candidate.source && target.url == candidate.url

    internal val alreadyInLibrary: Boolean get() = target.id > 0L && target.favorite

    internal val targetChanges: List<MigrationFlag>
        get() = MigrationFlag.entries.filter { flag ->
            flag in flags && when (flag) {
                MigrationFlag.REMOVE_DOWNLOAD -> false
                MigrationFlag.CUSTOM_COVER -> originHasCustomCover
                MigrationFlag.NOTES -> originHasNotes
                else -> true
            }
        }
}
