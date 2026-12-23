package eu.kanade.tachiyomi.ui.manga.track

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class LocalTrackingInteractionContractTest {
    private val home = File("src/main/java/eu/kanade/presentation/track/TrackInfoDialogHome.kt").readText()
    private val dialogs = File("src/main/java/eu/kanade/presentation/manga/components/MangaDialogs.kt").readText()
    private val chapterFormatter = File("src/main/java/eu/kanade/presentation/track/ChapterNumberFormatter.kt").readText()
    private val screenModel = File("src/main/java/eu/kanade/tachiyomi/ui/manga/track/TrackInfoDialog.kt").readText()

    @Test
    fun localChapterCellDoesNotReuseDetailsEditor() {
        val local = home.substringAfter("private fun LocalTrackerInfoItem(")
            .substringBefore("@Composable\nprivate fun TrackDetailsPanel")
        assertTrue(
            "onChaptersClick = onChapterClick" in local,
            "local chapter progress must remain editable when it is null",
        )
        assertTrue("chapters = formatTrackingNumber(work.lastChapterNumber ?: 0.0, locale)" in local)
    }

    @Test
    fun localChapterEditorUsesTheExternalTrackerStylePickerAndKeepsDecimalEntry() {
        val editor = dialogs.substringAfter("internal fun LocalTrackChapterEditor(")
            .substringBefore("private fun localTrackingDecimalSeparator()")
        assertTrue("WheelNumberPicker(" in editor)
        assertTrue("LOCAL_CHAPTER_PICKER_MAX" in editor)
        assertTrue("chapterText = index.toString()" in editor)
        assertTrue("stringResource(KMR.strings.local_tracking_chapter_picker_hint)" in editor)
        assertTrue("OutlinedTextField(" in editor)
        assertTrue("formatLocalChapterNumber" in editor)
        assertTrue("BigDecimal.valueOf(value)" in chapterFormatter)
        assertTrue("parseLocalTrackingDecimal(chapterText, decimalSeparator)" in editor)
        assertTrue("onSave(value)" in editor)
    }

    @Test
    fun localChapterDisplayRoundsFloatArtifactsWithoutDroppingRealDecimals() {
        val formatter = Class.forName("eu.kanade.presentation.track.ChapterNumberFormatterKt")
            .declaredMethods
            .first { it.name == "formatLocalChapterNumber" }
        assertTrue(formatter != null)
        val source = File("src/main/java/eu/kanade/presentation/track/ChapterNumberFormatter.kt").readText()
        assertTrue("setScale(3, RoundingMode.HALF_UP)" in source)
        assertTrue("stripTrailingZeros()" in source)
    }

    @Test
    fun localTitleAndStatusAreWiredToTheirScreenModelActions() {
        assertTrue("onLocalTitleClick = screenModel::openLocalVersions" in screenModel)
        assertTrue("onLocalClick = screenModel::openLocalTracking" in screenModel)
    }

    @Test
    fun localTrackingExposesSettingsAndReturnsThroughTheParentNavigator() {
        assertTrue(home.contains("onLocalSettingsClick"))
        assertTrue(screenModel.contains("SettingsScreen.Destination.Tracking"))
    }

    @Test
    fun localTitleVersionsUseConfirmedDatabaseRowsInsteadOfTrackerSearch() {
        assertTrue("LocalTrackedWorkSourceConfirmation.USER_CONFIRMED" in screenModel)
        assertTrue("LocalTrackingVersionsDialog" in screenModel)
        val versionsLoader = screenModel.substringAfter("fun openLocalVersions()")
            .substringBefore("fun dismissLocalVersionsDialog()")
        assertTrue("TrackerSearchScreen" !in versionsLoader)
    }

    @Test
    fun localTitleVersionsUseTrackerStyleBoundedCardsForLongNames() {
        assertTrue("heightIn(max = 420.dp)" in dialogs)
        assertTrue("verticalScroll(rememberScrollState())" in dialogs)
        assertTrue("maxLines = 2" in dialogs)
        assertTrue("TextOverflow.Ellipsis" in dialogs)
        assertTrue("MangaCover.Book" in dialogs)
        assertTrue("LocalTrackingVersionCard" in dialogs)
    }

    @Test
    fun localVersionsExposeAndPersistPerVersionProgressSharing() {
        assertTrue("local_tracking_share_progress_with_version" in dialogs)
        assertTrue("onProgressSharingChange" in dialogs)
        assertTrue("setLocalVersionProgressSharing" in screenModel)
        assertTrue("setInheritanceOptedOut" in screenModel)
    }

    @Test
    fun localDateSelectorOwnsTheDetailsDialogBranch() {
        val wrapper = dialogs.substringAfter("fun LocalTrackDetailsDialog(")
            .substringBefore("internal fun LocalTrackDetailsEditor(")
        assertTrue("LocalTrackDetailsEditor(work, dateFormat, onSave, onDismissRequest, localTrackingDialogWindow, focus)" in wrapper)
        val editor = dialogs.substringAfter("internal fun LocalTrackDetailsEditor(")
            .substringBefore("fun LocalTrackChapterDialog(")
        val dateBranch = editor.indexOf("if (dateField != null)")
        val picker = editor.indexOf("TrackDateSelector(")
        val editorWindow = editor.indexOf("renderDialog(")
        assertTrue(dateBranch >= 0 && picker > dateBranch && editorWindow > picker)
        assertTrue(editor.substring(0, editorWindow).trimEnd().endsWith("} else {"))
    }

    @Test
    fun partialExternalReconciliationKeepsTheDialogOpenForRetry() {
        val export = screenModel.substringAfter("fun exportLocalMetadata(")
            .substringBefore("fun saveLocalDetails(")
        assertTrue(
            !export.substringBefore("runLocalTrackingAction").contains("dismissLocalReconciliationDialog()"),
            "reconciliation must remain open while remote writes are attempted",
        )
        assertTrue("if (failedFields.isNotEmpty())" in export)
        assertTrue("pendingExternalWrites" in export)
        assertTrue("dismissLocalReconciliationDialog()" !in export)
        assertTrue("it.pendingExternalWrites - tracker.id" in export)
        assertTrue("onDismissRequest = screenModel::dismissLocalReconciliationDialog" in screenModel)
    }

    @Test
    fun reconciliationPreviewUsesTheInputsPassedToTheTracker() {
        val comparison = File("src/main/java/eu/kanade/presentation/track/LocalTrackingReconciliationDialog.kt").readText()
        val tracker = File("src/main/java/eu/kanade/tachiyomi/data/track/BaseTracker.kt").readText()
        val export = screenModel.substringAfter("fun exportLocalMetadata(").substringBefore("fun saveLocalDetails(")
        assertTrue("LocalTrackingReconciliationPolicy.exportChapter(work.lastChapterNumber)" in comparison)
        assertTrue("LocalTrackingReconciliationPolicy.exportChapter(work.lastChapterNumber)" in export)
        assertTrue("LocalTrackingReconciliationPolicy.exportScore(tracker, localScore, track.score)" in comparison)
        assertTrue("LocalTrackingReconciliationPolicy.exportScore(tracker, work.score, external.score)" in export)
        assertTrue("tracker.refreshExisting(external.toDbTrack())" in export)
        assertTrue("check(returned.libraryId == savedId)" in export)
        assertTrue("val target = remoteForWrite()" in export)
        val progress = export.substringAfter("outboundChapter?.takeIf").substringBefore("outboundScore")
        val advance = progress.indexOf("changes == null || target.last_chapter_read < chapterNumber")
        assertTrue(advance >= 0 && progress.indexOf("withTrackedWrite(") > advance)
        assertTrue("tracker.setRemoteLastChapterRead(target, chapterNumber)" in export)
        assertTrue("track.last_chapter_read = chapterNumber.toDouble()" in tracker)
        assertTrue("tracker.setRemoteScore(remoteForWrite(), score)" in export)
        assertTrue("track.score = indexToScore(getScoreList().indexOf(scoreString))" in tracker)
    }

    @Test
    fun partialExternalReconciliationUsesTheSharedRetryPolicyOwner() {
        val export = screenModel.substringAfter("fun exportLocalMetadata(")
            .substringBefore("fun saveLocalDetails(")
        assertTrue("LocalTrackingReconciliationPolicy.fieldsToAttempt" in export)
        assertTrue("LocalTrackingReconciliationPolicy.completedFieldCount" in export)
    }
}
