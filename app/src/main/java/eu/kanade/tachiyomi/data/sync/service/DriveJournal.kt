package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.copy
import eu.kanade.tachiyomi.data.backup.models.key
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** One outstanding Drive operation. The caller supplies noBackupFilesDir and already filtered snapshots. */
internal class DriveJournal(root: File) {
    private val directory = File(root, "drive-journal-v1")
    private val index = File(directory, "index.gz")

    @Serializable
    private data class Entry(
        @ProtoNumber(1) val scopeHash: String,
        @ProtoNumber(2) val slot: Int,
    )

    @Serializable
    private data class State(
        @ProtoNumber(1) val baselines: List<Entry> = emptyList(),
        @ProtoNumber(2) val recovery: Int,
        @ProtoNumber(3) val remote: Int = 0,
        @ProtoNumber(4) val pending: Entry? = null,
        @ProtoNumber(5) val token: String = "",
        @ProtoNumber(6) val inputHash: String = "",
        @ProtoNumber(7) val revisionHash: String = "",
        @ProtoNumber(8) val rejected: Boolean = false,
        @ProtoNumber(9) val ancestor: Int = 0,
    )

    private fun State.slots() = buildList {
        addAll(baselines.map { it.slot })
        add(recovery)
        if (remote != 0) add(remote)
        pending?.let { add(it.slot) }
        // After an interrupted sync, the capture taken before it can also be the shared ancestor.
        if (ancestor != 0 && ancestor != recovery) add(ancestor)
    }

    fun baseline(scope: String): Backup? = locked { state ->
        val hash = scope.encodeUtf8().sha256().hex()
        state?.baselines?.firstOrNull { it.scopeHash == hash }?.let { snapshot(it.slot) }
    }

    fun recovery(): Backup? = locked { state -> state?.let { snapshot(it.recovery) } }

    fun remoteRecovery(): Backup? = locked { state ->
        state?.remote?.takeIf { it != 0 }?.let { snapshot(it) }
    }

    // A candidate can be the shared ancestor without being the last completed local
    // restore. In particular, category suppression must only see the latter.
    class Resolution(
        val candidate: Backup,
        val token: String,
        val replay: Boolean,
        val completedCategoryNames: Set<String>,
    )

    private fun String.digest() = encodeUtf8().sha256().hex()

    // Backup contains mutable rows, byte arrays and classes with reference equality.
    // Compare the same protobuf representation used for journal snapshots.
    private fun Backup.digest() = MessageDigest.getInstance("SHA-256")
        .digest(ProtoBuf.encodeToByteArray(Backup.serializer(), this)).toByteString().hex()

    private fun conflict(): Nothing = throw DriveFailure(DriveIssue.CONFLICT)

    // An unfinished first upload may already have made a file that Drive doesn't list yet. An unfinished
    // update had a file, so an empty listing means it was deleted and a new one can take its place.
    fun checkCanCreate() = locked { state -> state.requireNoUnlistedFile() }

    private fun State?.requireNoUnlistedFile() {
        if (this?.pending != null && remote == 0) conflict()
    }

    // A process can stop between two imported books. Replay only when every captured
    // record matches its preimage or accepted replacement after database normalization.
    private fun partialImport(before: Backup, local: Backup, accepted: Backup): Boolean {
        if (local.backupManga.isEmpty()) return false
        // An update can add where a category belongs between the two. A main category is one either way.
        fun sections(backup: Backup) = backup.copy(
            backupManga = emptyList(),
            backupCategories = backup.backupCategories.map { category ->
                category.copy().apply { if (parent.isNullOrEmpty()) parent = null }
            },
        ).digest()
        val current = sections(local)
        if (current != sections(before) && current != sections(accepted)) return false
        fun rows(backup: Backup) = backup.backupManga.associateBy { it.source to it.url }
        val original = rows(before)
        val next = rows(accepted)
        val now = rows(local)
        if (now.size != local.backupManga.size || !now.keys.containsAll(original.keys)) return false
        if (original.size != before.backupManga.size || next.size != accepted.backupManga.size) return false
        // SQLite triggers stamp writes on this device. Keep membership clocks, reader
        // progress, edits, version and tracker data intact and ignore only storage noise.
        fun bytes(row: BackupManga): ByteArray {
            val normalized = row.snapshotRow().apply {
                lastModifiedAt = 0L
                categories = row.categories.sorted()
                tracking = row.tracking.sortedBy { it.syncId }
                history = row.history.sortedBy { it.url }
                chapters = row.chapters.sortedBy { it.url }.map {
                    BackupChapter(
                        url = it.url, name = it.name, scanlator = it.scanlator, read = it.read,
                        bookmark = it.bookmark, lastPageRead = it.lastPageRead, dateFetch = it.dateFetch,
                        dateUpload = it.dateUpload, chapterNumber = it.chapterNumber, sourceOrder = it.sourceOrder,
                        version = it.version, memo = it.memo,
                    )
                }
            }
            return ProtoBuf.encodeToByteArray(BackupManga.serializer(), normalized)
        }
        return now.all { (key, row) ->
            val actual = bytes(row)
            listOfNotNull(original[key], next[key]).any { bytes(it).contentEquals(actual) }
        }
    }

    fun resolve(
        scope: String,
        local: Backup,
        remote: Backup,
        revision: String?,
        verify: (Backup) -> Unit = {},
        merge: (Backup?) -> Backup,
    ): Resolution = locked(mutate = true) { state ->
        val hash = scope.digest()
        // A sync left unfinished under other settings or for another file says nothing about this one.
        val pending = state?.pending?.takeIf { it.scopeHash == hash }
        val completed = state?.baselines?.firstOrNull { it.scopeHash == hash }?.let { snapshot(it.slot) }
        val names = completed?.backupCategories?.mapTo(mutableSetOf()) { it.key }.orEmpty()
        var ancestor = if (pending == null) 0 else state.ancestor
        val inputHash = local.digest()
        val revisionHash = strongDriveRevision(revision).digest()
        if (state != null && pending != null) {
            // Verify both recovery points before allowing any replacement.
            val before = snapshot(state.recovery)
            state.remote.takeIf { it != 0 }?.let { snapshot(it) }
            if (!state.rejected) {
                val candidateHash = snapshot(pending.slot).digest()
                if (remote.digest() == candidateHash) {
                    if (inputHash == state.inputHash || inputHash == candidateHash ||
                        (
                            state.inputHash != candidateHash && before.digest() == state.inputHash &&
                                partialImport(before, local, remote)
                            )
                    ) {
                        // No additional local edits. Finish the accepted restore without
                        // rewriting Drive, rotating recovery, or inferring any deletions.
                        verify(remote)
                        return@locked Resolution(remote, state.token, true, names)
                    }
                    // This device changed after the interrupted sync. If it already held the full
                    // candidate, that is the ancestor. Otherwise use the capture the candidate was made
                    // from, so rows that were never imported can't look like deletions.
                    ancestor = if (state.inputHash == candidateHash) pending.slot else state.recovery
                }
                // Otherwise Drive holds the old file or a newer one, and it's unknown whether the last
                // upload landed. The last completed sync is an ancestor either way, so merge from there.
                // Refusing here would block every later sync.
            }
        }
        val base = if (ancestor == 0) completed else snapshot(ancestor)
        val candidate = merge(base)
        verify(candidate)
        val token = stageAttempt(state, hash, local, remote, candidate, inputHash, revisionHash, ancestor)
        Resolution(candidate, token, false, names)
    }

    /** Only an explicit precondition rejection permits a retry against an unrelated new head. */
    fun rejected(token: String) = locked(mutate = true) { state ->
        if (state == null || state.pending == null || token != state.token || state.remote == 0) conflict()
        publish(state.copy(rejected = true))
    }

    // Stage a new file only once Drive has returned its identity.
    fun prepare(scope: String, local: Backup, remote: Backup?, merged: Backup): String = locked(mutate = true) { old ->
        old.requireNoUnlistedFile()
        stageAttempt(old, scope.digest(), local, remote, merged, local.digest(), "", 0)
    }

    private fun stageAttempt(
        old: State?,
        hash: String,
        local: Backup,
        remote: Backup?,
        merged: Backup,
        inputHash: String,
        revisionHash: String,
        ancestor: Int,
    ): String {
        // Stage in unused slots. A failed write leaves the entire prior generation intact.
        val used = old?.slots().orEmpty().toMutableSet()
        fun stage(backup: Backup): Int {
            val slot = (1..MAX_SLOTS).first { used.add(it) }
            if (!Files.notExists(file(slot).toPath(), NOFOLLOW_LINKS)) throw IOException("Unsafe journal slot")
            write(file(slot), ProtoBuf.encodeToByteArray(Backup.serializer(), backup), MAX_BYTES)
            return slot
        }

        val next = State(
            baselines = old?.baselines.orEmpty(),
            recovery = old?.takeIf { it.pending != null }?.recovery ?: stage(local),
            // A 412 changes the remote preimage. Keep the one this attempt can overwrite.
            remote = remote?.let { stage(it) } ?: 0,
            pending = Entry(hash, stage(merged)),
            token = UUID.randomUUID().toString(),
            inputHash = inputHash,
            revisionHash = revisionHash,
            ancestor = ancestor,
        )
        publish(next)
        return next.token
    }

    /** Call only after verified local application. Replayed or superseded completions are harmless. */
    fun complete(token: String): Boolean = locked(mutate = true) { old ->
        val entry = old?.pending ?: return@locked false
        if (token != old.token || old.rejected) return@locked false
        snapshot(entry.slot) // Reject a missing or damaged candidate before replacing the baseline.
        val others = old.baselines.filterNot { it.scopeHash == entry.scopeHash }
        val baselines = (listOf(entry) + others).take(MAX_BASELINES)
        publish(State(baselines = baselines, recovery = old.recovery, remote = old.remote))
        true
    }

    private fun file(slot: Int) = File(directory, "$slot.pb.gz")

    private fun snapshot(slot: Int): Backup =
        ProtoBuf.decodeFromByteArray(Backup.serializer(), read(file(slot), MAX_BYTES))

    private fun state(): State? {
        if (Files.notExists(index.toPath(), NOFOLLOW_LINKS)) return null
        val state = ProtoBuf.decodeFromByteArray(State.serializer(), read(index, INDEX_BYTES))
        val slots = state.slots()
        if (state.baselines.size > MAX_BASELINES || slots.any { it !in 1..MAX_SLOTS } ||
            slots.distinct().size != slots.size || (state.pending == null) != state.token.isEmpty() ||
            (state.pending == null && (state.rejected || state.ancestor != 0))
        ) {
            throw IOException("Invalid Drive journal index")
        }
        return state
    }

    private fun publish(state: State) {
        write(index, ProtoBuf.encodeToByteArray(State.serializer(), state), INDEX_BYTES)
    }

    private fun read(source: File, limit: Int): ByteArray {
        val maxLength = limit.toLong() + GZIP_OVERHEAD
        if (!Files.isRegularFile(source.toPath(), NOFOLLOW_LINKS) || source.length() !in 18L..maxLength) {
            throw IOException("Invalid Drive journal file")
        }
        // Our writer emits one gzip member. Bound its little-endian ISIZE before allocating,
        // then enforce that exact length and read through EOF to verify the gzip checksum.
        val size = RandomAccessFile(source, "r").use { file ->
            file.seek(file.length() - 4)
            Integer.reverseBytes(file.readInt())
        }
        if (size !in 0..limit) throw IOException("Drive journal snapshot too large")
        return source.inputStream().buffered().use { stream ->
            DataInputStream(GZIPInputStream(stream)).use { input ->
                val bytes = ByteArray(size)
                input.readFully(bytes)
                if (input.read() != -1) throw IOException("Drive journal size mismatch")
                bytes
            }
        }
    }

    private fun write(target: File, bytes: ByteArray, limit: Int) {
        if (bytes.size > limit) throw IOException("Drive journal snapshot too large")
        val temp = File(directory, "writing.tmp")
        if (!temp.createNewFile()) throw IOException("Drive journal staging unavailable")
        temp.outputStream().use { output ->
            GZIPOutputStream(output.buffered()).use { gzip ->
                gzip.write(bytes)
                gzip.finish()
                gzip.flush()
                output.fd.sync()
            }
        }
        if (temp.length() > limit + GZIP_OVERHEAD) throw IOException("Drive journal file too large")
        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    // Never enumerate the caller's directory. Only the reserved journal names are ours.
    private fun discardUnused(state: State?) {
        val keep = state?.slots().orEmpty()
        fun discard(target: File) {
            val path = target.toPath()
            if (Files.isRegularFile(path, NOFOLLOW_LINKS)) Files.deleteIfExists(path)
        }
        discard(File(directory, "writing.tmp"))
        for (slot in 1..MAX_SLOTS) {
            if (slot !in keep) discard(file(slot))
        }
    }

    private fun <T> locked(mutate: Boolean = false, block: (State?) -> T): T = synchronized(lock) {
        Files.createDirectories(directory.toPath())
        if (!Files.isDirectory(directory.toPath(), NOFOLLOW_LINKS)) throw IOException("Invalid journal directory")
        FileChannel.open(File(directory, "journal.lock").toPath(), CREATE, WRITE, NOFOLLOW_LINKS).use { channel ->
            channel.lock().use {
                val current = state()
                discardUnused(current) // Also reclaim staging left by process death.
                try {
                    block(current)
                } finally {
                    if (mutate) {
                        try {
                            discardUnused(state())
                        } catch (_: IOException) {
                            // Retry on next access. Cleanup failure cannot undo a published index.
                        }
                    }
                }
            }
        }
    }

    private companion object {
        val lock = Any()
        const val MAX_BASELINES = 4
        const val MAX_SLOTS = MAX_BASELINES + 6 // Four active slots plus two staged replacements on rebase.
        const val MAX_BYTES = 32 * 1024 * 1024
        const val INDEX_BYTES = 4096
        const val GZIP_OVERHEAD = 64 * 1024
    }
}
