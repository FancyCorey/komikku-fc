package mihon.domain.migration.models

enum class MigrationFlag(val flag: Int) {
    CHAPTER(0b00001),
    CATEGORY(0b00010),

    // KMK -->
    TRACK(0b00100),
    // KMK <--

    // 0b00100 was used for manga trackers
    CUSTOM_COVER(0b01000),
    NOTES(0b100000),
    REMOVE_DOWNLOAD(0b10000),

    // KMK -->
    EXTRA(0b1000000),
    // KMK <--
    ;

    companion object {
        /** Copy keeps the origin's offline chapters even when removal is configured for migration. */
        internal fun forOperation(flags: Set<MigrationFlag>, replace: Boolean): Set<MigrationFlag> =
            if (replace) flags else flags - REMOVE_DOWNLOAD

        fun fromBit(bit: Int): Set<MigrationFlag> {
            return buildSet {
                entries.forEach { entry ->
                    if (bit and entry.flag != 0) add(entry)
                }
            }
        }

        fun toBit(flags: Set<MigrationFlag>): Int {
            return flags.map { it.flag }
                .reduceOrNull { acc, mask -> acc or mask }
                ?: 0
        }
    }
}
