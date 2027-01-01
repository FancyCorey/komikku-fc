package eu.kanade.tachiyomi.data.download

import android.app.Application
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.IntentFilter
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.test.core.app.ApplicationProvider
import com.hippo.unifile.UniFile
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** One question per folder must find what asking about each file finds. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class FolderListingTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var storage: Storage
    private lateinit var folder: UniFile

    @Before
    fun setup() {
        storage = Robolectric.buildContentProvider(Storage::class.java).create(AUTHORITY).get()
        val component = ComponentName(context, Storage::class.java)
        shadowOf(context.packageManager).apply {
            addOrUpdateProvider(
                ProviderInfo().apply {
                    packageName = component.packageName
                    name = component.className
                    authority = AUTHORITY
                    applicationInfo = context.applicationInfo
                },
            )
            addIntentFilterForProvider(component, IntentFilter(DocumentsContract.PROVIDER_INTERFACE))
        }
        val tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root")
        folder = checkNotNull(UniFile.fromUri(context, DocumentsContract.buildDocumentUriUsingTree(tree, "root")))
        folder.javaClass.simpleName shouldBe "TreeDocumentFile"
    }

    private fun oneByOne() = folder.listFiles().orEmpty().mapNotNull { file -> file.name?.let(file::chapterIndexName) }.toSet()

    @Test
    fun `chapters are found with one question`(): Unit = runBlocking {
        storage.files = listOf(
            "Chapter 1" to Document.MIME_TYPE_DIR,
            "Chapter 2.cbz" to "application/x-cbz",
            "Chapter 3.cbz" to Document.MIME_TYPE_DIR,
            "Chapter 4_tmp" to Document.MIME_TYPE_DIR,
            "Chapter 5.cbz" to "",
            "Chapter 6.cbz" to null,
            "cover.jpg" to "image/jpeg",
        )
        val expected = oneByOne()
        storage.questions = 0
        folder.listChapterNames(context) shouldBe expected
        storage.questions shouldBe 1
        expected shouldContainExactlyInAnyOrder setOf("Chapter 1", "Chapter 2", "Chapter 3.cbz")
    }

    @Test
    fun `a large folder takes no more questions than a small one`(): Unit = runBlocking {
        storage.files = (1..500).map { "Title $it" to Document.MIME_TYPE_DIR } + ("notes.txt" to "text/plain")
        folder.listFolders(context).size shouldBe 500
        (storage.questions <= 3) shouldBe true
    }

    @Test
    fun `a failed, unfinished or refused listing asks about each file`(): Unit = runBlocking {
        storage.files = listOf("Chapter 1" to Document.MIME_TYPE_DIR, "Chapter 2.cbz" to "application/x-cbz")
        for (problem in Problem.entries) {
            storage.problem = problem
            folder.listAtOnce(context) shouldBe null
            folder.listChapterNames(context) shouldBe setOf("Chapter 1", "Chapter 2")
            folder.listFolders(context).map { it.name } shouldBe listOf("Chapter 1")
        }
    }

    @Test
    fun `an incomplete provider result must not replace the download index`(): Unit = runBlocking {
        for (problem in Problem.entries) {
            storage.problem = problem
            runCatching { folder.listChapterNames(context, requireComplete = true) }.isFailure shouldBe true
            runCatching { folder.listFolders(context, requireComplete = true) }.isFailure shouldBe true
        }
    }

    @Test
    fun `a malformed row cannot turn a complete index into a partial one`(): Unit = runBlocking {
        for (row in listOf("" to Document.MIME_TYPE_DIR, "Chapter.cbz" to null)) {
            storage.files = listOf(row)
            runCatching { folder.listChapterNames(context, requireComplete = true) }.isFailure shouldBe true
        }
    }

    @Test
    fun `the same name twice is asked about separately`() {
        storage.files = listOf("Title" to "text/plain", "Title" to Document.MIME_TYPE_DIR)
        folder.listFolders(context).map { DocumentsContract.getDocumentId(it.uri) } shouldBe listOf("root/1")
    }

    @Test
    fun `a pending storage listing can finish without restarting the whole scan`() = runTest {
        storage.files = listOf("Chapter 1.cbz" to "application/x-cbz")
        storage.problem = Problem.LOADING
        storage.questions = 0
        val names = awaitFolderListing {
            if (storage.questions == 2) storage.problem = null
            folder.listChapterNames(context, requireComplete = true)
        }
        names shouldBe setOf("Chapter 1")
        storage.questions shouldBe 3
    }

    @Test
    fun `a stuck provider has a retry limit and permanent errors are not retried`() = runTest {
        for (problem in listOf(Problem.LOADING, Problem.ERROR, Problem.FAILED)) {
            storage.problem = problem
            storage.questions = 0
            runCatching {
                awaitFolderListing { folder.listChapterNames(context, requireComplete = true) }
            }.isFailure shouldBe true
            storage.questions shouldBe (if (problem == Problem.LOADING) 4 else 1)
        }
    }

    enum class Problem { FAILED, NOTHING, LOADING, ERROR }

    class Storage : ContentProvider() {
        var files = emptyList<Pair<String, String?>>()
        var problem: Problem? = null
        var questions = 0

        override fun query(uri: Uri, projection: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? {
            questions++
            val columns = checkNotNull(projection)
            val listing = uri.lastPathSegment == "children"
            // Only the listing that asks for the kinds goes wrong
            if (listing && Document.COLUMN_MIME_TYPE in columns) {
                if (problem == Problem.FAILED) throw IllegalStateException("storage")
                if (problem == Problem.NOTHING) return null
            }
            val cursor = MatrixCursor(columns)
            val shown = if (listing) files.indices.toList() else listOf(DocumentsContract.getDocumentId(uri).substringAfter("root/", "-1").toInt())
            for (index in shown) {
                val (name, type) = files.getOrNull(index) ?: ("root" to Document.MIME_TYPE_DIR)
                cursor.addRow(
                    columns.map {
                        when (it) {
                            Document.COLUMN_DOCUMENT_ID -> if (index < 0) "root" else "root/$index"
                            Document.COLUMN_DISPLAY_NAME -> name
                            Document.COLUMN_MIME_TYPE -> type
                            else -> null
                        }
                    },
                )
            }
            if (listing && Document.COLUMN_MIME_TYPE in columns) {
                cursor.extras = Bundle().apply {
                    if (problem == Problem.LOADING) putBoolean(DocumentsContract.EXTRA_LOADING, true)
                    if (problem == Problem.ERROR) putString(DocumentsContract.EXTRA_ERROR, "storage")
                }
            }
            return cursor
        }

        override fun onCreate() = true
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    }

    private companion object {
        const val AUTHORITY = "test.storage"
    }
}
