package eu.kanade.tachiyomi.data.backup.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class Backup(
    @ProtoNumber(1) val backupManga: List<BackupManga>,
    @ProtoNumber(2) var backupCategories: List<BackupCategory> = emptyList(),
    // @ProtoNumber(100) var backupBrokenSources, legacy source model with non-compliant proto number,
    @ProtoNumber(101) var backupSources: List<BackupSource> = emptyList(),
    @ProtoNumber(104) var backupPreferences: List<BackupPreference> = emptyList(),
    @ProtoNumber(105) var backupSourcePreferences: List<BackupSourcePreferences> = emptyList(),
    @ProtoNumber(106) var backupExtensionStores: List<BackupExtensionStore> = emptyList(),
    // SY specific values
    @ProtoNumber(600) var backupSavedSearches: List<BackupSavedSearch> = emptyList(),
    // KMK -->
    // Global Popular/Latest feeds
    @ProtoNumber(610) var backupFeeds: List<BackupFeed> = emptyList(),
    // Taste profile: manga ratings, tag preferences, tag aliases, disabled recs sources
    // Proto numbers 620-629 are reserved for this fork's taste system — check upstream before reusing
    @ProtoNumber(620) var backupMangaTastes: List<BackupMangaTaste> = emptyList(),
    @ProtoNumber(621) var backupTagTastes: List<BackupTagTaste> = emptyList(),
    @ProtoNumber(622) var backupTagAliases: List<BackupTagAlias> = emptyList(),
    @ProtoNumber(623) var backupDisabledRecommendationSources: List<BackupDisabledRecommendationSource> = emptyList(),
    // KMK --> v0.7.0: Phase 4 – cross-source link groups
    @ProtoNumber(624) var backupCrossSourceMangaLinks: List<BackupCrossSourceMangaLink> = emptyList(),
    // KMK <--
    // KMK --> v0.7.16: Best Version quality signals (proto 625)
    @ProtoNumber(625) var backupMangaSourceQualitySignals: List<BackupMangaSourceQualitySignal> = emptyList(),
    // KMK <--
    // KMK --> v0.7.28: seen manga keys for For You dismissals (proto 626)
    @ProtoNumber(626) var backupSeenMangaKeys: List<BackupSeenMangaKey> = emptyList(),
    // KMK <--
    // KMK --> v0.8.1-fix1: user-selected primary version per confirmed cross-source link group (proto 627)
    @ProtoNumber(627) var backupCrossSourceGroupPrimaries: List<BackupCrossSourceGroupPrimary> = emptyList(),
    // KMK <--
    // KMK --> A11.4: exact record-pair identity decisions (proto 628)
    @ProtoNumber(628) var backupCrossSourceIdentityDecisions: List<BackupCrossSourceIdentityDecision> = emptyList(),
    // KMK --> A12 Batch 05: bridge routes and exact target mappings (proto 629-630)
    @ProtoNumber(629) var backupAlternateSourceBridges: List<BackupAlternateSourceBridge> = emptyList(),
    @ProtoNumber(630) var backupAlternateSourceBridgeMappings: List<BackupAlternateSourceBridgeMapping> = emptyList(),
    @ProtoNumber(631) var backupLocalTrackedWorks: List<BackupLocalTrackedWork> = emptyList(),
    // KMK <--
    // KMK v0.8.21-fix2: AUG-14 slice 3 -- saved For You focus modes (proto 632)
    @ProtoNumber(632) var backupSavedFocusModes: List<BackupSavedFocusMode> = emptyList(),
    @ProtoNumber(633) var backupLocalTrackingExclusions: List<BackupLocalTrackingExclusion> = emptyList(),
    @ProtoNumber(634) var backupGroupCategories: List<BackupGroupCategory> = emptyList(),
    // Drive sync only. Each removal identifies the exact revision observed before the clear.
    @ProtoNumber(635) val backupRatingClears: List<BackupRatingClear> = emptyList(),
    @ProtoNumber(636) val backupGroupUnlinks: List<BackupGroupUnlink> = emptyList(),
    // Backups only, not Drive sync: replaced tracking details
    @ProtoNumber(637) val backupEarlierTrackingValues: List<BackupEarlierTrackingValue> = emptyList(),
    // Sync only. These independently versioned sections must never trigger a backup restore.
    @ProtoNumber(638) val syncedTracking: String? = null,
    @ProtoNumber(639) val savedForYou: String? = null,
    // KMK <--
    // KMK <--
    // KMK <--
) {
    val hasLocalTrackingData: Boolean
        get() = backupLocalTrackedWorks.isNotEmpty() || backupLocalTrackingExclusions.isNotEmpty()
}

@Serializable
data class BackupRatingClear(
    @ProtoNumber(1) val source: Long,
    @ProtoNumber(2) val url: String,
    @ProtoNumber(3) val rating: Int,
    @ProtoNumber(4) val updatedAt: Long,
)

@Serializable
data class BackupGroupUnlink(
    @ProtoNumber(1) val source: Long,
    @ProtoNumber(2) val url: String,
    @ProtoNumber(3) val groupId: String,
    @ProtoNumber(4) val updatedAt: Long,
)
