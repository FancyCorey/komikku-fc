package eu.kanade.tachiyomi.data.download

import com.hippo.unifile.UniFile
import kotlinx.coroutines.CancellationException
import nl.adaptivity.xmlutil.serialization.XML
import tachiyomi.core.metadata.comicinfo.COMIC_INFO_FILE
import tachiyomi.core.metadata.comicinfo.ComicInfo
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

private const val MAX_METADATA_BYTES = 64 * 1024
private const val MAX_EXPANDED_ZIP_BYTES = 32 * 1024 * 1024
private const val MAX_ZIP_ENTRIES = 512

/** Only plain CBZ and directory metadata can establish a shared legacy chapter's origin here. */
internal fun readSharedDownloadComicInfo(file: UniFile, xml: XML): ComicInfo? {
    return try {
        val metadata = when {
            file.isDirectory -> file.findFile(COMIC_INFO_FILE)?.openInputStream()?.use {
                it.readBounded(MAX_METADATA_BYTES)
            }
            file.isFile && file.name?.endsWith(".cbz", ignoreCase = true) == true ->
                ZipInputStream(file.openInputStream()).use(::readZipComicInfo)
            else -> null
        } ?: return null
        val contents = metadata.decodeToString(throwOnInvalidSequence = true)
        if ("<!DOCTYPE" in contents || "<!ENTITY" in contents) return null
        xml.decodeFromString(ComicInfo.serializer(), contents)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

private fun readZipComicInfo(zip: ZipInputStream): ByteArray? {
    val buffer = ByteArray(8192)
    var remaining = MAX_EXPANDED_ZIP_BYTES
    var entries = 0
    var result: ByteArray? = null
    while (true) {
        val entry = zip.nextEntry ?: return result
        if (++entries > MAX_ZIP_ENTRIES) return null
        if (!entry.isDirectory && entry.name == COMIC_INFO_FILE) {
            if (result != null) return null
            val metadata = zip.readBounded(minOf(MAX_METADATA_BYTES, remaining)) ?: return null
            result = metadata
            remaining -= metadata.size
        } else {
            // ZipInputStream skips an entry by inflating it. Charge that work against the scan budget.
            while (true) {
                val bytes = zip.read(buffer)
                if (bytes < 0) break
                remaining -= bytes
                if (remaining < 0) return null
            }
        }
    }
}

private fun InputStream.readBounded(limit: Int): ByteArray? {
    val data = ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (true) {
        val bytes = read(buffer)
        if (bytes < 0) return data.toByteArray()
        if (data.size() + bytes > limit) return null
        data.write(buffer, 0, bytes)
    }
}
