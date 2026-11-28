package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.util.storage.DiskUtil.NOMEDIA_FILE
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import tachiyomi.core.metadata.comicinfo.COMIC_INFO_FILE
import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.util.UUID

internal class DownloadPublication(private val context: Context) {
    suspend fun publish(
        parent: UniFile,
        chapterName: String,
        archive: Boolean,
        withDestination: (() -> UniFile) -> UniFile = { it() },
        write: suspend (UniFile) -> Unit,
    ): UniFile {
        val finalName = if (archive) "$chapterName.cbz" else chapterName
        val stageName = "kmk-${UUID.randomUUID()}${Downloader.TMP_DIR_SUFFIX}"
        val stage = withDestination {
            checkAvailable(parent, finalName)
            createNew(parent, stageName, directory = !archive)
        }
        try {
            write(stage)
            currentCoroutineContext().ensureActive()
            return withDestination {
                checkAvailable(parent, finalName)
                if (UniFile.isFileUri(parent.uri)) {
                    val target = File(requireNotNull(parent.filePath), finalName)
                    val staged = File(requireNotNull(stage.filePath)).toPath()
                    // Both artifacts are siblings of their destination. Keep the default no-replace move.
                    Files.move(staged, target.toPath())
                    requireNotNull(UniFile.fromFile(target))
                } else {
                    // TreeDocumentFile adopts the URI returned by renameDocument.
                    // A provider may uniquify the requested name even when the rename succeeds.
                    if (!stage.renameTo(finalName) || stage.name != finalName) {
                        throw IOException("Failed to finish downloaded chapter")
                    }
                    stage
                }
            }
        } catch (failure: Throwable) {
            // Only this invocation's exclusive staging document, never an object found by its display name.
            stage.delete()
            throw failure
        }
    }

    private fun checkAvailable(parent: UniFile, name: String) {
        if (parent.findFile(name) != null) throw FileAlreadyExistsException(name)
    }

    fun createNew(parent: UniFile, name: String, directory: Boolean): UniFile {
        val document = if (UniFile.isFileUri(parent.uri)) {
            val path = File(requireNotNull(parent.filePath), name).toPath()
            if (directory) Files.createDirectory(path) else Files.createFile(path)
            requireNotNull(UniFile.fromFile(path.toFile()))
        } else {
            // UniFile.createFile/createDirectory can return an existing child. Request a new document instead.
            val mime = if (directory) {
                DocumentsContract.Document.MIME_TYPE_DIR
            } else {
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', ""))
                    ?: "application/octet-stream"
            }
            val uri = DocumentsContract.createDocument(context.contentResolver, parent.uri, mime, name)
                ?: throw IOException("Failed to create $name")
            UniFile.fromUri(context, uri) ?: throw IOException("Failed to open $name")
        }
        if (document.name != name) {
            document.delete()
            throw IOException("Storage provider changed the name of $name")
        }
        return document
    }

    companion object {
        fun completedFiles(work: UniFile, expectedPages: Int): List<UniFile> {
            val files = work.listFiles()?.filter { it.isFile && it.name?.endsWith(".tmp") == false }
                ?: throw IOException("Failed to list downloaded pages")
            val pages = files.count {
                val name = requireNotNull(it.name)
                name != COMIC_INFO_FILE && name != NOMEDIA_FILE && ("__" !in name || name.endsWith("__001.jpg"))
            }
            if (expectedPages <= 0 || pages != expectedPages) throw IOException("Incomplete downloaded chapter")
            return files
        }
    }
}
