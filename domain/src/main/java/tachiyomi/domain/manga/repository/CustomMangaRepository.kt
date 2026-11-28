package tachiyomi.domain.manga.repository

import tachiyomi.domain.manga.model.CustomMangaInfo

interface CustomMangaRepository {

    fun get(mangaId: Long): CustomMangaInfo?

    /** Providers with saved title edits expose their current read-only ordering inputs. */
    fun titleOverrides(): Map<Long, String> = emptyMap()

    fun set(mangaInfo: CustomMangaInfo)
}
