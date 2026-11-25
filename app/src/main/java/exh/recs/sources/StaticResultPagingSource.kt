package exh.recs.sources

import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.MetadataMangasPage
import exh.metadata.metadata.RankedSearchMetadata
import exh.recs.batch.RankedSearchResults
import tachiyomi.domain.manga.model.Manga

class StaticResultPagingSource(
    val data: RankedSearchResults,
) : RecommendationPagingSource(Manga.create(), RecommendationSource(data.recAssociatedSourceId ?: RECOMMENDS_SOURCE)) {

    override val name: String get() = data.recSourceName
    override val category: StringResource get() = StringResource(data.recSourceCategoryResId)
    override val associatedSourceId: Long? get() = data.recAssociatedSourceId

    private val rankedEntries by lazy { data.results.entries.toList() }

    override suspend fun requestNextPage(currentPage: Int): MangasPage {
        val offset = (currentPage.toLong() - 1) * PAGE_SIZE
        val chunk = if (offset in 0L until rankedEntries.size.toLong()) {
            val start = offset.toInt()
            rankedEntries.subList(start, start + minOf(PAGE_SIZE, rankedEntries.size - start))
        } else {
            emptyList()
        }
        return MetadataMangasPage(
            mangas = chunk.map { it.key },
            hasNextPage = chunk.isNotEmpty() && offset + chunk.size < rankedEntries.size,
            mangasMetadata = chunk.map { (_, count) -> RankedSearchMetadata().also { it.rank = count } },
        )
    }

    companion object {
        const val PAGE_SIZE = 25
    }
}
