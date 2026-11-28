package eu.kanade.tachiyomi.data.download

import com.hippo.unifile.UniFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.metadata.comicinfo.COMIC_INFO_FILE
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.chapter.model.Chapter as DbChapter

/** Durable read-only hints. A hint is usable only with the same physical stamp and ownership claims. */
internal class VerifiedLegacyDownloads(preferences: PreferenceStore) {
    private val preference = preferences.getStringSet(Preference.appStateKey("verified_legacy_downloads_v1"), emptySet())
    private val proofs by lazy {
        val rows = try {
            preference.get()
        } catch (_: Exception) {
            emptySet()
        }
        rows.mapNotNull { row ->
            runCatching { Json.decodeFromString<Proof>(row) }.getOrNull()?.takeIf { proof ->
                listOf(proof.location.sourceFolder, proof.location.titleFolder, proof.location.fileName).all(::isFolderEntry)
            }
        }.groupBy { it.key }.mapNotNull { (_, matches) -> matches.singleOrNull() }
            .associateByTo(mutableMapOf()) { it.key }
    }
    private var generation = 0L
    private val _changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val changes = _changes.asSharedFlow()

    fun notifyChange() {
        _changes.tryEmit(Unit)
    }

    @Serializable
    data class Key(val source: Long, val manga: Long, val chapterUrl: String)

    @Serializable
    data class Chapter(val mangaUrl: String, val mangaTitle: String, val name: String, val scanlator: String?)

    @Serializable
    data class Location(val sourceFolder: String, val titleFolder: String, val fileName: String, val sourceClaimants: Set<Long>)

    @Serializable
    private data class Stamp(val address: String, val modifiedAt: Long, val size: Long)

    @Serializable
    private data class Proof(val key: Key, val chapter: Chapter, val location: Location, val stamp: Stamp)

    private fun isFolderEntry(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name

    @Synchronized
    fun generation(): Long = generation

    @Synchronized
    fun cancelProbes() {
        generation++
    }

    /** A title change must durably revoke only the hints it can make ambiguous. */
    @Synchronized
    fun invalidateTitles(source: Long, oldName: String, newName: String): Boolean {
        generation++
        val next = proofs.filterValues { proof ->
            val location = proof.location
            source !in location.sourceClaimants ||
                (!location.titleFolder.equals(oldName, ignoreCase = true) && !location.titleFolder.equals(newName, ignoreCase = true))
        }
        if (next.size == proofs.size) return true
        if (!persist(next.values)) return false
        proofs.clear()
        proofs.putAll(next)
        _changes.tryEmit(Unit)
        return true
    }

    private fun persist(entries: Collection<Proof>): Boolean = try {
        preference.commit(entries.mapTo(mutableSetOf()) { Json.encodeToString(it) })
    } catch (_: Exception) {
        false
    }

    fun remember(key: Key, chapter: Chapter, location: Location, file: UniFile, generation: Long) {
        val stamp = stamp(file) ?: return
        synchronized(this) {
            if (generation != this.generation) return
            val proof = Proof(key, chapter, location, stamp)
            if (proofs[key] != proof) {
                proofs[key] = proof
                persist(proofs.values)
                _changes.tryEmit(Unit)
            }
        }
    }

    @Synchronized
    fun discoveryBatch(source: Long, manga: Long): DiscoveryBatch = DiscoveryBatch(source, manga, generation)

    inner class DiscoveryBatch internal constructor(source: Long, manga: Long, private val probeGeneration: Long) {
        private val before = proofs.filterKeys { it.source == source && it.manga == manga }
        private val staged = mutableMapOf<Key, Proof>()

        fun contains(key: Key): Boolean = key in staged

        fun stage(key: Key, chapter: Chapter, location: Location, file: UniFile) {
            val stamp = stamp(file) ?: return
            staged.putIfAbsent(key, Proof(key, chapter, location, stamp))
        }

        fun publish() {
            if (staged.isEmpty()) return
            synchronized(this@VerifiedLegacyDownloads) {
                if (probeGeneration != generation) return
                var changed = false
                for ((key, proof) in staged) {
                    val current = proofs[key]
                    // A Reader may have verified this chapter since discovery began.
                    if (current != null && current !== before[key]) continue
                    if (current != proof) {
                        proofs[key] = proof
                        changed = true
                    }
                }
                if (changed) {
                    persist(proofs.values)
                    _changes.tryEmit(Unit)
                }
            }
        }
    }

    @Synchronized
    fun forget(key: Key, generation: Long) {
        if (generation == this.generation && proofs.remove(key) != null) {
            persist(proofs.values)
            _changes.tryEmit(Unit)
        }
    }

    fun available(
        key: Key,
        name: String,
        scanlator: String?,
        mangaUrl: String?,
        root: () -> UniFile?,
        ownsLocation: (Key, Chapter, Location) -> Boolean,
    ): Boolean {
        val proof = synchronized(this) { proofs[key] } ?: return false
        return proof.chapter.name == name && proof.chapter.scanlator == scanlator &&
            (mangaUrl == null || mangaUrl == proof.chapter.mangaUrl) &&
            ownsLocation(key, proof.chapter, proof.location) && stillPresent(key, proof, root)
    }

    /** Inspect only verified entries for the requested chapters, without pruning or publishing proofs. */
    suspend fun availableChapterIds(
        manga: Manga,
        chapters: List<DbChapter>,
        ownsLocation: (Key, Chapter, Location) -> Boolean,
        findFiles: (sourceFolder: String, titleFolder: String, names: Set<String>) -> Map<String, UniFile>,
    ): Set<Long> {
        val coroutine = currentCoroutineContext()
        val candidates = synchronized(this) {
            chapters.mapNotNull { chapter ->
                coroutine.ensureActive()
                val proof = proofs[Key(manga.source, manga.id, chapter.url)] ?: return@mapNotNull null
                if (proof.chapter.mangaUrl != manga.url || proof.chapter.name != chapter.name ||
                    proof.chapter.scanlator != chapter.scanlator
                ) {
                    return@mapNotNull null
                }
                chapter.id to proof
            }
        }
        val byFolder = candidates.groupBy { (_, proof) -> proof.location.sourceFolder to proof.location.titleFolder }
        return buildSet {
            for ((folders, entries) in byFolder) {
                coroutine.ensureActive()
                val (sourceFolder, titleFolder) = folders
                val ownership = mutableMapOf<Set<Long>, Boolean>()
                val eligible = entries.filter { (_, proof) ->
                    ownership.getOrPut(proof.location.sourceClaimants) {
                        ownsLocation(proof.key, proof.chapter, proof.location)
                    }
                }
                if (eligible.isEmpty()) continue
                val files = findFiles(sourceFolder, titleFolder, eligible.mapTo(mutableSetOf()) { it.second.location.fileName })
                for ((id, proof) in eligible) {
                    coroutine.ensureActive()
                    val file = files[proof.location.fileName] ?: continue
                    if (stamp(file) == proof.stamp && ownsLocation(proof.key, proof.chapter, proof.location) &&
                        synchronized(this@VerifiedLegacyDownloads) { proofs[proof.key] === proof }
                    ) {
                        add(id)
                    }
                }
            }
        }
    }

    fun count(
        source: Long?,
        manga: Long?,
        mangaUrl: String?,
        root: () -> UniFile?,
        ownsLocation: (Key, Chapter, Location) -> Boolean,
        alsoOwned: (Key, Chapter) -> Boolean,
    ): Int = synchronized(this) { proofs.toList() }.count { (key, proof) ->
        (source == null || key.source == source) &&
            (manga == null || key.manga == manga) &&
            (mangaUrl == null || proof.chapter.mangaUrl == mangaUrl) &&
            ownsLocation(key, proof.chapter, proof.location) && stillPresent(key, proof, root) &&
            !alsoOwned(key, proof.chapter)
    }

    private fun stillPresent(key: Key, proof: Proof, root: () -> UniFile?): Boolean {
        val file = try {
            root()?.findFile(proof.location.sourceFolder)?.findFile(proof.location.titleFolder)?.findFile(proof.location.fileName)
        } catch (_: Exception) {
            null
        }
        val present = file != null && stamp(file) == proof.stamp
        return synchronized(this) {
            if (proofs[key] !== proof) return false
            if (!present) {
                proofs.remove(key)
                _changes.tryEmit(Unit)
            }
            present
        }
    }

    private fun stamp(file: UniFile): Stamp? {
        return try {
            val content = if (file.isDirectory) file.findFile(COMIC_INFO_FILE) else file
            val modifiedAt = content?.lastModified()?.takeIf { it > 0 } ?: return null
            val size = content.length().takeIf { it >= 0 } ?: return null
            Stamp(file.filePath ?: file.uri.toString(), modifiedAt, size)
        } catch (_: Exception) {
            null
        }
    }
}
