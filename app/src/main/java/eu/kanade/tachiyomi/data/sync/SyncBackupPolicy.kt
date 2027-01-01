package eu.kanade.tachiyomi.data.sync

import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupFlatMetadata
import eu.kanade.tachiyomi.data.backup.models.BackupHistory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupMergedMangaReference
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupTracking
import eu.kanade.tachiyomi.data.backup.models.metadata.BackupSearchMetadata
import eu.kanade.tachiyomi.data.backup.models.metadata.BackupSearchTag
import eu.kanade.tachiyomi.data.backup.models.metadata.BackupSearchTitle
import eu.kanade.tachiyomi.data.sync.service.DriveTasteMerge
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber

internal object SyncBackupPolicy {
    // These values also exist in the ordinary app-preference payload.
    private val deviceOnlyPreferences = setOf(
        SyncPreferences.TASTE_PROFILE_SYNC_KEY,
        SyncPreferences.TRACKED_MANGA_SYNC_KEY,
        SyncPreferences.SAVED_PAGES_SYNC_KEY,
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
            backupEarlierTrackingValues = emptyList(),
            backupGroupCategories = emptyList(),
            backupSavedFocusModes = emptyList(),
            syncedTracking = null,
            savedForYou = null,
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
            backupEarlierTrackingValues = remote?.backupEarlierTrackingValues.orEmpty(),
            backupGroupCategories = remote?.backupGroupCategories.orEmpty(),
            backupSavedFocusModes = remote?.backupSavedFocusModes.orEmpty(),
            syncedTracking = remote?.syncedTracking,
            savedForYou = remote?.savedForYou,
        )
    }

    fun tasteChanged(local: Backup, incoming: Backup): Boolean {
        val empty = Backup(emptyList())
        // Compare stable revisions, ignoring local row IDs, display titles and retained
        // Drive history. The rest of the taste sections keep their existing comparison.
        fun otherRows(snapshot: Backup) = empty.withTasteFrom(snapshot).copy(
            backupMangaTastes = emptyList(),
            backupCrossSourceMangaLinks = emptyList(),
            backupRatingClears = emptyList(),
            backupGroupUnlinks = emptyList(),
        )
        return DriveTasteMerge.hasPendingRemovals(local, incoming) ||
            DriveTasteMerge.liveRowsDiffer(local, incoming) ||
            otherRows(local) != otherRows(incoming) ||
            local.backupPreferences.filter { it.key in tastePreferences } !=
            incoming.backupPreferences.filter { it.key in tastePreferences }
    }

    private fun Backup.withTasteFrom(source: Backup?): Backup = copy(
        backupRatingClears = source?.backupRatingClears.orEmpty(),
        backupGroupUnlinks = source?.backupGroupUnlinks.orEmpty(),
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

    // Only descend through explicitly reviewed message fields. A length prefix alone cannot
    // distinguish a message from a string, packed numbers, memo bytes or a preference envelope.
    private class Message(schema: SerialDescriptor, vararg children: Pair<Int, Message>) {
        private val fields = (0 until schema.elementsCount).map { index ->
            schema.getElementAnnotations(index).filterIsInstance<ProtoNumber>().single().number
        }.toSet()
        private val nested = children.toMap()

        fun child(number: Int): Message? {
            require(number in fields) { "Unsupported nested sync field" }
            return nested[number]
        }
    }

    private val mangaMessage by lazy {
        Message(
            BackupManga.serializer().descriptor,
            16 to Message(BackupChapter.serializer().descriptor),
            18 to Message(BackupTracking.serializer().descriptor),
            104 to Message(BackupHistory.serializer().descriptor),
            600 to Message(BackupMergedMangaReference.serializer().descriptor),
            601 to Message(
                BackupFlatMetadata.serializer().descriptor,
                1 to Message(BackupSearchMetadata.serializer().descriptor),
                2 to Message(BackupSearchTag.serializer().descriptor),
                3 to Message(BackupSearchTitle.serializer().descriptor),
            ),
        )
    }

    // The serializer skips unknown fields. Validate the original bytes before any merge/write.
    fun decodeRemote(protoBuf: ProtoBuf, bytes: ByteArray): Backup {
        require(bytes.isNotEmpty()) { "Empty remote sync backup" }
        var offset = 0
        fun readVarint(end: Int): Long {
            var value = 0L
            repeat(5) { index ->
                require(offset < end) { "Truncated remote sync backup" }
                val byte = bytes[offset++].toInt() and 0xff
                value = value or ((byte and 0x7f).toLong() shl (index * 7))
                if (byte and 0x80 == 0) return value
            }
            error("Invalid remote sync field length or tag")
        }

        fun skipScalar(end: Int) {
            // Negative integers and full-width source IDs can occupy ten bytes.
            repeat(10) {
                require(offset < end) { "Truncated sync integer" }
                if (bytes[offset++].toInt() >= 0) return
            }
            error("Invalid sync integer")
        }

        fun readEnd(end: Int): Int {
            val size = readVarint(end)
            require(size <= end - offset) { "Truncated remote sync section" }
            return offset + size.toInt()
        }

        fun scan(message: Message, end: Int) {
            while (offset < end) {
                val tag = readVarint(end)
                require((tag ushr 3) in 1L..0x1fffffffL) { "Invalid nested sync tag" }
                val child = message.child((tag ushr 3).toInt())
                val wire = (tag and 7L).toInt()
                require(child == null || wire == 2) { "Invalid nested sync message" }
                when (wire) {
                    0 -> skipScalar(end)
                    1, 5 -> {
                        val width = if (wire == 1) 8 else 4
                        require(width <= end - offset) { "Truncated fixed-width sync field" }
                        offset += width
                    }
                    2 -> {
                        val next = readEnd(end)
                        if (child == null) offset = next else scan(child, next)
                    }
                    else -> error("Unsupported nested sync wire type")
                }
            }
        }

        val optionalFields = mutableSetOf<Long>()
        while (offset < bytes.size) {
            val tag = readVarint(bytes.size)
            require((tag ushr 3) <= Int.MAX_VALUE && (tag and 7L) == 2L && (tag ushr 3).toInt() in supportedFields) {
                "Unsupported remote sync section"
            }
            val end = readEnd(bytes.size)
            val field = tag ushr 3
            if (field == 638L || field == 639L) {
                val limit = if (field == 638L) 12_000_000 else 4_000_000
                require(optionalFields.add(field) && end - offset in 1..limit) { "Invalid optional sync section" }
            }
            if ((tag ushr 3) == 1L) scan(mangaMessage, end) else offset = end
        }
        return protoBuf.decodeFromByteArray(Backup.serializer(), bytes)
    }
}
