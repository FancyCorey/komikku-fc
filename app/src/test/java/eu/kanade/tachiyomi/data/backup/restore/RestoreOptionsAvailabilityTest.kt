package eu.kanade.tachiyomi.data.backup.restore

import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupFeed
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSeenMangaKey
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RestoreOptionsAvailabilityTest {
    private fun availableAfterDecode(backup: Backup): RestoreOptions {
        val bytes = ProtoBuf.encodeToByteArray(Backup.serializer(), backup)
        return RestoreOptions.availableIn(ProtoBuf.decodeFromByteArray(Backup.serializer(), bytes))
    }

    @Test
    fun `exposure-only taste backup offers just Taste profile and preserves an explicit opt out`() {
        val available = availableAfterDecode(Backup(backupManga = emptyList(), backupSeenMangaKeys = listOf(BackupSeenMangaKey("seen"))))
        assertArrayEquals(booleanArrayOf(false, false, false, false, false, false, true, false), available.asBooleanArray())
        assertTrue(RestoreOptions().restrictTo(available).canRestore())
        assertFalse(RestoreOptions(tasteProfile = false).restrictTo(available).canRestore())
    }

    @Test
    fun `legacy nonfavorite manga and categories remain available without fork fields`() {
        val available = availableAfterDecode(
            Backup(
                backupManga = listOf(BackupManga(source = 1, url = "/legacy", favorite = false)),
                backupCategories = listOf(BackupCategory(name = "Legacy category")),
            ),
        )
        assertArrayEquals(booleanArrayOf(true, true, false, false, false, false, false, false), available.asBooleanArray())
        val selected = RestoreOptions.fromBooleanArray(booleanArrayOf(false, true, false, false, false, false))
        assertArrayEquals(booleanArrayOf(false, true, false, false, false, false, false, false), selected.restrictTo(available).asBooleanArray())
    }

    @Test
    fun `empty wrappers do not count but a feed and an explicit empty setting value do`() {
        val emptySource = BackupSourcePreferences("empty", emptyList())
        val available = availableAfterDecode(Backup(backupManga = emptyList(), backupSourcePreferences = listOf(emptySource)))
        assertFalse(available.canRestore())

        val setting = BackupPreference("stored", StringSetPreferenceValue(emptySet()))
        val nonEmpty = availableAfterDecode(
            Backup(
                backupManga = emptyList(),
                backupPreferences = listOf(setting),
                backupSourcePreferences = listOf(emptySource, BackupSourcePreferences("present", listOf(setting))),
                backupFeeds = listOf(BackupFeed(source = 1)),
            ),
        )
        assertArrayEquals(booleanArrayOf(false, false, true, false, true, true, false, false), nonEmpty.asBooleanArray())
    }
}
