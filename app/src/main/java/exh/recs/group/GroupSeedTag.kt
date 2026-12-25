package exh.recs.group

// KMK -->
/**
 * A single weighted tag contribution from the group recommendation seed.
 *
 * [name] is a normalized search term. Multiple terms may describe the same aspect.
 * [memberCount] counts editions that supplied that aspect, once per edition.
 * [weight] is their share of editions with usable genre metadata.
 */
data class GroupSeedTag(
    val name: String,
    val weight: Double,
    val memberCount: Int,
)
// KMK <--
