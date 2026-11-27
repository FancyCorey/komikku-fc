package exh.ocr

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class OcrSearchScreenSourceTest {

    @Test
    fun `deep results retain a keyed row and visible validation and indexing controls`() {
        val screen = source("app/src/main/java/exh/ocr/OcrSearchScreen.kt")
        val searchBody = screen.substringAfter("OutlinedTextField(").substringBefore("if (showIndexMaintenance)")
        val beforeResults = searchBody.substringBefore("LazyColumn(")
        val afterResults = searchBody.substringAfter("OcrSearchContent.IDLE -> Unit")

        assertTrue(beforeResults.contains("ocr_checking_result"))
        assertTrue(beforeResults.contains("LiveRegionMode.Polite"))
        assertTrue(searchBody.contains("items(state.results, key = { it.indexedPageId })"))
        assertTrue(afterResults.contains("onCancel = screenModel::cancelIndexing"))
    }

    @Test
    fun `first-run help points to the same action shown beneath the page limit`() {
        val screen = source("app/src/main/java/exh/ocr/OcrSearchScreen.kt")
        val setup = screen.substringAfter("OcrSearchContent.SETUP -> item")
            .substringBefore("OcrSearchContent.SEARCHING -> item")

        assertTrue(setup.contains("ocr_empty_state_no_index, setupAction"))
        assertTrue(setup.contains("Text(setupAction)"))
        assertTrue(setup.indexOf("MaxPagesRow(") in 0 until setup.indexOf("screenModel.requestIndexAll()"))
        assertTrue(screen.substringBefore("OutlinedTextField(").contains("AppBar.OverflowAction("))
    }

    @Test
    fun `ocr error snackbar keeps retry and dismissal actions typed`() {
        val source = source("app/src/main/java/exh/ocr/OcrSearchScreen.kt")
        val errorBlock = source.substringAfter("state.errorKey?.let { key ->")
            .substringBefore("internal enum class OcrSearchContent")

        assertTrue(errorBlock.contains("OcrSearchScreenModel.ErrorAction.RETRY_SEARCH"))
        assertTrue(errorBlock.contains("screenModel::retrySearch"))
        assertTrue(errorBlock.contains("screenModel::clearError"))
        assertTrue(errorBlock.contains("ocrErrorMessageRes(key)"))
        assertTrue(!errorBlock.contains("key.message"))
        assertTrue(!errorBlock.contains("exception.message"))
    }

    private fun source(relativePath: String): String {
        val direct = Path.of(relativePath)
        val fromParent = Path.of("..").resolve(relativePath)
        val path = listOf(direct, fromParent)
            .map(Path::toAbsolutePath)
            .firstOrNull(Files::isRegularFile)
            ?: error("Unable to resolve source file: $relativePath")
        return String(Files.readAllBytes(path), Charsets.UTF_8)
    }
}
