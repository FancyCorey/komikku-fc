package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceGroupPrimary
import eu.kanade.tachiyomi.data.backup.models.BackupCrossSourceMangaLink
import eu.kanade.tachiyomi.data.backup.models.BackupGroupUnlink
import eu.kanade.tachiyomi.data.backup.models.BackupMangaTaste
import eu.kanade.tachiyomi.data.backup.models.BackupRatingClear
import eu.kanade.tachiyomi.data.sync.SyncBackupPolicy
import io.kotest.matchers.shouldBe
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Test

class DriveTasteMergeTest {
    private val empty = Backup(emptyList())
    private val rating = BackupMangaTaste(31, -7, "/m", "Example", -2, 100)
    private val member = BackupCrossSourceMangaLink(-7, "/m", "group", "Example", 100)
    private val primary = BackupCrossSourceGroupPrimary("group", -7, "/m", 110)
    private val original = empty.copy(
        backupMangaTastes = listOf(rating),
        backupCrossSourceMangaLinks = listOf(member),
        backupCrossSourceGroupPrimaries = listOf(primary),
    )
    private val cleared = DriveTasteMerge.merge(original, empty, original, original)

    private fun revision(time: Long, value: Int = 1, group: String = "group") = empty.copy(
        backupMangaTastes = listOf(rating.copy(rating = value, updatedAt = time)),
        backupCrossSourceMangaLinks = listOf(member.copy(groupId = group, updatedAt = time)),
    )

    @Test
    fun `offline tablet misses edit then clear and cannot resurrect either predecessor`() {
        val tablet = revision(100)
        val phone = revision(200, 2)
        val edited = DriveTasteMerge.merge(tablet, phone, tablet, phone)
        DriveTasteMerge.hasPendingRemovals(tablet, edited) shouldBe true
        DriveTasteMerge.hasPendingRemovals(phone, edited) shouldBe false
        val removed = DriveTasteMerge.merge(edited, empty, edited, edited)
        removed.backupRatingClears.map { it.updatedAt }.toSet() shouldBe setOf(100L, 200L)
        removed.backupGroupUnlinks.map { it.updatedAt }.toSet() shouldBe setOf(100L, 200L)
        DriveTasteMerge.merge(tablet, tablet, removed, tablet) shouldBe removed
        DriveTasteMerge.merge(null, tablet, removed, tablet) shouldBe removed
        SyncBackupPolicy.tasteChanged(tablet, removed) shouldBe true
        SyncBackupPolicy.tasteChanged(empty, removed) shouldBe false
    }

    @Test
    fun `last-clear-only snapshots cover unchanged ancestors but not fresh or edited rows`() {
        val tablet = revision(100)
        val phone = revision(200, 2)
        val removed = DriveTasteMerge.merge(phone, empty, phone, phone)
        val retired = DriveTasteMerge.merge(tablet, tablet, removed, tablet)
        retired.backupMangaTastes.isEmpty() shouldBe true
        retired.backupCrossSourceMangaLinks.isEmpty() shouldBe true
        DriveTasteMerge.hasPendingRemovals(tablet, retired) shouldBe true
        DriveTasteMerge.merge(tablet, tablet, retired, tablet) shouldBe retired

        val fresh = DriveTasteMerge.merge(null, tablet, removed, tablet)
        DriveTasteMerge.liveRowsDiffer(fresh, tablet) shouldBe false
        val edited = revision(90, -1, "moved")
        val kept = DriveTasteMerge.merge(tablet, edited, removed, edited)
        DriveTasteMerge.liveRowsDiffer(kept, edited) shouldBe false
        DriveTasteMerge.hasPendingRemovals(edited, kept) shouldBe false

        // An acknowledged re-add on a slow clock must not be cleared on the next sync.
        DriveTasteMerge.merge(fresh, tablet, removed, tablet) shouldBe fresh
        val other = revision(100, 1, "elsewhere")
        val result = DriveTasteMerge.merge(other, other, removed, other)
        result.backupCrossSourceMangaLinks shouldBe other.backupCrossSourceMangaLinks
    }

    @Test
    fun `a group move followed by unlink also retires the former group`() {
        val tablet = revision(100)
        val moved = revision(200, 2, "moved")
        val accepted = DriveTasteMerge.merge(tablet, tablet, moved, moved)
        val removed = DriveTasteMerge.merge(accepted, empty, accepted, accepted)
        removed.backupGroupUnlinks.map { it.groupId }.toSet() shouldBe setOf("group", "moved")
        DriveTasteMerge.merge(tablet, tablet, removed, tablet) shouldBe removed
    }

    @Test
    fun `same-clock concurrent edits converge in either order and a one-sided edit wins`() {
        val older = revision(50)
        val a = revision(100, -1, "a")
        val b = revision(100, 2, "b")
        val ab = DriveTasteMerge.merge(older, a, b, a)
        val ba = DriveTasteMerge.merge(older, b, a, b)
        ab shouldBe ba
        DriveTasteMerge.liveRowsDiffer(ab, b) shouldBe false
        DriveTasteMerge.hasPendingRemovals(a, ab) shouldBe true
        DriveTasteMerge.hasPendingRemovals(b, ab) shouldBe false
        DriveTasteMerge.merge(older, a, ab, a) shouldBe ab
        val edited = DriveTasteMerge.merge(b, a, b, b)
        DriveTasteMerge.liveRowsDiffer(edited, a) shouldBe false
        DriveTasteMerge.merge(b, b, a, b) shouldBe edited
        DriveTasteMerge.merge(null, a, b, a) shouldBe DriveTasteMerge.merge(null, b, a, b)
    }

    @Test
    fun `only observed complete local changes generate removal history`() {
        DriveTasteMerge.merge(null, empty, original, original) shouldBe original
        DriveTasteMerge.merge(original, original, empty, original) shouldBe original
        cleared.backupRatingClears shouldBe listOf(BackupRatingClear(-7, "/m", -2, 100))
        cleared.backupGroupUnlinks shouldBe listOf(BackupGroupUnlink(-7, "/m", "group", 100))
        cleared.backupCrossSourceGroupPrimaries.isEmpty() shouldBe true
        DriveTasteMerge.hasPendingChanges(original, empty) shouldBe true
        DriveTasteMerge.hasPendingChanges(cleared, empty) shouldBe false
        SyncBackupPolicy.tasteChanged(original, cleared) shouldBe true
        SyncBackupPolicy.tasteChanged(empty, cleared) shouldBe false
    }

    @Test
    fun `an offline replica cannot replay cleared revisions using a different row id`() {
        val stale = original.copy(backupMangaTastes = listOf(rating.copy(mangaId = 99)))
        DriveTasteMerge.hasPendingChanges(original, stale) shouldBe false
        SyncBackupPolicy.tasteChanged(original, stale) shouldBe false
        DriveTasteMerge.merge(null, stale, cleared, stale) shouldBe cleared
        DriveTasteMerge.merge(cleared, empty, stale, stale) shouldBe cleared
        DriveTasteMerge.merge(original, empty, cleared, cleared) shouldBe cleared
        DriveTasteMerge.hasPendingRemovals(stale, cleared) shouldBe true
        DriveTasteMerge.hasPendingRemovals(empty, cleared) shouldBe false
    }

    @Test
    fun `a concurrent edit survives even when the timestamp merge chose the removed row`() {
        val changed = empty.copy(
            backupMangaTastes = listOf(rating.copy(rating = 2, updatedAt = 90)),
            backupCrossSourceMangaLinks = listOf(member.copy(groupId = "different", updatedAt = 90)),
        )
        val result = DriveTasteMerge.merge(original, changed, cleared, original)
        result.backupMangaTastes shouldBe changed.backupMangaTastes
        result.backupCrossSourceMangaLinks shouldBe changed.backupCrossSourceMangaLinks
        result.backupCrossSourceGroupPrimaries.isEmpty() shouldBe true
        DriveTasteMerge.hasPendingRemovals(changed, result) shouldBe false
    }

    @Test
    fun `newer re-adds and unrelated sources survive history and preserve ordinary sections`() {
        val live = original.copy(
            backupMangaTastes = listOf(rating.copy(updatedAt = 101), rating.copy(source = 8)),
            backupCrossSourceMangaLinks = listOf(member.copy(updatedAt = 101), member.copy(source = 8)),
            backupCategories = listOf(BackupCategory(name = "Keep", order = 1)),
        )
        DriveTasteMerge.merge(null, live, cleared, live) shouldBe live.copy(
            backupRatingClears = cleared.backupRatingClears,
            backupGroupUnlinks = cleared.backupGroupUnlinks,
        )
    }

    @Test
    fun `unlink removes only its own member and preserves a different primary`() {
        val other = member.copy(source = 8)
        val both = original.copy(
            backupCrossSourceMangaLinks = listOf(member, other),
            backupCrossSourceGroupPrimaries = listOf(primary.copy(source = 8)),
        )
        val remaining = both.copy(backupCrossSourceMangaLinks = listOf(other))
        val result = DriveTasteMerge.merge(both, remaining, both, both)
        result.backupCrossSourceMangaLinks shouldBe listOf(other)
        result.backupCrossSourceGroupPrimaries shouldBe both.backupCrossSourceGroupPrimaries
        result.backupRatingClears.isEmpty() shouldBe true
        SyncBackupPolicy.tasteChanged(both, result) shouldBe true
        SyncBackupPolicy.tasteChanged(remaining, result) shouldBe false
    }

    @Test
    fun `unsupported ambiguous and invalid rows cannot authorize removals`() {
        val ambiguous = original.copy(
            backupMangaTastes = listOf(rating.copy(rating = 50), rating.copy(source = 0)),
            backupCrossSourceMangaLinks = listOf(member, member.copy(groupId = "other")),
        )
        DriveTasteMerge.merge(ambiguous, empty, original, original) shouldBe original
        val malformed = cleared.copy(
            backupRatingClears = listOf(BackupRatingClear(-7, "/m", 0, 100)),
            backupGroupUnlinks = listOf(BackupGroupUnlink(-7, "/m", "", 100)),
        )
        DriveTasteMerge.hasPendingRemovals(original, malformed) shouldBe false
    }

    @Test
    fun `disabled taste keeps remote history private and round trips optional sections`() {
        val bytes = ProtoBuf.encodeToByteArray(Backup.serializer(), cleared)
        SyncBackupPolicy.decodeRemote(ProtoBuf, bytes) shouldBe cleared
        SyncBackupPolicy.outgoing(cleared, false) shouldBe empty
        SyncBackupPolicy.withRemoteSections(empty, cleared, null, false) shouldBe cleared
        SyncBackupPolicy.forRestore(cleared, false) shouldBe empty
        SyncBackupPolicy.forRestore(cleared, true, restoreOrdinary = false) shouldBe cleared
    }
}
