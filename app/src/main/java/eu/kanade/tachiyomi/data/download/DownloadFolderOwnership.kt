package eu.kanade.tachiyomi.data.download

import eu.kanade.tachiyomi.data.preference.DatabaseBackedPreferenceStore
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

/**
 * Device-local claims about existing display-name paths. Claims are retained when display metadata changes.
 * A path with multiple claimants is deliberately unavailable to all of them.
 */
internal class DownloadFolderOwnership(private val preferences: PreferenceStore) {
    private val preference = preferences.getStringSet(Preference.appStateKey("download_folder_ownership"), emptySet())
    private var loaded: Claims? = null
    private var pending: Claims? = null
    private val cleaningTitles = mutableSetOf<Pair<Long, String>>()

    @Synchronized
    fun snapshot(): Claims? {
        if (pending != null) return null
        loaded?.let { return it }
        if (preferences is DatabaseBackedPreferenceStore && !preferences.isReadable(preference.key())) return null
        return try {
            val entries = preference.get()
            val sources = mutableSetOf<SourceFolder>()
            val titles = mutableSetOf<TitleFolder>()
            for (entry in entries) {
                val fields = entry.split('\t', limit = 5)
                when (fields.first()) {
                    "s" -> {
                        require(fields.size == 3 && fields[2].isNotBlank())
                        sources += SourceFolder(fields[1].toLong(), fields[2])
                    }
                    "m" -> {
                        require(fields.size == 5 && fields[3].isNotBlank() && fields[4].isNotEmpty())
                        titles += TitleFolder(fields[1].toLong(), MangaOwner(fields[2].toLong(), fields[4]), fields[3])
                    }
                    else -> error("Unknown download folder claim")
                }
            }
            Claims(sources, titles).also { loaded = it }
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun recordSources(live: List<SourceFolder>, inferred: List<SourceFolder>): Boolean {
        // A failed commit cannot authorize folder access. Only a new registration can retry it.
        // Retain the unsaved owners even if a source was removed between attempts.
        val claims = pending ?: snapshot() ?: return false
        val previouslySeen = claims.sources.mapTo(mutableSetOf()) { it.source }
        return persist(claims, Claims(claims.sources + inferred.filter { it.source !in previouslySeen } + live, claims.titles))
    }

    @Synchronized
    fun recordTitle(source: Long, name: String, claimants: Set<MangaOwner>): Claims? =
        recordTitles(claimants.map { TitleFolder(source, it, name) })

    @Synchronized
    fun recordTitles(candidates: List<TitleFolder>): Claims? {
        val claims = snapshot() ?: return null
        if (candidates.any { (it.source to it.name.lowercase()) in cleaningTitles }) return null
        // Existing claims describe the physical location. A later catalogue row cannot take it over.
        val unassigned = candidates.filterNot { claims.isTitleClaimed(it.source, it.name) }
        val next = Claims(claims.sources, claims.titles + unassigned)
        return next.takeIf { persist(claims, it) }
    }

    fun <T> cleanUnclaimedTitle(source: Long, name: String, delete: () -> T): T? {
        val key = source to name.lowercase()
        synchronized(this) {
            if (snapshot()?.isTitleClaimed(source, name) != false || !cleaningTitles.add(key)) return null
        }
        return try {
            delete()
        } finally {
            synchronized(this) { cleaningTitles.remove(key) }
        }
    }

    private fun persist(old: Claims, next: Claims): Boolean {
        if (pending == null && old.sources == next.sources && old.titles == next.titles) return true
        val entries = next.sources.mapTo(mutableSetOf()) { "s\t${it.source}\t${it.name}" }
        next.titles.mapTo(entries) { "m\t${it.source}\t${it.manga.id}\t${it.name}\t${it.manga.url}" }
        val saved = runCatching { preference.commit(entries) }.getOrDefault(false)
        if (saved) loaded = next
        pending = if (saved) null else next
        return saved
    }

    data class SourceFolder(val source: Long, val name: String)
    data class MangaOwner(val id: Long, val url: String)
    data class TitleFolder(val source: Long, val manga: MangaOwner, val name: String)

    class Claims(val sources: Set<SourceFolder>, val titles: Set<TitleFolder>) {
        private val sourceOwners = sources.groupBy({ it.name.lowercase() }, { it.source })
        private val sourceNames = sources.groupBy({ it.source }, { it.name })
        private val titleOwners = titles.groupBy({ it.source to it.name.lowercase() }, { it.manga })
        private val titleNames = titles.groupBy { it.source to it.manga.id }
        private val titleNamesByUrl = titles.groupBy { it.source to it.manga.url }

        fun titleOwners(source: Long, name: String): Set<MangaOwner> = titleOwners[source to name.lowercase()].orEmpty().toSet()

        fun sourceNames(source: Long, current: String): List<String> =
            (listOf(current) + sourceNames[source].orEmpty()).distinct().filter { name ->
                sourceClaimants(name).all { it == source }
            }

        fun sharedSourceNames(source: Long): List<String> =
            sourceNames[source].orEmpty().distinct().filter { sourceClaimants(it).size > 1 }

        fun sourceClaimants(name: String): Set<Long> = sourceOwners[name.lowercase()].orEmpty().toSet()

        fun titleNames(
            source: Long,
            manga: Long,
            current: String,
            mangaUrl: String? = null,
            probeUnassigned: Boolean = false,
        ): List<String> {
            val prior = if (mangaUrl == null) titleNames[source to manga] else titleNamesByUrl[source to mangaUrl]
            return (listOf(current) + prior.orEmpty().map { it.name }).distinct().filter { name ->
                val owners = titleOwners(source, name)
                if (owners.isEmpty()) {
                    probeUnassigned
                } else {
                    owners.map { it.url }.distinct().size == 1 && owners.any {
                        if (mangaUrl == null) it.id == manga else it.url == mangaUrl
                    }
                }
            }
        }

        fun isTitleClaimed(source: Long, name: String): Boolean = titleOwners.containsKey(source to name.lowercase())
    }
}
