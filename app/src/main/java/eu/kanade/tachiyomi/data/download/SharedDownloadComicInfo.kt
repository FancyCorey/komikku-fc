package eu.kanade.tachiyomi.data.download

import android.content.Context
import com.hippo.unifile.UniFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import mihon.core.archive.readBoundedPlainZipEntry
import nl.adaptivity.xmlutil.serialization.XML
import tachiyomi.core.metadata.comicinfo.COMIC_INFO_FILE
import tachiyomi.core.metadata.comicinfo.ComicInfo
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

private const val MAX_METADATA_BYTES = 64 * 1024
private const val MAX_EXPANDED_ZIP_BYTES = 32 * 1024 * 1024
private const val MAX_ZIP_ENTRIES = 512
private const val MAX_SEEKABLE_ZIP_BYTES = 40L * 1024 * 1024
private const val STORED_DESCRIPTOR_ERROR = "only DEFLATED entries can have EXT descriptor"

/** Only plain CBZ and directory metadata can establish a shared legacy chapter's origin here. */
internal suspend fun readSharedDownloadComicInfo(context: Context, file: UniFile, xml: XML): ComicInfo? {
    val coroutine = currentCoroutineContext()
    val checkActive: () -> Unit = { coroutine.ensureActive() }
    return try {
        checkActive()
        val metadata = when {
            file.isDirectory -> file.findFile(COMIC_INFO_FILE)?.openInputStream()?.use {
                it.readBounded(MAX_METADATA_BYTES, checkActive)
            }
            file.isFile && file.name?.endsWith(".cbz", ignoreCase = true) == true ->
                readZipComicInfo(context, file, checkActive)
            else -> null
        } ?: return null
        checkActive()
        val contents = metadata.decodeToString(throwOnInvalidSequence = true)
        if ("<!DOCTYPE" in contents || "<!ENTITY" in contents) return null
        xml.decodeFromString(ComicInfo.serializer(), contents)
    } catch (e: CancellationException) {
        throw e
    } catch (_: ZipException) {
        null
    } catch (e: IOException) {
        // An unavailable file does not disprove an existing verified hint.
        throw e
    } catch (e: SecurityException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

internal fun readZipComicInfo(
    context: Context,
    file: UniFile,
    checkActive: () -> Unit,
    zip: ZipInputStream = ZipInputStream(file.openInputStream()),
): ByteArray? {
    try {
        zip.use {
            val buffer = ByteArray(8192)
            var remaining = MAX_EXPANDED_ZIP_BYTES
            var entries = 0
            var result: ByteArray? = null
            while (true) {
                checkActive()
                val entry = zip.nextEntry ?: return result
                if (++entries > MAX_ZIP_ENTRIES) return null
                // Android can return this header but cannot stream its payload without the central sizes.
                if (entry.method == ZipEntry.STORED && entry.size < 0L) break
                if (!entry.isDirectory && entry.name == COMIC_INFO_FILE) {
                    if (result != null) return null
                    val metadata = zip.readBounded(minOf(MAX_METADATA_BYTES, remaining), checkActive) ?: return null
                    result = metadata
                    remaining -= metadata.size
                } else {
                    // ZipInputStream skips an entry by inflating it. Charge that work against the scan budget.
                    while (true) {
                        checkActive()
                        val bytes = zip.read(buffer)
                        if (bytes < 0) break
                        remaining -= bytes
                        if (remaining < 0) return null
                    }
                }
            }
        }
    } catch (e: ZipException) {
        // OpenJDK rejects the same STORED descriptor at getNextEntry().
        if (e.message != STORED_DESCRIPTOR_ERROR) throw e
    }

    checkActive()
    return file.readBoundedPlainZipEntry(
        context,
        COMIC_INFO_FILE,
        MAX_SEEKABLE_ZIP_BYTES,
        MAX_EXPANDED_ZIP_BYTES.toLong(),
        MAX_ZIP_ENTRIES,
        MAX_METADATA_BYTES,
        checkActive,
    )
}

private fun InputStream.readBounded(limit: Int, checkActive: () -> Unit): ByteArray? {
    val data = ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (true) {
        checkActive()
        val bytes = read(buffer)
        if (bytes < 0) return data.toByteArray()
        if (data.size() + bytes > limit) return null
        data.write(buffer, 0, bytes)
    }
}
