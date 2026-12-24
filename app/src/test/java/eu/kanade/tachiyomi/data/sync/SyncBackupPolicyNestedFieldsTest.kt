package eu.kanade.tachiyomi.data.sync

import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupFlatMetadata
import eu.kanade.tachiyomi.data.backup.models.BackupHistory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupMergedMangaReference
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.models.BackupTracking
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.metadata.BackupSearchMetadata
import eu.kanade.tachiyomi.data.backup.models.metadata.BackupSearchTag
import eu.kanade.tachiyomi.data.backup.models.metadata.BackupSearchTitle
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class SyncBackupPolicyNestedFieldsTest {
    private val chapter = BackupChapter(
        url = "/ch/1",
        name = "Chapter 1.5",
        chapterNumber = 1.5f,
        read = true,
        lastPageRead = 12,
        sourceOrder = -1,
        memo = byteArrayOf(-1, 0, 18, 127),
    )
    private val metadata = BackupSearchMetadata("artist", """{"language":"ja"}""", "ja", 2)
    private val tag = BackupSearchTag("genre", "fantasy", 1)
    private val title = BackupSearchTitle("Alternative title", 2)
    private val history = BackupHistory(chapter.url, 1_700_000_000_000L, 3500)
    private val track = BackupTracking(3, 91, lastChapterRead = 1.5f, score = 8.5f, mediaId = 4_000_000_000L)
    private val reference = BackupMergedMangaReference(true, true, 1, 2, false, "/merged", "/m", 7)
    private val manga = ProtoBuf.encodeToByteArray(BackupManga.serializer(), BackupManga(7, "/m"))

    @Test
    fun acceptsProductionMessagesWithoutInspectingOpaqueValuesOrPreferences() {
        val row = BackupManga(
            source = Long.MIN_VALUE,
            url = "/series",
            title = "風",
            genre = listOf("fantasy", "adventure"),
            chapters = listOf(chapter, BackupChapter("/ch/2", "Second")),
            categories = listOf(1L, 300L),
            history = listOf(history),
            tracking = listOf(track),
            viewer_flags = -1,
            memo = byteArrayOf(0, -1, -1, 127),
            mergedMangaReferences = listOf(reference),
            flatMetadata = BackupFlatMetadata(metadata, listOf(tag), listOf(title)),
            customGenre = listOf("custom"),
        )
        val pref = BackupPreference("tags", StringSetPreferenceValue(setOf("a", "b")))
        val backup = Backup(
            backupManga = listOf(row, BackupManga(2, "/other")),
            backupPreferences = listOf(pref),
            backupSourcePreferences = listOf(BackupSourcePreferences("source", listOf(pref))),
        )
        val bytes = ProtoBuf.encodeToByteArray(Backup.serializer(), backup)
        val original = bytes.copyOf()
        val decoded = SyncBackupPolicy.decodeRemote(ProtoBuf, bytes)
        assertArrayEquals(original, bytes)
        val first = decoded.backupManga.first()
        assertEquals(2, decoded.backupManga.size)
        assertEquals(row.flatMetadata, first.flatMetadata)
        assertEquals(row.categories, first.categories)
        assertEquals(row.tracking, first.tracking)
        assertEquals(row.history, first.history)
        assertEquals(row.mergedMangaReferences, first.mergedMangaReferences)
        assertEquals(backup.backupSourcePreferences, decoded.backupSourcePreferences)
        assertEquals(backup.backupPreferences, decoded.backupPreferences)
        assertArrayEquals(row.memo, first.memo)
        assertArrayEquals(chapter.memo, first.chapters.first().memo)
    }

    private fun varint(value: Int): ByteArray {
        val output = ByteArrayOutputStream()
        var rest = value
        while (rest >= 128) {
            output.write((rest and 127) or 128)
            rest = rest ushr 7
        }
        output.write(rest)
        return output.toByteArray()
    }

    private fun message(field: Int, content: ByteArray) =
        varint((field shl 3) or 2) + varint(content.size) + content

    private val future = varint(9000 shl 3) + byteArrayOf(1)

    private fun rejectsFuture(bytes: ByteArray) {
        // Demonstrate that the ordinary decoder would silently accept and discard the field.
        ProtoBuf.decodeFromByteArray(Backup.serializer(), bytes)
        val failure = runCatching { SyncBackupPolicy.decodeRemote(ProtoBuf, bytes) }.exceptionOrNull()
        assertEquals("Unsupported nested sync field", failure?.message)
    }

    @Test
    fun rejectsUnknownFieldsEvenInLaterMangaAndChapters() {
        val encoded = ProtoBuf.encodeToByteArray(BackupChapter.serializer(), chapter)
        rejectsFuture(message(1, manga) + message(1, manga + future))
        rejectsFuture(message(1, manga + message(16, encoded) + message(16, encoded + future)))
        rejectsFuture(message(1, manga + message(9000, byteArrayOf(0, 1))))
    }

    @Test
    fun rejectsUnknownFieldsInReviewedMangaChildren() {
        val search = message(1, ProtoBuf.encodeToByteArray(BackupSearchMetadata.serializer(), metadata))
        fun nested(number: Int, bytes: ByteArray) = rejectsFuture(message(1, manga + message(number, bytes)))
        nested(18, ProtoBuf.encodeToByteArray(BackupTracking.serializer(), track) + future)
        nested(104, ProtoBuf.encodeToByteArray(BackupHistory.serializer(), history) + future)
        nested(600, ProtoBuf.encodeToByteArray(BackupMergedMangaReference.serializer(), reference) + future)
        nested(601, search + future)
        nested(601, message(1, ProtoBuf.encodeToByteArray(BackupSearchMetadata.serializer(), metadata) + future))
        nested(601, search + message(2, ProtoBuf.encodeToByteArray(BackupSearchTag.serializer(), tag) + future))
        nested(601, search + message(3, ProtoBuf.encodeToByteArray(BackupSearchTitle.serializer(), title) + future))
    }

    @Test
    fun nestedReadsCannotConsumeFollowingSiblingBytes() {
        val truncated = listOf(
            byteArrayOf(10, 5, 1),
            byteArrayOf(32, -128),
            byteArrayOf(77, 1, 2, 3),
            byteArrayOf(-128),
        )
        for (bad in truncated) {
            val bytes = message(1, manga + message(16, bad) + message(16, byteArrayOf(10, 1, 65, 18, 1, 66)))
            val failure = runCatching { SyncBackupPolicy.decodeRemote(ProtoBuf, bytes) }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException && failure.message.orEmpty().startsWith("Truncated"))
        }
    }
}
