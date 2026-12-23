package eu.kanade.tachiyomi.extension

import eu.kanade.tachiyomi.extension.model.Extension

// KMK: ExtensionManager replaces the map on install, removal and update.
internal class SourceOwnerIndex {
    private class Snapshot(
        val installed: Map<String, Extension.Installed>,
        val owners: Map<Long, Extension.Installed>,
    )

    @Volatile
    private var snapshot: Snapshot? = null

    fun lookup(installed: Map<String, Extension.Installed>, id: Long): Extension.Installed? {
        val current = snapshot
        if (current != null && current.installed === installed) return current.owners[id]

        val owners = buildMap<Long, Extension.Installed> {
            for (extension in installed.values) {
                // Preserve the first match when extensions overlap.
                for (source in extension.sources) putIfAbsent(source.id, extension)
            }
        }
        snapshot = Snapshot(installed, owners)
        return owners[id]
    }
}
