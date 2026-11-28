package exh.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class EvaluationModeFormatterWiringTest {

    @Test
    fun `for you source actions hide confirmation labels and suggested export filenames`() {
        val source = File("src/main/java/exh/recs/BrowsePersonalRecommendationsTab.kt").readText()
        assertTrue(source.contains("val hideSourceNamesForExport = rememberEvaluationModeEnabled()"))
        val sourceExport = source.substringAfter("onLongClickSource = { source ->", "")
            .substringBefore("selectedManga = selectedManga,")
        val filename = sourceExport.substringAfter("val filename = if (hideSourceNamesForExport)", "")
        assertTrue(
            Regex("""^\s*\{\s*"kmk_recommendations\.json"\s*}""").containsMatchIn(filename),
            "the Evaluation Mode picker must receive a generic filename",
        )
        assertTrue(filename.substringAfter("} else {", "").substringBefore("val launched").contains("source.name.lowercase(Locale.ROOT)"))
        assertTrue(sourceExport.contains("exportLauncher.launch(filename)"))
        assertTrue(source.contains("onLongClick = onLongClickSource?.let { handler -> { handler(source) } }"))

        val actions = source.substringAfter("internal fun ForYouSourceFailureActions(", "").substringBefore("\n}")
        assertTrue(actions.contains("val displaySourceName = if (rememberEvaluationModeEnabled()) EvaluationModeFormatter.sourceLabel(source.id) else source.name"))
        assertTrue(actions.contains("rec_source_failure_stopped, displaySourceName"))
        assertTrue(actions.contains("newIntent(context, siteUrl, source.id, displaySourceName)"))
    }

    @Test
    fun `linked version management renders opaque source ids when name hiding is enabled`() {
        val group = File("src/main/java/exh/recs/links/LinkGroupManagementScreen.kt").readText()
        val dialog = File("src/main/java/exh/recs/links/ManageGroupDialog.kt").readText()
        val labels = File("src/main/java/exh/recs/links/ManageGroupLabels.kt").readText()
        assertTrue(dialog.contains("managedEditionLabels("))
        assertTrue(dialog.contains("Text(labels.getValue(key)"))
        assertTrue(labels.contains("val masked = rememberEvaluationModeEnabled()"))
        assertTrue(labels.contains("copy(sourceName = EvaluationModeFormatter.sourceLabel(it.key.source))"))
        assertTrue(labels.contains("if (masked) EvaluationModeFormatter.sourceLabel(edition.key.source) else edition.sourceName"))
        assertTrue(group.contains("val labels = managedEditionLabels(editions)"))
        assertTrue(group.filterNot(Char::isWhitespace).contains("ManageVersionRow(labels.getValue(member.managedEdition().key)"))
        val list = File("src/main/java/exh/recs/links/LinkedVersionListScreen.kt").readText()
        assertTrue(list.contains("val hideSourceNames = exh.util.rememberEvaluationModeEnabled()"))
        assertTrue(list.contains("if (hideSourceNames) {"))
        assertTrue(list.contains("EvaluationModeFormatter.sourceLabel(row.key.source)"))
        assertTrue(list.contains("row.sourceName"))
    }

    @Test
    fun `skipped source diagnostics restart with empty display state when name hiding changes`() {
        val source = File("src/main/java/exh/recs/settings/RecommendationDiagnosticsSection.kt").readText()
        val skippedNames = source.substringAfter("internal fun rememberAutoCheckSkippedSourceNames(", "").substringBefore("\n}")
        assertTrue(skippedNames.contains("val hideSourceNames = exh.util.rememberEvaluationModeEnabled()"))
        assertTrue(
            Regex("""key\(hideSourceNames\)\s*\{\s*produceState\(initialValue = emptyList<String>\(\)\)""").containsMatchIn(skippedNames),
            "toggling name hiding must discard the previous display state",
        )
        assertTrue(skippedNames.contains("SourceAutoRecheckPolicy.effectiveSkippedSourceIds("))
        assertTrue(skippedNames.contains("eligible.filter { it.id in effective }.map { source ->"))
        assertTrue(skippedNames.contains("if (hideSourceNames) exh.util.EvaluationModeFormatter.sourceLabel(source.id) else source.name"))
    }

    @Test
    fun `application startup installs the Android label resolver before dependency setup`() {
        val source = File("src/main/java/eu/kanade/tachiyomi/App.kt").readText()
        val superCall = source.indexOf("super<Application>.onCreate()")
        val resolverInstall = source.indexOf("EvaluationModeFormatter.initialize(this)")
        val dependencySetup = source.indexOf("patchInjekt()")

        assertTrue(superCall >= 0)
        assertTrue(resolverInstall > superCall)
        assertTrue(dependencySetup > resolverInstall)
    }

    @Test
    fun `generic label templates have typed placeholders and only the formatter resolves them`() {
        val resources = File("../i18n-kmk/src/commonMain/moko-resources/base/strings.xml")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(resources)
        val strings = document.getElementsByTagName("string")
        val values = buildMap {
            repeat(strings.length) { index ->
                val node = strings.item(index)
                put(node.attributes.getNamedItem("name").nodeValue, node.textContent)
            }
        }

        assertEquals("Source %1\$s", values["evaluation_mode_source_label"])
        assertEquals("Repo %1\$d", values["evaluation_mode_repo_label"])
        assertEquals("Like Tag %1\$d", values["evaluation_mode_liked_tag_label"])
        assertEquals("Dislike Tag %1\$d", values["evaluation_mode_blocked_tag_label"])

        val directReferences = File("src/main/java")
            .walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().asSequence().mapIndexedNotNull { index, line ->
                    if (GENERIC_LABEL_RESOURCE_NAMES.any(line::contains)) "${file.invariantSeparatorsPath}:${index + 1}" else null
                }
            }
            .toList()

        assertEquals(4, directReferences.size)
        assertTrue(directReferences.all { it.contains("exh/util/EvaluationModeFormatter.kt") })
    }

    private companion object {
        val GENERIC_LABEL_RESOURCE_NAMES = listOf(
            "evaluation_mode_source_label",
            "evaluation_mode_repo_label",
            "evaluation_mode_liked_tag_label",
            "evaluation_mode_blocked_tag_label",
        )
    }
}
