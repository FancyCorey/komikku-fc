package tachiyomi.domain.taste.model

// KMK --> v0.8.0: user-selected primary version per confirmed cross-source link group. Stored
// separately from CrossSourceMangaLink so selecting a primary is independent of the link
// upsert/delete lifecycle (see manga_cross_source_group_primary migration 62).
data class CrossSourceGroupPrimary(
    val groupId: String,
    val source: Long,
    val url: String,
    val updatedAt: Long,
)

/** The group head when failover was planned, including whether it had a persisted selection. */
data class CrossSourceGroupPrimaryCandidate(
    val groupId: String,
    val source: Long,
    val url: String,
    val updatedAt: Long?,
) {
    val stored: CrossSourceGroupPrimary?
        get() = updatedAt?.let { CrossSourceGroupPrimary(groupId, source, url, it) }
}
// KMK <--
