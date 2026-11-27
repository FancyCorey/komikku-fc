package mihon.core.archive

import android.content.Context
import android.system.ErrnoException
import android.system.Os
import com.hippo.unifile.UniFile
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.ZipFile

private const val ZIP_DIRECTORY_END_SIZE = 22
private const val ZIP_DIRECTORY_HEADER_SIZE = 46
private const val MAX_ZIP_COMMENT_SIZE = 65535
private const val MAX_ZIP_DIRECTORY_SIZE = 1024 * 1024

/** Reads one small plaintext member from a seekable ZIP without extracting or copying the archive. */
fun UniFile.readBoundedPlainZipEntry(
    context: Context,
    name: String,
    maxArchiveBytes: Long,
    maxExpandedBytes: Long,
    maxEntries: Int,
    maxEntryBytes: Int,
    checkActive: () -> Unit,
): ByteArray? {
    checkActive()
    val path = filePath?.takeIf { uri.scheme == "file" }
    if (path != null) {
        val file = File(path)
        val count = RandomAccessFile(file, "r").use { input ->
            readZipDirectoryCount(input.length(), maxArchiveBytes, maxEntries, checkActive) { bytes, offset ->
                input.seek(offset)
                input.readFully(bytes)
            }
        } ?: return null
        return readPlainZipFileEntry(file, name, count, maxExpandedBytes, maxEntryBytes, checkActive)
    }
    return openFileDescriptor(context, "r").use { descriptor ->
        val archiveSize = descriptor.statSize
        // Providers may return a pipe. Leave prior evidence intact if the descriptor is unavailable for seeking.
        if (archiveSize < 0) throw IOException("ZIP has no seekable size")
        val count = readZipDirectoryCount(archiveSize, maxArchiveBytes, maxEntries, checkActive) { bytes, offset ->
            readZipAt(descriptor.fileDescriptor, bytes, offset, checkActive)
        } ?: return null
        checkActive()
        val archive = Archive.readNew()
        try {
            Archive.setCharset(archive, Charsets.UTF_8.name().toByteArray())
            Archive.readSupportFormatZipSeekable(archive)
            Archive.readOpenFd(archive, descriptor.fd, 8192L)

            var entries = 0
            var remaining = maxExpandedBytes
            var result: ByteArray? = null
            while (true) {
                checkActive()
                val entry = Archive.readNextHeader(archive)
                if (entry == 0L) break
                if (++entries > count || ArchiveEntry.isEncrypted(entry) || !ArchiveEntry.sizeIsSet(entry)) return null
                val size = ArchiveEntry.size(entry)
                if (size !in 0L..remaining) return null
                remaining -= size
                val entryName = ArchiveEntry.pathnameUtf8(entry)
                    ?: ArchiveEntry.pathname(entry)?.decodeToString(throwOnInvalidSequence = true)
                    ?: return null
                if (entryName != name) continue
                if (result != null || ArchiveEntry.filetype(entry) != ArchiveEntry.AE_IFREG || size > maxEntryBytes) return null
                result = readEntry(archive, size.toInt(), checkActive) ?: return null
            }
            result.takeIf { entries == count }
        } finally {
            Archive.readFree(archive)
        }
    }
}

private fun readPlainZipFileEntry(
    file: File,
    name: String,
    expectedEntries: Int,
    maxExpandedBytes: Long,
    maxEntryBytes: Int,
    checkActive: () -> Unit,
): ByteArray? = ZipFile(file).use { zip ->
    if (zip.size() != expectedEntries) return null
    var remaining = maxExpandedBytes
    var result: ByteArray? = null
    val entries = zip.entries()
    while (entries.hasMoreElements()) {
        checkActive()
        val entry = entries.nextElement()
        if (entry.size !in 0L..remaining) return null
        remaining -= entry.size
        if (entry.name != name) continue
        if (result != null || entry.isDirectory || entry.size > maxEntryBytes) return null
        val metadata = zip.getInputStream(entry).use {
            val bytes = ByteArray(entry.size.toInt())
            var offset = 0
            while (offset < bytes.size) {
                checkActive()
                val count = it.read(bytes, offset, minOf(bytes.size - offset, 4096))
                if (count <= 0) return null
                offset += count
            }
            checkActive()
            if (it.read() != -1) return null
            bytes
        }
        if (CRC32().apply { update(metadata) }.value != entry.crc) return null
        result = metadata
    }
    result
}

// Bound the index allocation before libarchive opens it. For this small fallback a single-disk
// ZIP32 directory suffices, including ZIP64 local entry fields written by streaming writers.
private fun readZipDirectoryCount(
    archiveSize: Long,
    maxArchiveBytes: Long,
    maxEntries: Int,
    checkActive: () -> Unit,
    readAt: (ByteArray, Long) -> Unit,
): Int? {
    if (archiveSize !in ZIP_DIRECTORY_END_SIZE.toLong()..maxArchiveBytes) return null
    val tail = ByteArray(minOf(archiveSize, (ZIP_DIRECTORY_END_SIZE + MAX_ZIP_COMMENT_SIZE).toLong()).toInt())
    val tailOffset = archiveSize - tail.size
    readAt(tail, tailOffset)
    val end = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
    for (offset in tail.size - ZIP_DIRECTORY_END_SIZE downTo 0) {
        if (end.getInt(offset) != 0x06054b50) continue
        val commentSize = end.getShort(offset + 20).toUShort().toInt()
        if (offset + ZIP_DIRECTORY_END_SIZE + commentSize != tail.size) continue
        if (end.getInt(offset + 4) != 0) return null // Single disk only.
        val entries = end.getShort(offset + 10).toUShort().toInt()
        val directorySize = end.getInt(offset + 12)
        val directoryOffset = end.getInt(offset + 16)
        if (entries !in 1..maxEntries || end.getShort(offset + 8).toUShort().toInt() != entries) return null
        if (directorySize !in (ZIP_DIRECTORY_HEADER_SIZE * entries)..MAX_ZIP_DIRECTORY_SIZE || directoryOffset < 0) return null
        if (directoryOffset.toLong() + directorySize != tailOffset + offset) return null
        val directory = ByteArray(directorySize)
        checkActive()
        readAt(directory, directoryOffset.toLong())
        return entries.takeIf { validateZipDirectory(directory, entries, directoryOffset, checkActive) }
    }
    return null
}

private fun validateZipDirectory(
    bytes: ByteArray,
    entries: Int,
    directoryOffset: Int,
    checkActive: () -> Unit,
): Boolean {
    val directory = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val localOffsets = HashSet<Int>(entries)
    var offset = 0
    repeat(entries) {
        checkActive()
        if (offset > bytes.size - ZIP_DIRECTORY_HEADER_SIZE || directory.getInt(offset) != 0x02014b50) return false
        val flags = directory.getShort(offset + 8).toInt()
        if ((flags and 0x41) != 0 || directory.getShort(offset + 34).toInt() != 0) return false
        val localOffset = directory.getInt(offset + 42)
        // Some ZIP readers coalesce central entries pointing at the same local header.
        if (localOffset !in 0 until directoryOffset || !localOffsets.add(localOffset)) return false
        val nameSize = directory.getShort(offset + 28).toUShort().toInt()
        val extraSize = directory.getShort(offset + 30).toUShort().toInt()
        val commentSize = directory.getShort(offset + 32).toUShort().toInt()
        offset += ZIP_DIRECTORY_HEADER_SIZE + nameSize + extraSize + commentSize
    }
    return offset == bytes.size
}

private fun readZipAt(fd: FileDescriptor, bytes: ByteArray, offset: Long, checkActive: () -> Unit) {
    var bytesRead = 0
    while (bytesRead < bytes.size) {
        checkActive()
        val count = try {
            Os.pread(fd, bytes, bytesRead, bytes.size - bytesRead, offset + bytesRead)
        } catch (e: ErrnoException) {
            throw IOException("Could not read ZIP directory", e)
        }
        if (count == 0) throw IOException("ZIP changed while reading its directory")
        bytesRead += count
    }
}

private fun readEntry(archive: Long, size: Int, checkActive: () -> Unit): ByteArray? {
    val data = ByteArray(size)
    val buffer = ByteBuffer.wrap(data)
    while (buffer.hasRemaining()) {
        checkActive()
        val start = buffer.position()
        buffer.limit(minOf(buffer.capacity(), start + 4096))
        Archive.readData(archive, buffer)
        buffer.limit(buffer.capacity())
        if (buffer.position() == start) return null
    }
    checkActive()
    val extra = ByteBuffer.allocate(1)
    Archive.readData(archive, extra)
    return data.takeIf { extra.position() == 0 }
}
