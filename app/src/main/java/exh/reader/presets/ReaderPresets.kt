package exh.reader.presets

import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK v0.8.25 -->
/** A named bundle of reader settings. [values] maps a [ReaderPresetSettings] id to the saved value. */
@Serializable
data class ReaderPreset(val name: String, val values: Map<String, String>)

/** One reader setting a preset can hold: read it as text, write it back from text. */
class ReaderPresetSetting(val id: String, val read: () -> String, val write: (String) -> Unit)

/**
 * The reader settings a preset holds. Only settings that describe how a series should look and turn pages are here; app
 * wide behaviour (keep screen on, volume keys, the reading schedule, filters, brightness) stays global on purpose.
 * Reading mode and orientation are the global defaults: a series that has its own reading mode or orientation still wins.
 */
object ReaderPresetSettings {
    fun all(p: ReaderPreferences): List<ReaderPresetSetting> = listOf(
        bool("cropBorders", p.cropBorders),
        bool("cropBordersWebtoon", p.cropBordersWebtoon),
        bool("cropBordersContinuousVertical", p.cropBordersContinuousVertical),
        int("imageScaleType", p.imageScaleType),
        enum("webtoonScaleType", p.webtoonScaleType, ReaderPreferences.WebtoonScaleType.entries),
        int("zoomStart", p.zoomStart),
        bool("landscapeZoom", p.landscapeZoom),
        enum("landscapeZoomType", p.landscapeZoomType, ReaderPreferences.LandscapeZoomScaleType.entries),
        int("readerTheme", p.readerTheme),
        int("pageLayout", p.pageLayout),
        bool("invertDoublePages", p.invertDoublePages),
        int("navigationModePager", p.navigationModePager),
        int("navigationModeWebtoon", p.navigationModeWebtoon),
        enum("pagerNavInverted", p.pagerNavInverted, ReaderPreferences.TappingInvertMode.entries),
        enum("webtoonNavInverted", p.webtoonNavInverted, ReaderPreferences.TappingInvertMode.entries),
        bool("dualPageSplitPaged", p.dualPageSplitPaged),
        bool("dualPageSplitWebtoon", p.dualPageSplitWebtoon),
        int("webtoonSidePadding", p.webtoonSidePadding),
        int("defaultReadingMode", p.defaultReadingMode),
        int("defaultOrientationType", p.defaultOrientationType),
    )

    private fun bool(id: String, pref: Preference<Boolean>) =
        ReaderPresetSetting(id, { pref.get().toString() }, { v -> v.toBooleanStrictOrNull()?.let(pref::set) })

    private fun int(id: String, pref: Preference<Int>) =
        ReaderPresetSetting(id, { pref.get().toString() }, { v -> v.toIntOrNull()?.let(pref::set) })

    private fun <T : Enum<T>> enum(id: String, pref: Preference<T>, entries: List<T>) =
        ReaderPresetSetting(id, { pref.get().name }, { v -> entries.firstOrNull { it.name == v }?.let(pref::set) })
}

/**
 * Applies a preset for as long as a reader is open and puts the previous values back afterwards. The previous values are
 * saved through [setPending] before anything is changed, so if the app is killed while reading, the next [restore] still
 * puts the global settings back instead of leaving the series' look in place everywhere.
 */
class ReaderPresetSession(
    private val settings: List<ReaderPresetSetting>,
    private val getPending: () -> String,
    private val setPending: (String) -> Unit,
) {
    private val mapSerializer = MapSerializer(String.serializer(), String.serializer())

    fun begin(values: Map<String, String>) {
        val previousValues = settings.associate { it.id to it.read() }
        val previousPending = getPending()
        try {
            restore()
            val known = settings.associateBy { it.id }
            val snapshot = values.keys.mapNotNull { id -> known[id]?.let { id to it.read() } }.toMap()
            if (snapshot.isEmpty()) return
            setPending(Json.encodeToString(mapSerializer, snapshot))
            values.forEach { (id, value) -> known[id]?.write?.invoke(value) }
        } catch (e: Exception) {
            // A failed commit must retain the old reader's live values AND its original recovery snapshot.
            settings.forEach { setting ->
                runCatching { setting.write(previousValues.getValue(setting.id)) }
                    .exceptionOrNull()?.let(e::addSuppressed)
            }
            runCatching { setPending(previousPending) }.exceptionOrNull()?.let(e::addSuppressed)
            throw e
        }
    }

    fun end() = restore()

    /** Puts back whatever a previous session saved, if it never got to finish. */
    fun restore() {
        val raw = getPending()
        if (raw.isBlank()) return
        val snapshot = try {
            Json.decodeFromString(mapSerializer, raw)
        } catch (_: Exception) {
            emptyMap()
        }
        val known = settings.associateBy { it.id }
        snapshot.forEach { (id, value) -> known[id]?.write?.invoke(value) }
        setPending("")
    }
}

/** Presets, which series uses which, and the live session. Assignments follow a series to its confirmed versions. */
class ReaderPresets(
    private val readerPreferences: ReaderPreferences = Injekt.get(),
    private val preferenceStore: PreferenceStore = Injekt.get(),
    private val getCrossSourceMangaLinks: GetCrossSourceMangaLinks = Injekt.get(),
    private val identityResolver: CrossSourceIdentityAuthorizationResolver = CrossSourceIdentityAuthorizationResolver(),
) {
    private val presetsPref = preferenceStore.getString("reader_presets", "")
    private val assignmentsPref = preferenceStore.getString("reader_preset_assignments", "")
    private val pendingPref = preferenceStore.getString(PENDING_KEY, "")
    private val settings = ReaderPresetSettings.all(readerPreferences)
    private val session = ReaderPresetSession(settings, { pendingPref.get() }, { pendingPref.set(it) })
    private val presetListSerializer = ListSerializer(ReaderPreset.serializer())
    private val assignmentSerializer = MapSerializer(String.serializer(), String.serializer())

    fun presets(): List<ReaderPreset> = decode(presetsPref.get(), presetListSerializer, emptyList())

    private fun assignments(): Map<String, String> = decode(assignmentsPref.get(), assignmentSerializer, emptyMap())

    private fun <T> decode(raw: String, serializer: kotlinx.serialization.KSerializer<T>, fallback: T): T =
        if (raw.isBlank()) {
            fallback
        } else {
            try {
                Json.decodeFromString(serializer, raw)
            } catch (_: Exception) {
                fallback
            }
        }

    fun currentValues(): Map<String, String> = settings.associate { it.id to it.read() }

    /** The preset shown in a replacement confirmation must still match at the moment of the write. */
    sealed interface SaveResult {
        data object Saved : SaveResult
        data class Duplicate(val existing: ReaderPreset) : SaveResult
        data object Removed : SaveResult
    }

    suspend fun saveAndAssign(
        manga: Manga,
        name: String,
        values: Map<String, String>,
        expected: ReaderPreset? = null,
    ): SaveResult {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty())
        val keys = listOf(keyOf(manga)) + confirmedVersionKeys(manga)
        return synchronized(editLock) {
            val saved = presets()
            val existing = saved.firstOrNull { it.name == trimmed }
            if (existing != expected) {
                return@synchronized existing?.let { SaveResult.Duplicate(it) } ?: SaveResult.Removed
            }
            val preset = ReaderPreset(trimmed, values)
            val updated = assignments().toMutableMap()
            keys.forEach { updated[it] = trimmed }
            writeAndApply(saved.filterNot { it.name == trimmed } + preset, updated, values)
            SaveResult.Saved
        }
    }

    suspend fun select(manga: Manga, name: String?) {
        val keys = listOf(keyOf(manga)) + confirmedVersionKeys(manga)
        synchronized(editLock) {
            val values = name?.let { selected -> presets().first { it.name == selected }.values }.orEmpty()
            val updated = assignments().toMutableMap()
            if (name == null) keys.forEach(updated::remove) else keys.forEach { updated[it] = name }
            writeAndApply(null, updated, values)
        }
    }

    private fun writeAndApply(list: List<ReaderPreset>?, assignment: Map<String, String>, values: Map<String, String>) {
        val next = buildMap {
            if (list != null) put(presetsPref.key(), Json.encodeToString(presetListSerializer, list))
            put(assignmentsPref.key(), Json.encodeToString(assignmentSerializer, assignment))
        }
        val previous = next.keys.associateWith { preferenceStore.getString(it).get() }
        try {
            check(preferenceStore.commitStrings(next))
            session.begin(values)
        } catch (e: Exception) {
            // begin() restores the live reader and pending snapshot when applying the values fails.
            runCatching { check(preferenceStore.commitStrings(previous)) }.onFailure(e::addSuppressed)
            throw e
        }
    }

    fun saveAs(name: String, values: Map<String, String> = currentValues()): ReaderPreset = synchronized(editLock) {
        val preset = ReaderPreset(name.trim(), values)
        val updated = presets().filterNot { it.name == preset.name } + preset
        check(presetsPref.commit(Json.encodeToString(presetListSerializer, updated)))
        preset
    }

    fun delete(name: String) {
        synchronized(editLock) {
            writeAndApply(presets().filterNot { it.name == name }, assignments().filterValues { it != name }, emptyMap())
        }
    }

    /** The preset this series uses, found on the series itself or on one of its confirmed versions. */
    suspend fun presetNameFor(manga: Manga): String? {
        val assigned = assignments()
        if (assigned.isEmpty()) return null
        assigned[keyOf(manga)]?.let { return it }
        return confirmedVersionKeys(manga).firstNotNullOfOrNull { assigned[it] }
    }

    /**
     * Chooses the preset for the series: this title and every version confirmed as the same manga. Choosing a preset and choosing
     * Usual settings have the same reach, so what the reader shows is what every version gets. (Before v0.8.25 a preset was
     * stored on one version and the others only inherited it unless they had their own.)
     */
    suspend fun assign(manga: Manga, name: String?) {
        val keys = listOf(keyOf(manga)) + confirmedVersionKeys(manga)
        synchronized(editLock) {
            val updated = assignments().toMutableMap()
            if (name == null) keys.forEach(updated::remove) else keys.forEach { updated[it] = name }
            check(assignmentsPref.commit(Json.encodeToString(assignmentSerializer, updated)))
        }
    }

    data class Selection(val name: String?, val otherVersions: Int)

    /** The settings row needs both values from the same linked group. */
    suspend fun selectionFor(manga: Manga): Selection {
        val own = keyOf(manga)
        val versions = confirmedVersionKeys(manga).toSet() - own
        val stored = assignments()
        return Selection(stored[own] ?: versions.firstNotNullOfOrNull { stored[it] }, versions.size)
    }

    /** How many other versions a preset choice here also applies to, shown under the preset row. */
    suspend fun linkedVersionCount(manga: Manga): Int = (confirmedVersionKeys(manga).toSet() - keyOf(manga)).size

    private suspend fun confirmedVersionKeys(manga: Manga): List<String> {
        val own = getCrossSourceMangaLinks.awaitBySourceUrl(manga.source, manga.url) ?: return emptyList()
        return identityResolver.confirmedGroupMembers(
            manga.source,
            manga.url,
            getCrossSourceMangaLinks.awaitByGroupId(own.groupId),
        ).map { "${it.source}|${it.url}" }
    }

    /** Resolve a candidate without changing the active reader or its recovery snapshot. */
    suspend fun valuesFor(manga: Manga): Map<String, String> = try {
        val name = presetNameFor(manga)
        presets().firstOrNull { it.name == name }?.values.orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyMap()
    }

    /** Called only at the serialized route commit, before publishing the new viewer. */
    fun applyValues(values: Map<String, String>) = synchronized(editLock) { session.begin(values) }

    /** Settings changes apply immediately; route construction uses valuesFor/applyValues instead. */
    suspend fun beginFor(manga: Manga) {
        try {
            applyValues(valuesFor(manga))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // a preset problem must never stop a chapter from opening
        }
    }

    fun endSession() = synchronized(editLock) { session.end() }

    /** Puts back global settings left behind by a reader that was killed. */
    fun restorePending() = synchronized(editLock) { session.restore() }

    companion object {
        // Reader, settings and startup can each hold their own ReaderPresets instance.
        private val editLock = Any()
        private val PENDING_KEY = Preference.appStateKey("reader_preset_pending_restore")

        /** Runs on the main thread at every start, so the reader settings are only loaded when there is something to put back. */
        fun restorePendingAtStart(
            preferenceStore: PreferenceStore = Injekt.get(),
            presets: () -> ReaderPresets = { ReaderPresets() },
        ) {
            if (preferenceStore.getString(PENDING_KEY, "").get().isNotBlank()) presets().restorePending()
        }
    }

    private fun keyOf(manga: Manga) = "${manga.source}|${manga.url}"
}
// KMK <--
