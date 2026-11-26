package tachiyomi.domain.taste.model

/**
 * Process-scoped observation of committed group edits. Undo owns the lifetime of each watch.
 * Only keys in live watches are kept, so edits outside the journal do not accumulate history.
 */
object CrossSourceGroupChanges {
    data class Keys(val links: Set<CrossSourceRecordKey>, val primaries: Set<String>)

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

    /**
     * Sample watches and execute the synchronous SQL mutation in registration order. The returned
     * callback belongs to those watch instances and is published only after the outer commit.
     */
    fun observeWrite(write: (Keys) -> Keys): (() -> Unit)? = synchronized(lock) {
        val observed = watches.values.filterNot { it.changed }
        val keys = Keys(
            observed.flatMapTo(mutableSetOf()) { it.links },
            observed.flatMapTo(mutableSetOf()) { it.primaries },
        )
        val changed = write(keys)
        val affected = observed.filter { it.overlaps(changed.links, changed.primaries) }
        if (affected.isEmpty()) return@synchronized null
        { synchronized(lock) { affected.forEach { it.changed = true } } }
    }

    fun committed(links: Set<CrossSourceRecordKey>, primaries: Set<String>) {
        synchronized(lock) {
            for (watch in watches.values) {
                if (watch.overlaps(links, primaries)) watch.changed = true
            }
        }
    }

    private fun Watch.overlaps(links: Set<CrossSourceRecordKey>, primaries: Set<String>): Boolean =
        this.links.any { it in links } || this.primaries.any { it in primaries }
}
