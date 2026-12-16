package exh.recs.links

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import com.aallam.similarity.NormalizedLevenshtein
import exh.util.GroupJournalEntry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

@Serializable
internal data class TrackedGroupCategory(val id: String, val name: String)

@Serializable
internal data class InheritedGroupCategories(val survivor: String, val categoryIds: Set<String>)

@Serializable
internal data class TrackedGroupCategories(
    val categories: List<TrackedGroupCategory> = emptyList(),
    val membership: Map<String, Set<String>> = emptyMap(),
    val inherited: Map<String, InheritedGroupCategories> = emptyMap(),
) {
    val effectiveMembership: Map<String, Set<String>>
        get() = membership.toMutableMap().apply {
            for ((groupId, ids) in inherited.values) put(groupId, get(groupId).orEmpty() + ids)
        }

    fun saveName(name: String, id: String? = null): TrackedGroupCategories {
        val title = name.trim()
        if (title.isEmpty() || categories.any { it.id != id && it.name.equals(title, ignoreCase = true) }) return this
        if (id == null) return copy(categories = categories + TrackedGroupCategory(UUID.randomUUID().toString(), title))
        return copy(categories = categories.map { if (it.id == id) it.copy(name = title) else it })
    }

    fun remove(id: String) = copy(
        categories = categories.filterNot { it.id == id },
        membership = membership.mapValues { (_, ids) -> ids - id }.filterValues { it.isNotEmpty() },
        inherited = inherited.mapValues { (_, entry) -> entry.copy(categoryIds = entry.categoryIds - id) }
            .filterValues { it.categoryIds.isNotEmpty() },
    )

    fun recordMerge(entry: GroupJournalEntry, undoable: Set<String>): TrackedGroupCategories {
        val survivor = entry.expectedPostLinks.values.mapNotNull { it?.groupId }.distinct().singleOrNull() ?: return this
        val absorbed = entry.previousLinks.values.mapNotNull { it?.groupId }.toSet() - survivor
        return recordMerge(entry.id, survivor, absorbed, undoable)
    }

    fun recordMerge(
        actionId: String,
        survivor: String,
        absorbedGroupIds: Set<String>,
        undoableActions: Set<String>,
    ): TrackedGroupCategories {
        if (actionId in inherited) return this
        val direct = membership.toMutableMap()
        val pending = inherited.toMutableMap()
        // The group journal is bounded and in memory. Keep the categories from expired actions.
        for ((id, entry) in inherited) {
            if (id in undoableActions) continue
            direct[entry.survivor] = direct[entry.survivor].orEmpty() + entry.categoryIds
            pending.remove(id)
        }
        val visible = effectiveMembership
        val incoming = absorbedGroupIds.flatMapTo(mutableSetOf()) { visible[it].orEmpty() }
        if (incoming.isNotEmpty()) pending[actionId] = InheritedGroupCategories(survivor, incoming)
        return copy(membership = direct, inherited = pending)
    }

    fun undoMerge(actionId: String): TrackedGroupCategories = copy(inherited = inherited - actionId)

    fun assign(groupIds: Collection<String>, categoryId: String, add: Boolean): TrackedGroupCategories {
        if (categories.none { it.id == categoryId }) return this
        val updated = membership.toMutableMap()
        for (groupId in groupIds) {
            val current = updated[groupId].orEmpty()
            val next = if (add) current + categoryId else current - categoryId
            if (next.isEmpty()) updated.remove(groupId) else updated[groupId] = next
        }
        // Explicit assignments replace merge inheritance for this group/category pair.
        val remaining = inherited.mapValues { (_, entry) ->
            if (entry.survivor in groupIds) entry.copy(categoryIds = entry.categoryIds - categoryId) else entry
        }.filterValues { it.categoryIds.isNotEmpty() }
        return copy(membership = updated, inherited = remaining)
    }
}

internal class TrackedGroupCategoryStore(private val preferences: SharedPreferences) {
    fun read(): TrackedGroupCategories {
        val raw = preferences.getString(KEY, null) ?: return TrackedGroupCategories()
        return try {
            Json.decodeFromString<TrackedGroupCategories>(raw)
        } catch (_: IllegalArgumentException) {
            TrackedGroupCategories()
        }
    }

    fun update(change: (TrackedGroupCategories) -> TrackedGroupCategories): TrackedGroupCategories = synchronized(lock) {
        val current = read()
        val updated = change(current)
        if (updated != current) {
            preferences.edit().putString(KEY, Json.encodeToString(TrackedGroupCategories.serializer(), updated)).apply()
        }
        updated
    }

    companion object {
        private const val KEY = "categories_v1"
        private val lock = Any()

        fun preferences(context: Context): SharedPreferences =
            context.getSharedPreferences("tracked_groups_library", Context.MODE_PRIVATE)

        fun fromApplication(): TrackedGroupCategoryStore? =
            runCatching { Injekt.get<Application>() }.getOrNull()?.let { TrackedGroupCategoryStore(preferences(it)) }
    }
}

internal enum class TrackedGroupSort { TITLE_ASC, TITLE_DESC, RELEVANCE }

internal data class TrackedGroupSearchEntry(val id: String, val title: String, val aliases: List<String>)

internal class TrackedGroupSearch(query: String) {
    private val term = normalize(query)
    private val words = term.split(' ')
    private val similarity = NormalizedLevenshtein()

    fun score(title: String): Int {
        if (term.isEmpty()) return 0
        val candidate = normalize(title)
        if (candidate == term) return 400
        if (candidate.startsWith(term)) return 350
        if (term in candidate) return 300
        val tokens = candidate.split(' ')
        if (words.all { word -> tokens.any { it.startsWith(word) } }) return 250
        if (term.length >= 3 && tokens.size >= 2 && tokens.joinToString("") { it.take(1) } == term) return 225
        val fuzzy = words.map { word ->
            tokens.maxOf { token ->
                when {
                    token.startsWith(word) -> 1.0
                    word.length >= 4 && token.length >= 4 && kotlin.math.abs(word.length - token.length) <= 2 ->
                        similarity.similarity(word, token)
                    else -> 0.0
                }
            }
        }
        return if (fuzzy.all { it >= 0.74 }) (fuzzy.average() * 200).toInt() else 0
    }

    fun order(entries: List<TrackedGroupSearchEntry>, sort: TrackedGroupSort, allowed: Set<String>?): List<String> {
        val byTitle = compareBy<TrackedGroupSearchEntry> { it.title.lowercase(Locale.ROOT) }
        val titleOrder = if (sort == TrackedGroupSort.TITLE_DESC) byTitle.reversed() else byTitle
        val ranked = entries.asSequence().filter { allowed == null || it.id in allowed }.map { entry ->
            entry to if (term.isEmpty()) 1 else maxOf(score(entry.title), entry.aliases.maxOfOrNull(::score) ?: 0)
        }.filter { it.second > 0 }
        val order = compareBy<Pair<TrackedGroupSearchEntry, Int>, TrackedGroupSearchEntry>(titleOrder) { it.first }
            .thenBy { it.first.id }
        return ranked.sortedWith(
            if (sort == TrackedGroupSort.RELEVANCE) compareByDescending<Pair<TrackedGroupSearchEntry, Int>> { it.second }.then(order) else order,
        ).map { it.first.id }.toList()
    }

    private fun normalize(value: String): String = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFKD)
        .replace(marks, "").replace(separators, " ").trim()

    private companion object {
        val marks = Regex("\\p{M}+")
        val separators = Regex("[^\\p{L}\\p{N}]+")
    }
}
