package exh.mangabaka

import eu.kanade.tachiyomi.data.track.mangabaka.MangaBaka
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException

/** @param names every name MangaBaka knows, the best one to search for first. */
data class MangaBakaTitle(
    val id: Long?,
    val names: List<String>,
    val coverUrl: String?,
    val status: Long,
    val chapter: Double,
    val totalChapters: Long,
    val score: Double,
    val private: Boolean,
    val startDate: Long,
    val finishDate: Long,
)

/**
 * A library downloaded from MangaBaka. There are three shapes: the file from the site keeps everything about a title
 * together, the one from its API splits it into "entry" and "series", and older files are a plain list.
 * What the shapes look like was learned from Hyoukan's importer (Apache-2.0).
 */
object MangaBakaLibraryFile {
    private val json = Json { isLenient = true }

    /** @return null when it isn't a MangaBaka library. */
    fun parse(text: String): List<MangaBakaTitle>? {
        val root = try {
            json.parseToJsonElement(text.removePrefix("\uFEFF"))
        } catch (_: SerializationException) {
            return null
        }
        val rows = root as? JsonArray
            ?: (root as? JsonObject)?.let { file ->
                listOf("data", "entries", "library", "items").firstNotNullOfOrNull { file[it] as? JsonArray }
            }
            ?: return null
        val titles = rows.mapNotNull { row -> (row as? JsonObject)?.let(::title) }
        if (titles.isEmpty() && rows.isNotEmpty()) return null
        return titles.distinctBy { it.id ?: it.names.first() }
    }

    private fun title(row: JsonObject): MangaBakaTitle? {
        val entry = row["entry"] as? JsonObject ?: row
        val series = row["series"] as? JsonObject ?: row
        val status = when (entry.text("state")) {
            "considering" -> MangaBaka.CONSIDERING
            "completed" -> MangaBaka.COMPLETED
            "dropped" -> MangaBaka.DROPPED
            "paused" -> MangaBaka.PAUSED
            "plan_to_read" -> MangaBaka.PLAN_TO_READ
            "reading" -> MangaBaka.READING
            "rereading" -> MangaBaka.REREADING
            // Every title in a MangaBaka library has one
            else -> return null
        }
        val names = (names(series["titles"]) + listOfNotNull(series.text("title")))
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (names.isEmpty()) return null
        val id = (row["source"] as? JsonObject)?.number("mangabaka")
            ?: (row["series"] as? JsonObject)?.number("id")
            ?: entry.number("series_id")
            ?: row.number("id")
        return MangaBakaTitle(
            id = id?.toLong()?.takeIf { it > 0 },
            names = names,
            coverUrl = cover(series["cover"]),
            status = status,
            chapter = entry.number("progress_chapter")?.coerceAtLeast(0.0) ?: 0.0,
            totalChapters = series.number("total_chapters")?.toLong() ?: 0,
            score = entry.number("rating")?.coerceIn(0.0, 100.0) ?: 0.0,
            private = (entry["is_private"] as? JsonPrimitive)?.booleanOrNull == true,
            startDate = date(entry.text("start_date")),
            finishDate = date(entry.text("finish_date")),
        )
    }

    private fun names(titles: JsonElement?): List<String> = when (titles) {
        is JsonObject -> listOf("primary", "romanized", "native").mapNotNull { titles.text(it) }
        is JsonArray -> {
            val known = titles.filterIsInstance<JsonObject>()
                .filter { it.text("title") != null }
                .sortedByDescending { (it["is_primary"] as? JsonPrimitive)?.booleanOrNull == true }
            // One name per language first, so the first two are the ones worth searching for
            val best = LANGUAGES.mapNotNull { language -> known.firstOrNull { it.text("language") == language } }
            (best + known).mapNotNull { it.text("title") }
        }
        else -> emptyList()
    }

    private fun cover(cover: JsonElement?): String? {
        if (cover !is JsonObject) return (cover as? JsonPrimitive)?.contentOrNull
        return listOf("x250", "x350", "x150").firstNotNullOfOrNull { (cover[it] as? JsonObject)?.text("x1") }
            ?: (cover["raw"] as? JsonObject)?.text("url")
    }

    private fun date(text: String?): Long = try {
        text?.substringBefore("T")?.let { LocalDate.parse(it) }?.atStartOfDay(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: 0
    } catch (_: DateTimeParseException) {
        0
    }

    private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.number(key: String): Double? = text(key)?.toDoubleOrNull()?.takeIf { it.isFinite() }

    private val LANGUAGES = listOf("en", "ja-Latn", "ko-Latn", "zh-Latn", "ja", "ko", "zh")
}
