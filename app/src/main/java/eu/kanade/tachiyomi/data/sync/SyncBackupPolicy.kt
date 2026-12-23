package eu.kanade.tachiyomi.data.sync

import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber

internal object SyncBackupPolicy {
    // These values also exist in the ordinary app-preference payload.
    private val deviceOnlyPreferences = setOf(
        SyncPreferences.TASTE_PROFILE_SYNC_KEY,
        "saved_focus_modes",
        "seen_recommendation_manga_keys",
        "active_for_you_focus",
        "recommendation_for_you_preview_snapshot",
        "recommendation_checked_chapter_counts",
        "recommendation_last_source_run_statuses",
        "recommendation_source_fit_stats",
        "dismissed_non_installed_rec_sources",
        "source_evaluation_last_reassessment_rating_count",
        "source_evaluation_last_reassessment_at",
    )
    private val tastePreferences = setOf(
        "liked_recommendation_source_keys",
        "disliked_recommendation_source_keys",
        "liked_source_quality_keys",
        "disliked_source_quality_keys",
        "explicit_source_quality_keys",
    )

    private fun protectedPreference(key: String, tasteProfile: Boolean): Boolean =
        key in deviceOnlyPreferences || (!tasteProfile && key in tastePreferences)

    private fun List<BackupPreference>.forSync(tasteProfile: Boolean) =
        filterNot { protectedPreference(it.key, tasteProfile) }

    fun outgoing(local: Backup, tasteProfile: Boolean): Backup =
        local.withTasteFrom(local.takeIf { tasteProfile }).copy(
            backupPreferences = local.backupPreferences.forSync(tasteProfile),
            backupSourcePreferences = local.backupSourcePreferences.mapNotNull { source ->
                val prefs = source.prefs.forSync(tasteProfile)
                source.copy(prefs = prefs).takeIf { prefs.isNotEmpty() }
            },
            backupSeenMangaKeys = emptyList(),
            backupLocalTrackedWorks = emptyList(),
            backupLocalTrackingExclusions = emptyList(),
            backupGroupCategories = emptyList(),
            backupSavedFocusModes = emptyList(),
        )

    fun forRestore(backup: Backup, tasteProfile: Boolean, restoreOrdinary: Boolean = true): Backup {
        val supported = outgoing(backup, tasteProfile)
        if (restoreOrdinary) return supported

        return Backup(
            backupManga = emptyList(),
            backupPreferences = supported.backupPreferences.filter { it.key in tastePreferences },
        ).withTasteFrom(supported)
    }

    fun withRemoteSections(
        base: Backup,
        remote: Backup?,
        mergedTaste: Backup?,
        tasteProfile: Boolean,
    ): Backup {
        val baseSources = base.backupSourcePreferences.associateBy { it.sourceKey }
        val remoteSources = remote?.backupSourcePreferences.orEmpty().associateBy { it.sourceKey }
        val sourcePreferences = (baseSources.keys + remoteSources.keys).mapNotNull { sourceKey ->
            val local = baseSources[sourceKey]
            val saved = remoteSources[sourceKey]
            val protected = saved?.prefs.orEmpty().filter { protectedPreference(it.key, tasteProfile) }
            val prefs = local?.prefs.orEmpty().forSync(tasteProfile) + protected
            (local ?: saved)?.copy(prefs = prefs)?.takeIf { prefs.isNotEmpty() }
        }
        return base.withTasteFrom(if (tasteProfile) mergedTaste else remote).copy(
            backupPreferences = base.backupPreferences.forSync(tasteProfile) +
                remote?.backupPreferences.orEmpty().filter { protectedPreference(it.key, tasteProfile) },
            backupSourcePreferences = sourcePreferences,
            backupSeenMangaKeys = remote?.backupSeenMangaKeys.orEmpty(),
            backupLocalTrackedWorks = remote?.backupLocalTrackedWorks.orEmpty(),
            backupLocalTrackingExclusions = remote?.backupLocalTrackingExclusions.orEmpty(),
            backupGroupCategories = remote?.backupGroupCategories.orEmpty(),
            backupSavedFocusModes = remote?.backupSavedFocusModes.orEmpty(),
        )
    }

    fun tasteChanged(local: Backup, incoming: Backup): Boolean {
        val empty = Backup(emptyList())
        return empty.withTasteFrom(local) != empty.withTasteFrom(incoming) ||
            local.backupPreferences.filter { it.key in tastePreferences } !=
            incoming.backupPreferences.filter { it.key in tastePreferences }
    }

    private fun Backup.withTasteFrom(source: Backup?): Backup = copy(
        backupMangaTastes = source?.backupMangaTastes.orEmpty(),
        backupTagTastes = source?.backupTagTastes.orEmpty(),
        backupTagAliases = source?.backupTagAliases.orEmpty(),
        backupDisabledRecommendationSources = source?.backupDisabledRecommendationSources.orEmpty(),
        backupCrossSourceMangaLinks = source?.backupCrossSourceMangaLinks.orEmpty(),
        backupMangaSourceQualitySignals = source?.backupMangaSourceQualitySignals.orEmpty(),
        backupCrossSourceGroupPrimaries = source?.backupCrossSourceGroupPrimaries.orEmpty(),
        backupCrossSourceIdentityDecisions = source?.backupCrossSourceIdentityDecisions.orEmpty(),
        backupAlternateSourceBridges = source?.backupAlternateSourceBridges.orEmpty(),
        backupAlternateSourceBridgeMappings = source?.backupAlternateSourceBridgeMappings.orEmpty(),
    )

    private val supportedFields by lazy {
        val schema = Backup.serializer().descriptor
        (0 until schema.elementsCount).flatMap { schema.getElementAnnotations(it).filterIsInstance<ProtoNumber>() }
            .map { it.number }.toSet()
    }

    // The serializer skips unknown top-level sections. Refuse to replace a snapshot this client
    // cannot round-trip. Every top-level Backup field is a repeated, length-delimited message.
    fun decodeRemote(protoBuf: ProtoBuf, bytes: ByteArray): Backup {
        require(bytes.isNotEmpty()) { "Empty remote sync backup" }
        var offset = 0
        fun readVarint(): Long {
            var value = 0L
            repeat(5) { index ->
                require(offset < bytes.size) { "Truncated remote sync backup" }
                val byte = bytes[offset++].toInt() and 0xff
                value = value or ((byte and 0x7f).toLong() shl (index * 7))
                if (byte and 0x80 == 0) return value
            }
            error("Invalid remote sync field length or tag")
        }
        while (offset < bytes.size) {
            val tag = readVarint()
            require((tag ushr 3) <= Int.MAX_VALUE && (tag and 7L) == 2L && (tag ushr 3).toInt() in supportedFields) {
                "Unsupported remote sync section"
            }
            val size = readVarint()
            require(size <= bytes.size - offset) { "Truncated remote sync section" }
            offset += size.toInt()
        }
        return protoBuf.decodeFromByteArray(Backup.serializer(), bytes)
    }
}
