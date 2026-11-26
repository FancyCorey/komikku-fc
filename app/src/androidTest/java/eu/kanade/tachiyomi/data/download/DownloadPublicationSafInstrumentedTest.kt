package eu.kanade.tachiyomi.data.download

import android.content.ContentResolver
import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.testutil.DisposableTestEnvironmentGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.nio.file.FileAlreadyExistsException
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class DownloadPublicationSafInstrumentedTest {
    @Test
    fun publishesThroughLocalDocumentsProvider() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Real SAF publication is opt-in.", args.getString("kmkSafPublication") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(
            "Use the admitted PerfClone API 30 debug app.",
            args.getString("kmkSafProfile") == "KFC_PerfClone_API30" &&
                context.packageName == "app.komikku.dev" && Build.VERSION.SDK_INT == 30 &&
                DisposableTestEnvironmentGuard.isEmulator(),
        )
        val tree = Uri.parse(args.getString("kmkSafTreeUri").orEmpty())
        assumeTrue(
            "Supply the exact existing External Storage tree grant URI.",
            tree.scheme == "content" && tree.authority == "com.android.externalstorage.documents" &&
                tree.pathSegments.size == 2 && DocumentsContract.isTreeUri(tree) &&
                tree.query == null && tree.fragment == null,
        )
        val provider = context.packageManager.resolveContentProvider(requireNotNull(tree.authority), 0)
        assumeTrue(
            "The authority must resolve to Android's installed system storage provider.",
            provider?.packageName == "com.android.externalstorage" &&
                (provider.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
        )
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        assumeTrue(
            "Use a proper subdirectory of primary storage, with a canonical document ID.",
            rootId.startsWith("primary:") &&
                rootId.removePrefix("primary:").split('/').all { it.isNotBlank() && it != "." && it != ".." },
        )
        assumeTrue(
            "The app must already hold this exact persisted read/write grant.",
            context.contentResolver.persistedUriPermissions.any {
                it.uri == tree && it.isReadPermission && it.isWritePermission
            },
        )

        val probe = Probe(context, tree, rootId)
        val root = runCatching { probe.document(rootId) }.getOrNull()
        assumeTrue(
            "The granted local directory must support document creation.",
            root?.mime == Document.MIME_TYPE_DIR && (root.flags and Document.FLAG_DIR_SUPPORTS_CREATE) != 0,
        )
        val baseline = runCatching { probe.children(rootId) }.getOrNull()
        assumeTrue("The provider must support a readable child listing.", baseline != null)
        val baselineChildren = requireNotNull(baseline)
        assumeTrue("The UUID probe name must be unused.", baselineChildren.none { it.name == probe.name || it.id == probe.scratchId })

        var failure: Throwable? = null
        try {
            runBlocking { probe.run() }
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            try {
                probe.cleanup()
            } catch (cleanupError: Throwable) {
                if (failure == null) throw cleanupError
                failure.addSuppressed(cleanupError)
            }
        }
    }

    private data class Row(val id: String, val name: String, val mime: String, val flags: Int) {
        val directory get() = mime == Document.MIME_TYPE_DIR
    }

    private class Probe(context: Context, private val tree: Uri, private val rootId: String) {
        private val resolver: ContentResolver = context.contentResolver
        private val publisher = DownloadPublication(context)
        private val unifile: (Uri) -> UniFile = { requireNotNull(UniFile.fromUri(context, it)) }
        private val owned = mutableMapOf<String, Boolean>()
        val name = "kmk-saf-publication-${UUID.randomUUID()}"
        val scratchId = "$rootId/$name"

        fun document(id: String): Row? = query(uri(id)).singleOrNull()?.takeIf { it.id == id }

        fun children(id: String): List<Row> = query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id))

        suspend fun run() {
            val created = DocumentsContract.createDocument(resolver, uri(rootId), Document.MIME_TYPE_DIR, name)
            check(created != null && created.authority == tree.authority && DocumentsContract.getDocumentId(created) == scratchId) {
                "Provider returned an unsuitable scratch ID. No unverified ID will be removed."
            }
            owned[scratchId] = true
            val scratch = document(scratchId)
            check(scratch?.name == name && scratch.directory && children(scratchId).isEmpty()) {
                "Scratch directory did not meet the exclusive empty-directory contract."
            }
            val parent = unifile(uri(scratchId))
            check(!UniFile.isFileUri(parent.uri) && id(parent) == scratchId)
            for (archive in listOf(false, true)) exercise(parent, archive)
        }

        private suspend fun exercise(parent: UniFile, archive: Boolean) {
            val chapter = if (archive) "archive" else "folder"
            val finalName = finalName(chapter, archive)
            val before = children(scratchId).toSet()
            expectFailure<CancellationException> {
                publisher.publish(parent, chapter, archive) { stage ->
                    rememberStage(stage, archive)
                    val output = if (archive) stage else createPage(stage)
                    output.openOutputStream().use { it.write(PAGE_BYTES, 0, 1) }
                    throw CancellationException("Interrupt the real document stream after one byte")
                }
            }
            check(children(scratchId).toSet() == before) { "Interrupted publication left a staging or final document." }

            var stageId: String? = null
            val result = publisher.publish(parent, chapter, archive) { stage ->
                stageId = rememberStage(stage, archive)
                writeComplete(stage, archive)
                check(children(scratchId).none { it.name == finalName }) { "Final name appeared before writer returned." }
            }
            val publishedId = remember(result, scratchId, finalName, directory = !archive)
            if (!archive) {
                // ExternalStorageProvider constructs path IDs. The same owned page moved with its parent.
                check(owned["${requireNotNull(stageId)}/$PAGE"] == false)
                owned["$publishedId/$PAGE"] = false
            }
            check(children(scratchId).map { it.id }.toSet() == before.map { it.id }.toSet() + publishedId) {
                "Retry did not leave exactly one final artifact."
            }
            val original = storedBytes(publishedId, archive)
            assertPayload(original, archive)
            expectFailure<FileAlreadyExistsException> {
                publisher.publish(parent, chapter, archive) { error("Existing final name must reject before writing.") }
            }
            assertArrayEquals(original, storedBytes(publishedId, archive))

            val lateChapter = "$chapter-conflict"
            val lateName = finalName(lateChapter, archive)
            val lateId = "$scratchId/$lateName"
            var competingOriginal: ByteArray? = null
            expectFailure<FileAlreadyExistsException> {
                publisher.publish(parent, lateChapter, archive) { stage ->
                    rememberStage(stage, archive)
                    writeComplete(stage, archive)
                    val competitor = publisher.createNew(parent, lateName, directory = !archive)
                    remember(competitor, scratchId, lateName, directory = !archive)
                    writeComplete(competitor, archive, CONFLICT_BYTES)
                    competingOriginal = storedBytes(lateId, archive)
                }
            }
            assertArrayEquals(requireNotNull(competingOriginal), storedBytes(lateId, archive))
            check(children(scratchId).map { it.id }.toSet() == before.map { it.id }.toSet() + publishedId + lateId) {
                "Same-name conflict leaked a stage or replaced a final artifact."
            }
        }

        private fun writeComplete(document: UniFile, archive: Boolean, bytes: ByteArray = PAGE_BYTES) {
            if (archive) {
                ZipOutputStream(document.openOutputStream()).use { zip ->
                    zip.putNextEntry(ZipEntry(PAGE))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            } else {
                createPage(document).openOutputStream().use { it.write(bytes) }
            }
        }

        private fun createPage(parent: UniFile): UniFile =
            publisher.createNew(parent, PAGE, directory = false).also { remember(it, id(parent), PAGE, directory = false) }

        private fun storedBytes(id: String, archive: Boolean): ByteArray {
            if (!archive) check(children(id).map { it.id } == listOf("$id/$PAGE"))
            val payloadId = if (archive) id else "$id/$PAGE"
            check(owned[payloadId] == false)
            return requireNotNull(resolver.openInputStream(uri(payloadId))).use { it.readBytes() }
        }

        private fun assertPayload(bytes: ByteArray, archive: Boolean) {
            if (!archive) {
                assertArrayEquals(PAGE_BYTES, bytes)
                return
            }
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                check(zip.nextEntry?.name == PAGE)
                assertArrayEquals(PAGE_BYTES, zip.readBytes())
                check(zip.nextEntry == null)
            }
        }

        private fun rememberStage(stage: UniFile, archive: Boolean): String {
            val leaf = id(stage).substringAfterLast('/')
            check(STAGE_NAME.matches(leaf)) { "Provider returned an unexpected staging identity." }
            return remember(stage, scratchId, leaf, directory = !archive)
        }

        private fun remember(file: UniFile, parent: String, name: String, directory: Boolean): String {
            check(owned[parent] == true && id(file) == "$parent/$name") { "Document is outside the owned path contract." }
            val id = id(file)
            owned[id] = directory
            check(document(id)?.let { it.name == name && it.directory == directory } == true)
            return id
        }

        fun cleanup() {
            if (owned[scratchId] != true) return
            val matches = children(rootId).filter { it.id == scratchId }
            check(matches.size <= 1) { "The provider returned duplicate ownership IDs for $name." }
            val liveScratch = matches.singleOrNull() ?: return
            val clean = removeKnown(liveScratch)
            check(clean && children(rootId).none { it.id == scratchId }) {
                "Cleanup could not be confirmed for $name. Unknown entries were retained."
            }
        }

        private fun removeKnown(row: Row): Boolean {
            if (owned[row.id] != row.directory) return false
            if (row.directory) {
                var allRemoved = true
                for (child in children(row.id)) {
                    if (!removeKnown(child)) allRemoved = false
                }
                if (!allRemoved || children(row.id).isNotEmpty()) return false
            }
            return DocumentsContract.deleteDocument(resolver, uri(row.id))
        }

        private fun query(uri: Uri): List<Row> = requireNotNull(resolver.query(uri, PROJECTION, null, null, null)).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(Row(cursor.getString(0), cursor.getString(1), cursor.getString(2), cursor.getInt(3)))
            }
        }

        private fun uri(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

        private fun id(file: UniFile): String {
            check(file.uri.scheme == "content" && file.uri.authority == tree.authority && !UniFile.isFileUri(file.uri))
            return DocumentsContract.getDocumentId(file.uri)
        }
    }

    private companion object {
        const val PAGE = "001.jpg"
        val PAGE_BYTES = byteArrayOf(21, 34, 55, 89)
        val CONFLICT_BYTES = byteArrayOf(13, 8, 5)
        val STAGE_NAME = Regex("kmk-[0-9a-f-]{36}" + Regex.escape(Downloader.TMP_DIR_SUFFIX))
        val PROJECTION = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS)

        fun finalName(chapter: String, archive: Boolean) = if (archive) "$chapter.cbz" else chapter

        suspend inline fun <reified T : Throwable> expectFailure(crossinline action: suspend () -> Unit) {
            val error = runCatching { action() }.exceptionOrNull()
            if (error !is T) throw AssertionError("Expected ${T::class.java.simpleName}", error)
        }
    }
}
