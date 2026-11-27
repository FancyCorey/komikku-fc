package mihon.core.archive

import android.content.Context
import android.os.ParcelFileDescriptor
import com.hippo.unifile.UniFile

internal fun UniFile.openFileDescriptor(context: Context, mode: String): ParcelFileDescriptor =
    context.contentResolver.openFileDescriptor(uri, mode) ?: error("Failed to open file descriptor: ${filePath ?: uri}")

fun UniFile.archiveReader(context: Context): ArchiveReader {
    var reader: ArchiveReader? = null
    try {
        return openFileDescriptor(context, "r").use { descriptor ->
            ArchiveReader(descriptor).also { reader = it }
        }
    } catch (e: Throwable) {
        reader?.use { throw e }
        throw e
    }
}

fun UniFile.epubReader(context: Context): EpubReader {
    val reader = archiveReader(context)
    return try {
        EpubReader(reader)
    } catch (e: Throwable) {
        reader.use { throw e }
    }
}
