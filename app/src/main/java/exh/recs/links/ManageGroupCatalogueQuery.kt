package exh.recs.links

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import tachiyomi.domain.manga.interactor.GetCustomMangaInfo
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.taste.model.CrossSourceRecordKey

// Bind the title overrides and source names once per session. This query uses SQLite's
// JSON functions on both bundled drivers and returns only the requested title/ID window.
private const val ALL_IDS = "SELECT DISTINCT group_id FROM manga_cross_source_link"
private const val ONE_ID = "SELECT ?5 AS group_id"
private fun installed(source: String) = """json_extract(?2, '$."' || $source || '".installed') = 1"""

private fun savedArtwork(source: String, url: String) = """
    trim(COALESCE($url, ''), ?3) != ''
    AND (${installed(source)} OR $url GLOB '/*' OR $url GLOB 'file://*' OR $url GLOB 'content://*')
"""

private const val DISPLAY_TITLE = """COALESCE(
    CASE WHEN m.favorite = 1 THEN CAST(json_extract(?1, '$."' || m._id || '"') AS TEXT) END, m.title, l.title)"""

private fun headSql(groupIds: String) = """
primary_keys AS (
    SELECT g.group_id, COALESCE(
        (SELECT c.rowid FROM manga_cross_source_group_primary p
         JOIN manga_cross_source_link c ON c.source = p.source AND c.url = p.url
         WHERE p.group_id = g.group_id AND c.group_id = g.group_id),
        (SELECT f.rowid FROM manga_cross_source_link f WHERE f.group_id = g.group_id ORDER BY f.rowid LIMIT 1)
    ) AS pos
    FROM ($groupIds) g
), heads AS (
    SELECT l.group_id, l.source, l.url, l.title AS saved, m._id AS mid, CASE WHEN m.favorite = 1 THEN 1 ELSE 0 END AS favorite_flag,
        COALESCE(CASE WHEN m.favorite = 1 THEN CAST(json_extract(?1, '$."' || m._id || '"') AS TEXT) END, m.title) AS display,
        CAST(json_extract(?2, '$."' || l.source || '".name') AS TEXT) AS source_name,
        CAST(json_extract(?2, '$."' || l.source || '".key') AS TEXT) AS source_key
    FROM primary_keys k JOIN manga_cross_source_link l ON l.rowid = k.pos
    LEFT JOIN mangas m ON m._id = (SELECT MIN(v._id) FROM mangas v INDEXED BY mangas_url_index WHERE v.url = l.url AND v.source = l.source)
), names AS (
    SELECT h.*,
        CASE WHEN trim(display, ?3) != '' AND trim(display, ?3) != trim(url, ?3) THEN display
             WHEN trim(saved, ?3) != '' AND trim(saved, ?3) != trim(url, ?3) THEN saved END AS primary_title,
        COALESCE(CASE WHEN trim(display, ?3) != '' THEN display END,
                 CASE WHEN trim(saved, ?3) != '' THEN saved END,
                 (SELECT f.title FROM manga_cross_source_link f WHERE f.group_id = h.group_id AND trim(f.title, ?3) != '' ORDER BY f.rowid LIMIT 1),
                 h.group_id) AS sort_title
    FROM heads h
), labels AS (
    SELECT n.*, COALESCE(NULLIF(primary_title, group_id),
        NULLIF((SELECT f.title FROM manga_cross_source_link f WHERE f.group_id = n.group_id
                AND trim(f.title, ?3) != '' AND trim(f.title, ?3) != trim(f.url, ?3)
                ORDER BY f.rowid LIMIT 1), group_id)) AS label
    FROM names n
)
"""

// Index the sparse correction vocabulary inside the statement. SQLite's automatic
// covering index handles lookup by the original string, including quotes and dots.
private class CatalogueSql(private val corrected: Boolean) {
    private val prefix = if (corrected) {
        "WITH corrections(raw, folded) AS MATERIALIZED (SELECT key, value FROM json_each(?10)), "
    } else {
        "WITH "
    }

    private fun key(value: String) = if (corrected) {
        "COALESCE((SELECT c.folded FROM corrections c WHERE c.raw = $value), lower($value))"
    } else {
        "lower($value)"
    }

    // Only this lookup precedes a focused read. Missing groups stop here.
    val focusLabel = "WITH " + headSql(ONE_ID) + " SELECT trim(label, ?3) FROM labels"

    private val possiblePeers = """
SELECT ?5 AS group_id
UNION
SELECT l.group_id FROM manga_cross_source_link l
LEFT JOIN mangas m ON m._id = (SELECT MIN(v._id) FROM mangas v INDEXED BY mangas_url_index WHERE v.url = l.url AND v.source = l.source)
WHERE trim(${key("l.title")}, ?3) = ?11 OR trim(${key(DISPLAY_TITLE)}, ?3) = ?11
"""

    // A NULL caption can also come from an unusable URL or an ID-shaped title.
    // Only that case needs all head keys to identify the other unnamed groups.
    val page by lazy { window(ALL_IDS) }
    val focused by lazy { window(possiblePeers) }
    val scoped by lazy { window("SELECT value AS group_id FROM json_each(?11)") }

    val ordered by lazy { window(ALL_IDS, ordered = true) }

    private fun window(groupIds: String, ordered: Boolean = false) = prefix + headSql(groupIds) + """
, keyed AS MATERIALIZED (
    SELECT labels.*, trim(${key("label")}, ?3) AS collision, ${key("sort_title")} AS sort_key FROM labels
), visible AS MATERIALIZED (
    ${if (ordered) {
        """
    SELECT r.*, CAST(requested.key AS INTEGER) AS request_rank FROM json_each(?11) requested
    JOIN keyed r ON r.group_id = requested.value
    WHERE CAST(requested.key AS INTEGER) > COALESCE(CAST(?8 AS INTEGER), -1)
    ORDER BY request_rank LIMIT ?9
    """
    } else {
        """
    SELECT r.* FROM keyed r
    WHERE (?4 != 1 OR r.group_id = ?5) AND (?4 != 2 OR r.group_id != ?5)
    AND (?7 IS NULL OR r.sort_key > ?8 OR (r.sort_key = ?8 AND r.group_id > ?7))
    AND (?6 = '' OR EXISTS (
        SELECT 1 FROM manga_cross_source_link l
        LEFT JOIN mangas m ON m._id = (SELECT MIN(v._id) FROM mangas v INDEXED BY mangas_url_index WHERE v.url = l.url AND v.source = l.source)
        WHERE l.group_id = r.group_id AND instr(${key(DISPLAY_TITLE)}, ?6) > 0
    ))
    ORDER BY sort_key, group_id LIMIT ?9
    """
    }}
), peers AS MATERIALIZED (
    SELECT v.group_id AS owner, p.group_id AS peer, p.source, p.source_key
    FROM visible v JOIN keyed p ON p.collision IS v.collision AND p.group_id != v.group_id
), edition_rows AS (
    SELECT l.group_id, l.source, l.url, l.title AS saved,
        COALESCE(CASE WHEN m.favorite = 1 THEN CAST(json_extract(?1, '$."' || m._id || '"') AS TEXT) END, m.title) AS display
    FROM manga_cross_source_link l
    LEFT JOIN mangas m ON m._id = (SELECT MIN(v._id) FROM mangas v INDEXED BY mangas_url_index WHERE v.url = l.url AND v.source = l.source)
    WHERE l.group_id IN (SELECT group_id FROM visible UNION SELECT peer FROM peers)
), editions AS (
    SELECT e.*, CASE WHEN trim(display, ?3) != '' AND trim(display, ?3) != trim(url, ?3) THEN display
        WHEN trim(saved, ?3) != '' AND trim(saved, ?3) != trim(url, ?3) THEN saved END AS usable
    FROM edition_rows e
), version_flags AS (
    SELECT e.group_id, e.source, CASE WHEN e.source = v.source THEN 1 ELSE 0 END AS same_id,
        CASE WHEN CAST(json_extract(?2, '$."' || e.source || '".key') AS TEXT)
            IS v.source_key THEN 1 ELSE 0 END AS same_name,
        CASE WHEN trim(${key("e.usable")}, ?3) IS trim(${key("v.primary_title")}, ?3) THEN 1 ELSE 0 END AS same_title,
        CASE WHEN e.source < v.source OR (e.source = v.source AND e.url < v.url) THEN 1 ELSE 0 END AS earlier
    FROM editions e JOIN visible v ON v.group_id = e.group_id
), counts AS (
    SELECT group_id, COUNT(DISTINCT source) AS versions,
        CASE WHEN SUM(same_title * same_name) > 1 THEN 1 + SUM(same_title * same_name * earlier) END AS ordinal,
        CASE WHEN SUM(same_title * same_id) > 1 THEN 1 + SUM(same_title * same_id * earlier) END AS masked_ordinal
    FROM version_flags GROUP BY group_id
), summaries AS MATERIALIZED (
    SELECT v.*,
    CAST(EXISTS(SELECT 1 FROM peers p WHERE p.owner = v.group_id) AS INTEGER) AS collides,
    CAST(EXISTS(SELECT 1 FROM peers p WHERE p.owner = v.group_id AND p.source_key = v.source_key) AS INTEGER) AS shared_source_name,
    CAST(EXISTS(SELECT 1 FROM peers p WHERE p.owner = v.group_id AND p.source = v.source) AS INTEGER) AS shared_source_id,
    (SELECT e.usable FROM editions e WHERE e.group_id = v.group_id AND e.usable IS NOT NULL
     AND (e.source != v.source OR e.url != v.url) AND trim(${key("e.usable")}, ?3) IS NOT v.collision
     AND EXISTS(SELECT 1 FROM peers p WHERE p.owner = v.group_id)
     AND NOT EXISTS(SELECT 1 FROM peers p JOIN editions other ON other.group_id = p.peer
        WHERE p.owner = v.group_id AND (trim(${key("other.usable")}, ?3) = trim(${key("e.usable")}, ?3)
        OR (trim(other.saved, ?3) != trim(other.url, ?3) AND trim(${key("other.saved")}, ?3) = trim(${key("e.usable")}, ?3))))
     ORDER BY trim(${key("e.usable")}, ?3), COALESCE(CAST(json_extract(?2, '$."' || e.source || '".sort') AS TEXT), CAST(e.source AS TEXT)), e.url LIMIT 1) AS includes_title,
    counts.versions, counts.ordinal, counts.masked_ordinal
FROM visible v JOIN counts ON counts.group_id = v.group_id
)
SELECT s.group_id, s.label, s.primary_title, s.source, s.url, s.mid, s.source_name,
    CASE WHEN s.collides AND s.includes_title IS NULL AND (s.source_name IS NULL OR s.shared_source_name OR s.shared_source_id)
        THEN 1 + (SELECT COUNT(DISTINCT l.group_id) FROM manga_cross_source_link l WHERE l.group_id < s.group_id)
        ELSE 0 END AS neutral_rank,
    CASE WHEN EXISTS(SELECT 1 FROM manga_cross_source_link l WHERE l.group_id < s.group_id)
           OR EXISTS(SELECT 1 FROM manga_cross_source_link l WHERE l.group_id > s.group_id) THEN 2 ELSE 1 END AS group_threshold,
    s.collides, s.shared_source_name, s.shared_source_id, s.includes_title, s.versions, s.ordinal, s.masked_ordinal,
    cover.thumbnail_url, cover.cover_last_modified, s.favorite_flag, s.sort_key,
    (SELECT t.rating FROM manga_cross_source_link r JOIN manga_taste t ON t.source = r.source AND t.url = r.url
     WHERE r.group_id = s.group_id ORDER BY t.updated_at DESC LIMIT 1) AS group_rating,
    (SELECT w.status FROM manga_cross_source_link r JOIN local_tracked_work_source ws ON ws.source = r.source AND ws.url = r.url
     JOIN local_tracked_work w ON w.id = ws.work_id WHERE r.group_id = s.group_id ORDER BY w.updated_at DESC LIMIT 1) AS group_status,
    (SELECT w.last_chapter_number FROM manga_cross_source_link r JOIN local_tracked_work_source ws ON ws.source = r.source AND ws.url = r.url
     JOIN local_tracked_work w ON w.id = ws.work_id WHERE r.group_id = s.group_id ORDER BY w.updated_at DESC LIMIT 1) AS group_chapter,
    cover._id AS cover_id, cover.source AS cover_source, CASE WHEN cover.favorite = 1 THEN 1 ELSE 0 END AS cover_favorite,
    -- KMK v0.9.0: other saved covers to try, in order, when one fails to load
    (SELECT json_group_array(json_array(c.id, c.source, c.url, c.modified, c.favorite)) FROM (
        SELECT alt._id AS id, alt.source, alt.thumbnail_url AS url, alt.cover_last_modified AS modified,
            CASE WHEN alt.favorite = 1 THEN 1 ELSE 0 END AS favorite
        FROM manga_cross_source_link l3
        JOIN mangas alt INDEXED BY mangas_url_index ON alt.url = l3.url AND alt.source = l3.source
        WHERE l3.group_id = s.group_id AND ${savedArtwork("l3.source", "alt.thumbnail_url")} AND alt._id IS NOT cover._id
        ORDER BY l3.rowid LIMIT 3) c) AS cover_fallbacks,
    -- Ask the installed Main first, then other installed editions, after exhausting saved artwork.
    (SELECT json_group_array(json_array(o.source, o.url)) FROM (
        SELECT l4.source, l4.url, (l4.source = s.source AND l4.url = s.url) AS main_first FROM manga_cross_source_link l4
        WHERE l4.group_id = s.group_id AND ${installed("l4.source")}
        ORDER BY main_first DESC, l4.rowid LIMIT 5) o) AS cover_sources,
    main.cover_last_modified AS main_cover_modified
FROM summaries s LEFT JOIN mangas main ON main._id = s.mid
LEFT JOIN mangas cover ON cover._id = COALESCE(
    CASE WHEN ${savedArtwork("s.source", "main.thumbnail_url")} THEN s.mid END,
    (SELECT other._id FROM manga_cross_source_link l2
     JOIN mangas other INDEXED BY mangas_url_index ON other.url = l2.url AND other.source = l2.source
     WHERE l2.group_id = s.group_id AND ${savedArtwork("l2.source", "other.thumbnail_url")} ORDER BY l2.rowid LIMIT 1),
    CASE WHEN trim(COALESCE(main.thumbnail_url, ''), ?3) = '' THEN s.mid END)
ORDER BY ${if (ordered) "s.request_rank" else "s.sort_key, s.group_id"}
"""
}

private val plainCatalogueSql = CatalogueSql(false)
private val correctedCatalogueSql = CatalogueSql(true)

private val trimCharacters = (Char.MIN_VALUE..Char.MAX_VALUE).filter(Char::isWhitespace).joinToString("")

// The same simple Unicode equivalence as String.equals(ignoreCase = true).
internal fun String.catalogueCaseFold(): String = buildString(length) {
    var offset = 0
    while (offset < this@catalogueCaseFold.length) {
        val code = this@catalogueCaseFold.codePointAt(offset)
        appendCodePoint(Character.toLowerCase(Character.toUpperCase(code)))
        offset += Character.charCount(code)
    }
}

// SQLite BINARY compares UTF-8. Move supplementary characters ahead of the high
// BMP range so the SQL key also has Kotlin's UTF-16 lexical ordering.
private fun String.sqliteCatalogueKey() = catalogueCaseFold().let { folded ->
    if (folded.none { it >= '\uD800' }) {
        folded
    } else {
        buildString(folded.length) {
            var offset = 0
            while (offset < folded.length) {
                val code = folded.codePointAt(offset)
                appendCodePoint(
                    when (code) {
                        in 0xE000..0xFFFF -> code + 0x100000
                        in 0x10000..Character.MAX_CODE_POINT -> code - 0x2000
                        else -> code
                    },
                )
                offset += Character.charCount(code)
            }
        }
    }
}

// Uncased kana, CJK unified ideographs and precomposed Hangul need no correction.
// Include mixed-script words and the high BMP/supplementary sort ranges.
private val possibleCorrection = "*[\u0080-\u303F\u3200-\u33FF\uA000-\uABFF\uD7A4-" +
    String(Character.toChars(Character.MAX_CODE_POINT)) + "]*"

private fun correctionWords(scoped: Boolean): String {
    val scope = if (scoped) " AND l.group_id IN (SELECT value FROM json_each(?2))" else ""
    return """
        SELECT l.title FROM manga_cross_source_link l WHERE l.title GLOB ?1$scope
        UNION SELECT l.group_id FROM manga_cross_source_link l WHERE l.group_id GLOB ?1$scope
        UNION SELECT m.title FROM manga_cross_source_link l CROSS JOIN mangas m
        WHERE m._id = (SELECT MIN(v._id) FROM mangas v INDEXED BY mangas_url_index WHERE v.url = l.url AND v.source = l.source)
        AND m.title GLOB ?1$scope
    """
}

internal fun SqlDriver.catalogueCorrections(overrides: Collection<String>, scopedIds: String?): String = buildJsonObject {
    fun addWord(word: String) {
        val key = word.sqliteCatalogueKey()
        if (word.length != key.length || word.indices.any { i ->
                val c = word[i]
                key[i] != if (c in 'A'..'Z') c.lowercaseChar() else c
            }
        ) {
            put(word, key)
        }
    }
    overrides.forEach(::addWord)
    executeQuery(null, correctionWords(scopedIds != null), { cursor ->
        while (cursor.next().value) addWord(requireNotNull(cursor.getString(0)))
        QueryResult.Value(Unit)
    }, if (scopedIds == null) 1 else 2) {
        bindString(0, possibleCorrection)
        if (scopedIds != null) bindString(1, scopedIds)
    }.value
}.toString()

// A cheap superset probe avoids resolving unrelated primaries. I, K and S have
// non-ASCII simple-case equivalents. Exact collision checks still use the folded key.
private fun peerProbe(title: String): String = buildString {
    var offset = 0
    var length = 0
    while (offset < title.length && length++ < 32) {
        val code = title.codePointAt(offset)
        offset += Character.charCount(code)
        val c = code.toChar().lowercaseChar()
        when {
            code >= 128 || c == 'i' || c == 'k' || c == 's' -> append('?')
            c in 'a'..'z' -> append("[$c${c.uppercaseChar()}]")
            c == '*' -> append("[*]")
            c == '?' -> append("[?]")
            c == '[' -> append("[[]")
            else -> append(c)
        }
    }
    if (offset < title.length) append('*')
}

private const val PEER_PROBE_SQL = """
SELECT ?2 AS group_id UNION ALL
SELECT DISTINCT l.group_id FROM manga_cross_source_link l
LEFT JOIN mangas m ON m._id = (SELECT MIN(v._id) FROM mangas v INDEXED BY mangas_url_index WHERE v.url = l.url AND v.source = l.source)
WHERE l.group_id != ?2 AND (trim(l.title, ?3) GLOB ?4 OR trim(
    COALESCE(CASE WHEN m.favorite = 1 THEN CAST(json_extract(?1, '$."' || m._id || '"') AS TEXT) END, m.title), ?3
) GLOB ?4)
LIMIT ?5
"""

private fun SqlDriver.scopedPeerIds(titles: String, only: String, label: String): String? =
    executeQuery(null, PEER_PROBE_SQL, { cursor ->
        val ids = buildJsonArray {
            while (cursor.next().value) add(JsonPrimitive(requireNotNull(cursor.getString(0))))
        }
        QueryResult.Value(ids.takeIf { it.size <= GROUP_PAGE_SIZE }?.toString())
    }, 5) {
        bindString(0, titles)
        bindString(1, only)
        bindString(2, trimCharacters)
        bindString(3, peerProbe(label))
        bindLong(4, GROUP_PAGE_SIZE.toLong() + 1)
    }.value

internal class TrackedGroupOrder(ids: List<String>) {
    val positions = ids.withIndex().associate { (index, id) -> id to index }
    val json = buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } }.toString()
}

internal fun SqlDriver.readTrackedGroupSearchEntries(inputs: CatalogueInputs): List<TrackedGroupSearchEntry> =
    executeQuery(
        null,
        "WITH " + headSql(ALL_IDS) + """
        SELECT h.group_id, COALESCE(h.label, h.sort_title), l.title, m.title, $DISPLAY_TITLE, l.url
        FROM labels h JOIN manga_cross_source_link l ON l.group_id = h.group_id
        LEFT JOIN mangas m ON m._id = (
            SELECT MIN(v._id) FROM mangas v INDEXED BY mangas_url_index WHERE v.url = l.url AND v.source = l.source
        )
        ORDER BY h.group_id
        """,
        { cursor ->
            val entries = linkedMapOf<String, Pair<String, MutableSet<String>>>()
            while (cursor.next().value) {
                val id = requireNotNull(cursor.getString(0))
                val title = requireNotNull(cursor.getString(1))
                val aliases = entries.getOrPut(id) { title to linkedSetOf() }.second
                val url = cursor.getString(5)?.trim()
                for (column in 2..4) {
                    cursor.getString(column)?.trim()?.takeIf { it.isNotEmpty() && it != url }?.let(aliases::add)
                }
            }
            QueryResult.Value(entries.map { (id, data) -> TrackedGroupSearchEntry(id, data.first, data.second.toList()) })
        },
        3,
    ) {
        bindString(0, inputs.titles)
        bindString(1, inputs.sources)
        bindString(2, trimCharacters)
    }.value

internal fun SqlDriver.readCatalogueWindow(
    inputs: CatalogueInputs,
    term: String,
    after: CatalogueName?,
    only: String?,
    exclude: String?,
    customInfo: GetCustomMangaInfo,
    customCoverPath: (Long) -> String?,
    ordered: TrackedGroupOrder? = null,
): CatalogueDirectory {
    val limit = if (only != null) 1 else GROUP_PAGE_SIZE + 1
    val focus = if (only == null) {
        null
    } else {
        executeQuery(null, plainCatalogueSql.focusLabel, { cursor ->
            QueryResult.Value(if (cursor.next().value) true to cursor.getString(0) else false to null)
        }, 5) {
            bindString(0, inputs.titles)
            bindString(1, inputs.sources)
            bindString(2, trimCharacters)
            // AndroidX requires a binding action for every slot through ?5.
            bindLong(3, null)
            bindString(4, only)
        }.value
    }
    if (focus?.first == false) return CatalogueDirectory(inputs, emptyList(), false, false)
    val label = focus?.second
    val ids = if (label != null && only != null) scopedPeerIds(inputs.titles, only, label) else null
    val corrections = inputs.corrections(this, focused = only != null, scopedIds = ids)
    val corrected = corrections != "{}"
    val sql = if (corrected) correctedCatalogueSql else plainCatalogueSql
    val statement = when {
        ordered != null -> sql.ordered
        ids != null -> sql.scoped
        label != null -> sql.focused
        else -> sql.page
    }
    return executeQuery(
        null,
        statement,
        { cursor ->
            val rows = buildList {
                while (cursor.next().value) {
                    val id = requireNotNull(cursor.getString(0))
                    val source = requireNotNull(cursor.getLong(3))
                    val url = requireNotNull(cursor.getString(4))
                    // The cover may come from another source in the group when the Main source has none
                    val coverId = cursor.getLong(23)
                    val coverSource = cursor.getLong(24)
                    val modified = cursor.getLong(17)
                    val cover = if (coverId != null && coverSource != null && modified != null) {
                        val favorite = cursor.getLong(25) == 1L
                        val editedCover = if (favorite) customInfo.get(coverId)?.thumbnailUrl else null
                        MangaCover(coverId, coverSource, favorite, editedCover ?: cursor.getString(16), modified)
                    } else {
                        null
                    }
                    // Uploaded Main artwork is usable independently of its extension and can exist without a thumbnail URL.
                    val mainId = cursor.getLong(5)
                    val mainCustomCover = mainId?.takeIf { it != coverId || cover?.url.isNullOrBlank() }?.let { main ->
                        customCoverPath(main)?.let { path -> MangaCover(main, source, false, path, cursor.getLong(28) ?: 0L) }
                    }
                    val fallbacks = parseCoverFallbacks(cursor.getString(26), customInfo)
                    val coverSources = parseCoverSources(cursor.getString(27))
                    val edition = ManagedEdition(CrossSourceRecordKey(source, url), cursor.getString(2), cursor.getString(6))
                    add(
                        CatalogueName(
                            groupId = id,
                            sortKey = requireNotNull(cursor.getString(19)),
                            hasDestinations = requireNotNull(cursor.getLong(8)) > 1,
                            title = cursor.getString(1),
                            primary = edition,
                            preview = CataloguePreview(
                                requireNotNull(cursor.getLong(13)).toInt(),
                                cursor.getLong(14)?.toInt(),
                                cursor.getLong(15)?.toInt(),
                                mainCustomCover ?: cover,
                                rating = cursor.getLong(20)?.toInt(),
                                status = cursor.getString(21)?.let { status ->
                                    tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.entries.firstOrNull { it.name == status }
                                },
                                chapter = cursor.getDouble(22),
                                fallbackCovers = if (mainCustomCover != null && coverId != mainId && cover != null) listOf(cover) + fallbacks else fallbacks,
                                coverSources = coverSources,
                            ),
                            rank = requireNotNull(cursor.getLong(7)).toInt(),
                            collides = cursor.getLong(9) == 1L,
                            sharedSourceName = cursor.getLong(10) == 1L,
                            sharedSourceId = cursor.getLong(11) == 1L,
                            includes = cursor.getString(12),
                        ),
                    )
                }
            }
            QueryResult.Value(CatalogueDirectory(inputs, rows.take(GROUP_PAGE_SIZE), rows.size > GROUP_PAGE_SIZE, ordered == null && only == null && exclude == null && term.isEmpty() && after == null))
        },
        if (label != null || ordered != null) {
            11
        } else if (corrected) {
            10
        } else {
            9
        },
    ) {
        bindString(0, inputs.titles)
        bindString(1, inputs.sources)
        bindString(2, trimCharacters)
        bindLong(
            3,
            when {
                only != null -> 1L
                exclude != null -> 2L
                else -> 0L
            },
        )
        bindString(4, only ?: exclude.orEmpty())
        bindString(5, term.sqliteCatalogueKey())
        bindString(6, after?.groupId)
        bindString(7, if (ordered == null) after?.sortKey else after?.let { ordered.positions[it.groupId]?.toString() })
        bindLong(8, limit.toLong())
        // Plain focused SQL still reaches ?11, so ?10 needs a binding action.
        if (corrected || label != null || ordered != null) bindString(9, corrections.takeIf { corrected })
        if (ordered != null) {
            bindString(10, ordered.json)
        } else if (label != null) {
            bindString(10, ids ?: label.sqliteCatalogueKey())
        }
    }.value
}

// KMK v0.9.0 -->
/** The installed editions to ask for artwork after trying saved covers. */
internal fun parseCoverSources(json: String?): List<CrossSourceRecordKey> {
    if (json.isNullOrBlank()) return emptyList()
    return try {
        (kotlinx.serialization.json.Json.parseToJsonElement(json) as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { element ->
            val row = element as? kotlinx.serialization.json.JsonArray ?: return@mapNotNull null
            val source = (row.getOrNull(0) as? JsonPrimitive)?.content?.toLongOrNull() ?: return@mapNotNull null
            val url = (row.getOrNull(1) as? JsonPrimitive)?.content?.takeUnless { it.isBlank() } ?: return@mapNotNull null
            CrossSourceRecordKey(source, url)
        }
    } catch (_: Exception) {
        emptyList()
    }
}
// KMK <--

// KMK v0.9.0 -->
/** The saved covers of a group's other sources, from the catalogue query's JSON column, in the order they should be tried. */
internal fun parseCoverFallbacks(json: String?, customInfo: GetCustomMangaInfo): List<MangaCover> {
    if (json.isNullOrBlank()) return emptyList()
    return try {
        kotlinx.serialization.json.Json.parseToJsonElement(json).let { it as? kotlinx.serialization.json.JsonArray }
            .orEmpty()
            .mapNotNull { element ->
                val row = element as? kotlinx.serialization.json.JsonArray ?: return@mapNotNull null
                val id = (row.getOrNull(0) as? JsonPrimitive)?.content?.toLongOrNull() ?: return@mapNotNull null
                val source = (row.getOrNull(1) as? JsonPrimitive)?.content?.toLongOrNull() ?: return@mapNotNull null
                val url = (row.getOrNull(2) as? JsonPrimitive)?.content?.takeUnless { it.isBlank() || it == "null" } ?: return@mapNotNull null
                val modified = (row.getOrNull(3) as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
                val favorite = (row.getOrNull(4) as? JsonPrimitive)?.content == "1"
                val edited = if (favorite) customInfo.get(id)?.thumbnailUrl else null
                MangaCover(id, source, favorite, edited ?: url, modified)
            }
    } catch (_: Exception) {
        emptyList()
    }
}
// KMK <--
