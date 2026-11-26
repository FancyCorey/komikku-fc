package tachiyomi.domain.taste.model

/**
 * Process-scoped observation of committed group edits. Undo owns the lifetime of each watch.
 * Only keys in live watches are kept, so edits outside the journal do not accumulate history.
 */
object CrossSourceGroupChanges {
    private data class Watch(
        val links: Set<CrossSourceRecordKey>,
        val primaries: Set<String>,
        var changed: Boolean = false,
    )

    private val lock = Any()
    private val watches = mutableMapOf<String, Watch>()

    fun watch(id: String, links: Set<CrossSourceRecordKey>, primaries: Set<String>) {
        synchronized(lock) { watches[id] = Watch(links, primaries) }
    }

    fun hasChanged(id: String): Boolean = synchronized(lock) { watches[id]?.changed == true }

    fun forget(id: String) {
        synchronized(lock) { watches.remove(id) }
    }

    fun committed(links: Set<CrossSourceRecordKey>, primaries: Set<String>) {
        synchronized(lock) {
            for (watch in watches.values) {
                if (watch.links.any { it in links } || watch.primaries.any { it in primaries }) watch.changed = true
            }
        }
    }
}
