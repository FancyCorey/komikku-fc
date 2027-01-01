package eu.kanade.tachiyomi.data.sync.optional

import eu.kanade.domain.sync.SyncPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.UUID

@Serializable
internal data class SavedPick(val source: Long, val url: String, val title: String, val sourceName: String, val row: String)

@Serializable
internal data class SavedPage(val id: String, val savedAt: Long, val picks: List<SavedPick>)

// Immutable captures. A removed id remains retired even if another device has been offline for months.
@Serializable
internal data class SavedShelf(
    val pages: List<SavedPage> = emptyList(),
    val removed: List<String> = emptyList(),
    val version: Int,
) {
    private fun checked(): SavedShelf {
        // Reserve overflow for two devices saving offline. Never evict someone's page to resolve a race.
        require(version == 1 && pages.size <= SavedPages.MAX_PAGES * 2 && removed.size <= 10_000)
        val ids = HashSet<String>()
        for (id in removed) require(ids.add(id) && UUID.fromString(id).toString() == id)
        for (page in pages) {
            require(ids.add(page.id) && UUID.fromString(page.id).toString() == page.id && page.savedAt > 0)
            require(page.picks.size in 1..SavedPages.MAX_PICKS && page.picks.all(SavedPages::valid))
        }
        return this
    }

    fun merge(other: SavedShelf): SavedShelf {
        checked()
        other.checked()
        val retired = (removed + other.removed).toSortedSet()
        val live = mutableMapOf<String, SavedPage>()
        for (page in pages + other.pages) {
            if (page.id in retired) continue
            val prior = live.put(page.id, page)
            require(prior == null || prior == page)
        }
        val order = compareByDescending<SavedPage> { it.savedAt }.thenBy { it.id }
        return SavedShelf(live.values.sortedWith(order), retired.toList(), 1).checked()
    }

    fun encode(): String? = if (pages.isEmpty() && removed.isEmpty()) {
        null
    } else {
        Json.encodeToString(checked()).also { require(it.encodeToByteArray().size <= LIMIT) }
    }

    companion object {
        const val LIMIT = 4_000_000

        fun decode(raw: String?): SavedShelf {
            if (raw == null) return SavedShelf(version = 1)
            require(raw.length <= LIMIT && raw.encodeToByteArray().size <= LIMIT)
            return Json.decodeFromString<SavedShelf>(raw).checked()
        }
    }
}

internal object SavedPages {
    const val MAX_PICKS = 100
    const val MAX_PAGES = 12

    private val revision = MutableStateFlow(0L)
    val changed: StateFlow<Long> = revision

    fun notifyChange() = revision.update { it + 1 }

    fun scope(): String? {
        val prefs = Injekt.get<SyncPreferences>()
        if (!prefs.savedPagesSyncEnabled().get() || !prefs.isSyncEnabled()) return null
        return runCatching { SyncStore.active(prefs).scope }.getOrNull()
    }

    private val forbidden = Regex("""(?i)[:?#\\\s]|%(?:2e|2f|5c|3f|23|00|25)|(?:^|/)\.{1,2}(?:/|$)""")

    fun valid(pick: SavedPick): Boolean {
        fun label(text: String, max: Int) = text.isNotBlank() && text.length <= max && text.none { it.isISOControl() }
        return pick.source > 0L && portableAddress(pick.url) && pick.url.startsWith('/') && !pick.url.startsWith("//") &&
            label(pick.url, 768) && !forbidden.containsMatchIn(pick.url) &&
            label(pick.title, 384) && label(pick.sourceName, 128) && label(pick.row, 128)
    }

    private suspend fun access(expectedScope: String? = null, change: ((SavedShelf) -> SavedShelf)? = null): List<SavedPage> {
        val prefs = Injekt.get<SyncPreferences>()
        val store = SyncStore.active(prefs)
        check(change == null || expectedScope == store.scope)
        return store.db.await(inTransaction = change != null) {
            check(prefs.savedPagesSyncEnabled().get() && store.scope == SyncStore.active(prefs).scope)
            val current = SavedShelf.decode(store.readFrom(this, "pages"))
            if (change != null) store.writeTo(this, "pages", change(current).encode())
            current.pages
        }.also { if (change != null) notifyChange() }
    }

    suspend fun list(): List<SavedPage> = access()

    suspend fun save(picks: List<SavedPick>, expectedScope: String) {
        access(expectedScope) { shelf ->
            check(shelf.pages.size < MAX_PAGES)
            val page = SavedPage(UUID.randomUUID().toString(), System.currentTimeMillis(), picks.toList())
            shelf.merge(SavedShelf(listOf(page), version = 1))
        }
    }

    suspend fun remove(id: String, expectedScope: String) {
        access(expectedScope) { shelf ->
            if (shelf.pages.none { it.id == id }) shelf else shelf.merge(SavedShelf(removed = listOf(id), version = 1))
        }
    }
}
