package eu.kanade.tachiyomi.data.sync.service

import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPageBookmark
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
        @ProtoNumber(10) val pendingFileHash: String = "",
        @ProtoNumber(11) val deletingOwnerHash: String = "",
        // Zero refers to the first capture in recovery, including older journals.
        @ProtoNumber(12) val latestLocal: Int = 0,
        @ProtoNumber(13) val beforeAttempt: Int = 0,
        @ProtoNumber(14) val paused: ByteArray? = null,
    )

    // A rejected upload never established a new comparison point on Drive.
    private fun State.retryCapture() = if (rejected) beforeAttempt else latestLocal

    // Changing sync options must neither inherit an unfinished merge nor discard its recovery.
    // Only one other option set for this same file can be paused, never another account or device.
    private fun State.pausedState(): State? = paused?.let {
        ProtoBuf.decodeFromByteArray(State.serializer(), it).also { saved ->
            if (saved.paused != null || saved.pending == null || saved.baselines.isNotEmpty() ||
                saved.pendingFileHash != pendingFileHash
            ) {
                throw IOException("Invalid paused Drive operation")
            }
        }
    }

    private fun State.forScope(scope: String): State {
        if (pending == null || pending.scopeHash == scope.digest()) return this
        if (scope.count { it == '\u0000' } != 3 || pendingFileHash != scope.fileHash() || deletingOwnerHash.isNotEmpty()) conflict()
        val other = pausedState()
        if (other != null && other.pending?.scopeHash != scope.digest()) conflict()
        val saved = copy(baselines = emptyList(), token = "", paused = null)
        val bytes = ProtoBuf.encodeToByteArray(State.serializer(), saved)
        return (other ?: State(recovery = 0, pendingFileHash = pendingFileHash)).copy(
            baselines = baselines,
            token = UUID.randomUUID().toString(),
            paused = bytes,
        )
    }

    private fun State.slots(): List<Int> = buildList {
        pausedState()?.let { addAll(it.slots()) }
        addAll(baselines.map { it.slot })
        if (recovery != 0) add(recovery)
        if (remote != 0) add(remote)
        pending?.let { add(it.slot) }
        // An interrupted import can use the original recovery slot as its merge base.
        if (ancestor != 0 && ancestor != recovery) add(ancestor)
        if (latestLocal != 0) add(latestLocal)
        if (beforeAttempt != 0 && beforeAttempt != ancestor) add(beforeAttempt)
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

    fun checkCanCreate() = locked { state ->
        if (state?.pending != null) conflict()
    }

    // Settings can change before deletion. Bind cleanup to account, device and file.
    private fun String.fileKey() = substringBeforeLast('\u0000')
    private fun String.fileHash() = fileKey().digest()
    private fun String.ownerHash() = fileKey().substringBeforeLast('\u0000').digest()

    // Persist intent first so process death after Drive's response cannot strand the token.
    // The service serializes deletion and sync under the same connection lock.
    fun beginDeletion(scope: String): Boolean = locked(mutate = true) { state ->
        val pending = state?.pending ?: return@locked false
        if (pending.scopeHash != scope.digest() && state.pendingFileHash != scope.fileHash()) return@locked false
        publish(state.copy(pendingFileHash = scope.fileHash(), deletingOwnerHash = scope.ownerHash()))
        true
    }

    fun deleteFile(scope: String, delete: () -> Unit) {
        val marked = beginDeletion(scope)
        // A transport failure can follow a successful delete. Leave intent intact
        // until the next complete lookup identifies the surviving file, if any.
        delete()
        if (marked) reconcileDeletion(scope, null)
    }

    // Only an acknowledged delete or a complete lookup following recorded intent
    // can retire a pending file. Never promote its candidate. Keep both preimages.
    fun reconcileDeletion(ownerScope: String, currentScope: String?) = locked(mutate = true) { state ->
        val pending = state?.pending ?: return@locked
        if (state.deletingOwnerHash != ownerScope.ownerHash()) return@locked
        if (currentScope != null && currentScope.ownerHash() != state.deletingOwnerHash) return@locked
        if (currentScope?.fileHash() == state.pendingFileHash) {
            publish(state.copy(deletingOwnerHash = ""))
        } else {
            val removed = setOfNotNull(pending.scopeHash, state.pausedState()?.pending?.scopeHash)
            publish(State(state.baselines.filterNot { it.scopeHash in removed }, state.recovery, state.remote))
        }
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

    // Compare edits against the last local capture whose upload was not rejected.
    // The pending merge can also contain cloud rows never imported on this device.
    class PendingMarks(
        val hidden: Set<String>,
        val pages: Set<BackupPageBookmark>,
    )

    class Retry(
        val priorLocal: Backup?,
        val pendingBookmarks: Map<Pair<Long, String>, Set<String>> = emptyMap(),
        val pendingMarks: Map<Pair<Long, String>, PendingMarks> = emptyMap(),
    )

    // A crash before PUT leaves a local toggle staged but not yet reflected on Drive.
    // Carry only those differences across retries, without using unapplied imports as a baseline.
    private fun pendingBookmarks(remote: Backup, candidate: Backup): Map<Pair<Long, String>, Set<String>> {
        val rows = remote.backupManga.associateBy { it.source to it.url }
        return buildMap {
            for (row in candidate.backupManga) {
                val key = row.source to row.url
                val old = rows[key]?.chapters?.associate { it.url to it.bookmark } ?: continue
                val changed = row.chapters.mapNotNullTo(mutableSetOf()) { chapter ->
                    chapter.url.takeIf { old[it] == !chapter.bookmark }
                }
                if (changed.isNotEmpty()) put(key, changed)
            }
        }
    }

    private fun pendingMarks(
        remote: Backup,
        candidate: Backup,
    ): Map<Pair<Long, String>, PendingMarks> {
        val rows = remote.backupManga.associateBy { it.source to it.url }
        fun <T> changed(a: List<T>, b: List<T>): Set<T> {
            val left = a.toSet()
            val right = b.toSet()
            return (left - right) + (right - left)
        }

        return buildMap {
            for (row in candidate.backupManga) {
                val key = row.source to row.url
                val old = rows[key] ?: continue
                if (!old.savesChapterMarks || !row.savesChapterMarks) continue

                val hidden = changed(old.hiddenChapters, row.hiddenChapters)
                val pages = changed(old.bookmarkedPages, row.bookmarkedPages)
                if (hidden.isNotEmpty() || pages.isNotEmpty()) {
                    put(key, PendingMarks(hidden, pages))
                }
            }
        }
    }

    fun resolve(
        scope: String,
        local: Backup,
        remote: Backup,
        revision: String?,
        verify: (Backup) -> Unit = {},
        merge: Retry.(Backup?) -> Backup,
    ): Resolution = locked(mutate = true) { current ->
        val state = current?.forScope(scope)
        val hash = scope.digest()
        val pending = state?.pending
        if (pending != null && pending.scopeHash != hash) conflict()
        val completed = state?.baselines?.firstOrNull { it.scopeHash == hash }?.let { snapshot(it.slot) }
        val names = completed?.backupCategories?.mapTo(mutableSetOf()) { it.key }.orEmpty()
        var retry = Retry(null)
        var ancestor = state?.ancestor ?: 0
        val inputHash = local.digest()
        val revisionHash = strongDriveRevision(revision).digest()
        if (state != null && pending != null) {
            // Verify both recovery points before allowing any replacement.
            val original = snapshot(state.recovery)
            val capture = state.retryCapture()
            val before = if (capture == 0) original else snapshot(capture)
            val previousRemote = state.remote.takeIf { it != 0 }?.let { snapshot(it) }
            val sharedHash = remote.digest()
            // A strong revision cannot describe two different bodies.
            if (revisionHash == state.revisionHash && previousRemote?.digest() != sharedHash) conflict()
            val staged = snapshot(pending.slot)
            retry = Retry(
                before,
                previousRemote?.let { pendingBookmarks(it, staged) }.orEmpty(),
                previousRemote?.let { pendingMarks(it, staged) }.orEmpty(),
            )
            if (!state.rejected) {
                val candidateHash = staged.digest()
                if (sharedHash == candidateHash) {
                    if (inputHash == state.inputHash || inputHash == candidateHash ||
                        (
                            state.inputHash != candidateHash && before.digest() == state.inputHash &&
                                partialImport(before, local, remote)
                            )
                    ) {
                        verify(remote)
                        // A replay can observe a completed or partial local import.
                        // Remember what was actually on the device, even without a PUT.
                        if (inputHash != state.inputHash || state !== current) {
                            val slot = stage(local, state.slots().toMutableSet())
                            publish(state.copy(latestLocal = slot, beforeAttempt = 0, inputHash = inputHash))
                        }
                        return@locked Resolution(remote, state.token, true, names)
                    }
                    // Missing rows can be unapplied imports. Only use the uploaded
                    // candidate as a base if the device already held all of it.
                    ancestor = if (state.inputHash == candidateHash) pending.slot else capture.takeIf { it != 0 } ?: state.recovery
                }
                // A different head may include another device's edits. Merge both live
                // captures from the last proven base and verify before replacing the token.
            }
        }
        val base = if (ancestor == 0) completed else snapshot(ancestor)
        val candidate = retry.merge(base)
        verify(candidate)
        val token = stageAttempt(state, scope, local, remote, candidate, inputHash, revisionHash, ancestor)
        Resolution(candidate, token, false, names)
    }

    /** A precondition rejection proves this candidate was never accepted. */
    fun rejected(token: String) = locked(mutate = true) { state ->
        if (state == null || state.pending == null || token != state.token || state.remote == 0) conflict()
        publish(state.copy(rejected = true))
    }

    // Stage a new file only once Drive has returned its identity.
    fun prepare(scope: String, local: Backup, remote: Backup?, merged: Backup): String = locked(mutate = true) { old ->
        if (old?.pending != null) conflict()
        stageAttempt(old, scope, local, remote, merged, local.digest(), "", 0)
    }

    private fun stage(backup: Backup, used: MutableSet<Int>): Int {
        val slot = (1..MAX_SLOTS).first { used.add(it) }
        if (!Files.notExists(file(slot).toPath(), NOFOLLOW_LINKS)) throw IOException("Unsafe journal slot")
        write(file(slot), ProtoBuf.encodeToByteArray(Backup.serializer(), backup), MAX_BYTES)
        return slot
    }

    private fun stageAttempt(
        old: State?,
        scope: String,
        local: Backup,
        remote: Backup?,
        merged: Backup,
        inputHash: String,
        revisionHash: String,
        ancestor: Int,
    ): String {
        // Stage in unused slots. A failed write leaves the entire prior generation intact.
        val used = old?.slots().orEmpty().toMutableSet()
        fun stageInput(backup: Backup) = stage(backup, used)

        // Rotate only after the entire next generation is durable. Never overwrite
        // the first recovery image or infer the local input from merged cloud data.
        val previous = old?.takeIf { it.pending != null }
        val next = State(
            baselines = old?.baselines.orEmpty(),
            recovery = previous?.recovery ?: stageInput(local),
            latestLocal = if (previous == null) 0 else stageInput(local),
            beforeAttempt = previous?.retryCapture() ?: 0,
            // A 412 changes the remote preimage. Keep the one this attempt can overwrite.
            remote = remote?.let { stageInput(it) } ?: 0,
            pending = Entry(scope.digest(), stageInput(merged)),
            pendingFileHash = scope.fileHash(),
            paused = old?.paused,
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
        val paused = old.pausedState()
        publish(
            paused?.copy(baselines = baselines, token = UUID.randomUUID().toString())
                ?: State(baselines = baselines, recovery = old.recovery, remote = old.remote),
        )
        true
    }

    // Numeric names beyond the original ten are not owned by this journal.
    private fun file(slot: Int) = File(directory, if (slot <= 10) "$slot.pb.gz" else "retry-$slot.pb.gz")

    private fun snapshot(slot: Int): Backup =
        ProtoBuf.decodeFromByteArray(Backup.serializer(), read(file(slot), MAX_BYTES))

    private fun state(): State? {
        if (Files.notExists(index.toPath(), NOFOLLOW_LINKS)) return null
        val state = ProtoBuf.decodeFromByteArray(State.serializer(), read(index, INDEX_BYTES))
        val slots = state.slots()
        if (state.recovery == 0 || state.baselines.size > MAX_BASELINES || slots.any { it !in 1..MAX_SLOTS } ||
            slots.distinct().size != slots.size || (state.pending == null) != state.token.isEmpty() ||
            (
                state.pending == null &&
                    (state.rejected || state.ancestor != 0 || state.latestLocal != 0 || state.beforeAttempt != 0)
                )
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
        // Recovery, remote, pending, ancestor, two captures and three staged replacements.
        const val MAX_SLOTS = MAX_BASELINES + 2 * 6 + 3
        const val MAX_BYTES = 32 * 1024 * 1024
        const val INDEX_BYTES = 4096
        const val GZIP_OVERHEAD = 64 * 1024
    }
}
