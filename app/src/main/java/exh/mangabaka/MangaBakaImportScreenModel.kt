package exh.mangabaka

import android.content.Context
import android.net.Uri
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.data.track.mangabaka.MangaBaka
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import logcat.LogPriority
import okio.buffer
import okio.source
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.model.Manga

class MangaBakaImportScreenModel(
    private val importer: ImportMangaBakaTitle = ImportMangaBakaTitle(),
    private val readFile: () -> String?,
) : StateScreenModel<MangaBakaImportScreenModel.State>(State()) {

    constructor(context: Context, uri: String) : this(readFile = { read(context.applicationContext, uri) })

    sealed interface Match {
        data object Waiting : Match
        data class Found(val manga: Manga, val sourceId: Long, val sourceName: String, val failed: Boolean = false) : Match
        data object Nowhere : Match
        data object NoAnswer : Match
        data class InLibrary(val mangaId: Long) : Match
        data class Added(val mangaId: Long, val chaptersMissing: Boolean) : Match
    }

    data class Row(val title: MangaBakaTitle, val match: Match = Match.Waiting)

    /** @param rows null while the file is read. */
    data class State(
        val rows: List<Row>? = null,
        val unreadable: Boolean = false,
        val onlyPinned: Boolean = true,
        val selected: Set<Int> = emptySet(),
        val searching: Boolean = false,
        val adding: Boolean = false,
    ) {
        val done: Int get() = rows.orEmpty().count { it.match != Match.Waiting }
        val canRetry: Boolean get() = !searching && !adding && rows.orEmpty().any { it.match == Match.NoAnswer }
    }

    init {
        screenModelScope.launchIO {
            val titles = readFile()?.let(MangaBakaLibraryFile::parse)
            if (titles == null) {
                mutableState.update { it.copy(unreadable = true) }
                return@launchIO
            }
            val library = importer.inLibrary(titles)
            mutableState.update {
                it.copy(rows = titles.mapIndexed { index, title -> Row(title, library[index]?.let(Match::InLibrary) ?: Match.Waiting) })
            }
            search()
        }
    }

    fun retry() {
        if (!state.value.canRetry) return
        mutableState.update { state ->
            state.copy(
                searching = true,
                rows = state.rows?.map { if (it.match == Match.NoAnswer) it.copy(match = Match.Waiting) else it },
            )
        }
        screenModelScope.launchIO { search() }
    }

    private suspend fun search() {
        val sources = importer.sources()
        mutableState.update { it.copy(searching = true, onlyPinned = sources.pinned) }
        val limit = Semaphore(3)
        coroutineScope {
            state.value.rows.orEmpty().withIndex().filter { it.value.match == Match.Waiting }.map { (index, row) ->
                async {
                    limit.withPermit {
                        // It may have been added by hand in the meantime
                        if (state.value.rows?.get(index)?.match != Match.Waiting) return@withPermit
                        val match = when (val found = importer.find(row.title, sources)) {
                            is ImportMangaBakaTitle.Found.In ->
                                if (found.manga.favorite) {
                                    Match.InLibrary(found.manga.id)
                                } else {
                                    Match.Found(found.manga, found.source.id, found.source.name)
                                }
                            ImportMangaBakaTitle.Found.Nowhere -> Match.Nowhere
                            ImportMangaBakaTitle.Found.NoAnswer -> Match.NoAnswer
                        }
                        mutableState.update { state ->
                            if (state.rows?.get(index)?.match != Match.Waiting) return@update state
                            // A dropped title is there to be chosen, but not on its own
                            val choose = match is Match.Found && row.title.status != MangaBaka.DROPPED
                            state.with(index, match).copy(selected = if (choose) state.selected + index else state.selected)
                        }
                    }
                }
            }.awaitAll()
        }
        mutableState.update { it.copy(searching = false) }
    }

    fun toggle(index: Int) = mutableState.update { state ->
        when {
            state.adding || state.rows?.get(index)?.match !is Match.Found -> state
            index in state.selected -> state.copy(selected = state.selected - index)
            else -> state.copy(selected = state.selected + index)
        }
    }

    /** Titles can be added from a search opened here, so look again when the page comes back. */
    fun checkLibrary() {
        if (state.value.rows == null || state.value.adding) return
        screenModelScope.launchIO {
            val library = importer.inLibrary(state.value.rows.orEmpty().map { it.title })
            mutableState.update { state ->
                if (state.adding) return@update state
                state.copy(
                    rows = state.rows?.mapIndexed { index, row ->
                        val copy = library[index]
                        if (copy == null || row.match is Match.Added) row else row.copy(match = Match.InLibrary(copy))
                    },
                    selected = state.selected - library.keys,
                )
            }
        }
    }

    fun addSelected() {
        val chosen = state.value.selected.sorted()
        if (state.value.adding || chosen.isEmpty()) return
        mutableState.update { it.copy(adding = true) }
        screenModelScope.launchIO {
            try {
                chosen.forEach { index ->
                    val row = state.value.rows?.get(index) ?: return@forEach
                    val found = row.match as? Match.Found ?: return@forEach
                    val added = try {
                        importer.add(row.title, found.manga)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.WARN) { "MangaBaka import: a title couldn't be added: ${e::class.simpleName}" }
                        ImportMangaBakaTitle.Added.FAILED
                    }
                    val match = when (added) {
                        ImportMangaBakaTitle.Added.WITH_CHAPTERS -> Match.Added(found.manga.id, chaptersMissing = false)
                        ImportMangaBakaTitle.Added.WITHOUT_CHAPTERS -> Match.Added(found.manga.id, chaptersMissing = true)
                        ImportMangaBakaTitle.Added.FAILED -> found.copy(failed = true)
                    }
                    mutableState.update { it.with(index, match).copy(selected = it.selected - index) }
                }
            } finally {
                mutableState.update { it.copy(adding = false) }
            }
        }
    }

    private fun State.with(index: Int, match: Match) =
        copy(rows = rows?.mapIndexed { i, row -> if (i == index) row.copy(match = match) else row })

    private companion object {
        const val MAX_FILE_BYTES = 30L * 1024 * 1024

        fun read(context: Context, uri: String): String? = try {
            context.contentResolver.openInputStream(Uri.parse(uri))?.source()?.buffer()?.use { file ->
                if (file.request(MAX_FILE_BYTES + 1)) null else file.readUtf8()
            }
        } catch (e: Exception) {
            logcat(LogPriority.WARN) { "MangaBaka import: the file couldn't be read: ${e::class.simpleName}" }
            null
        }
    }
}
