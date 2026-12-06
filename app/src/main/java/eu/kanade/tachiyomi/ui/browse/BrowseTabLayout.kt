package eu.kanade.tachiyomi.ui.browse

// KMK -->

/** The order and visibility of the Browse tabs, as the reader arranged them. Visibility uses the existing hide settings. */
object BrowseTabLayout {
    const val FEED = "feed"
    const val SOURCES = "sources"
    const val FOR_YOU = "for_you"
    const val EXTENSIONS = "extensions"
    const val MIGRATE = "migrate"

    /** Tabs that can be hidden; Sources and Extensions always show, so Browse is never empty and sources stay manageable. */
    val HIDEABLE = setOf(FEED, FOR_YOU, MIGRATE)

    /** The order before any rearranging, including the older "Feed in front" setting. */
    fun defaultOrder(feedInFront: Boolean): List<String> =
        if (feedInFront) {
            listOf(FEED, SOURCES, FOR_YOU, EXTENSIONS, MIGRATE)
        } else {
            listOf(SOURCES, FOR_YOU, FEED, EXTENSIONS, MIGRATE)
        }

    /** A saved order; unknown or repeated entries are dropped and any missing tab keeps its default place at the end. */
    fun parse(raw: String, feedInFront: Boolean): List<String> {
        val default = defaultOrder(feedInFront)
        if (raw.isBlank()) return default
        val saved = raw.split(',').map(String::trim).filter { it in default }.distinct()
        return saved + default.filterNot { it in saved }
    }

    fun serialize(order: List<String>): String = order.joinToString(",")

    /** Moves [key] one place up (-1) or down (+1); out-of-range moves change nothing. */
    fun move(order: List<String>, key: String, delta: Int): List<String> {
        val from = order.indexOf(key)
        val to = from + delta
        if (from < 0 || to !in order.indices) return order
        return order.toMutableList().apply { add(to, removeAt(from)) }
    }
}

// KMK <--
