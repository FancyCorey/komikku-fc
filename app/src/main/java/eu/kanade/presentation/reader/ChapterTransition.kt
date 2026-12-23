package eu.kanade.presentation.reader

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.theme.TachiyomiPreviewTheme
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.database.models.toDomainChapter
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderAheadChecker.Coverage
import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import kotlinx.collections.immutable.persistentMapOf
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.service.calculateChapterGap
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.secondaryItemAlpha
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import androidx.compose.ui.res.stringResource as androidStringResource

@Composable
fun ChapterTransition(
    transition: ChapterTransition,
    currChapterDownloaded: Boolean,
    goingToChapterDownloaded: Boolean,
    onAlternateSourceGap: (() -> Unit)? = null,
    // KMK --> v0.8.24: Settings > Reader > Alternate sources
    offerAtGaps: Boolean = true,
    offerAtEnd: Boolean = true,
    // KMK <--
    // KMK v0.8.25: a linked version has a chapter after this one
    nextFromLinkedVersion: NextFromLinkedVersion? = null,
    onNextFromLinkedVersion: (() -> Unit)? = null,
    linkedVersionCoverage: Coverage = Coverage.UNKNOWN,
) {
    val currChapter = transition.from.chapter.toDomainChapter()
    val goingToChapter = transition.to?.chapter?.toDomainChapter()

    ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
        when (transition) {
            is ChapterTransition.Prev -> {
                TransitionText(
                    topLabel = stringResource(MR.strings.transition_previous),
                    topChapter = goingToChapter,
                    topChapterDownloaded = goingToChapterDownloaded,
                    bottomLabel = stringResource(MR.strings.transition_current),
                    bottomChapter = currChapter,
                    bottomChapterDownloaded = currChapterDownloaded,
                    fallbackLabel = stringResource(MR.strings.transition_no_previous),
                    chapterGap = calculateChapterGap(currChapter, goingToChapter),
                    onChapterGapAction = null,
                )
            }
            is ChapterTransition.Next -> {
                TransitionText(
                    topLabel = stringResource(MR.strings.transition_finished),
                    topChapter = currChapter,
                    topChapterDownloaded = currChapterDownloaded,
                    bottomLabel = stringResource(MR.strings.transition_next),
                    bottomChapter = goingToChapter,
                    bottomChapterDownloaded = goingToChapterDownloaded,
                    fallbackLabel = when (linkedVersionCoverage.takeIf { offerAtEnd && goingToChapter == null }) {
                        Coverage.COMPLETE -> androidStringResource(R.string.kmk_reader_end_latest_checked)
                        Coverage.PARTIAL -> androidStringResource(R.string.kmk_reader_end_check_incomplete)
                        else -> stringResource(MR.strings.transition_no_next)
                    },
                    chapterGap = calculateChapterGap(goingToChapter, currChapter),
                    onChapterGapAction = onAlternateSourceGap,
                    offerAtGaps = offerAtGaps,
                    offerAtEnd = offerAtEnd,
                    nextFromLinkedVersion = nextFromLinkedVersion.takeIf { offerAtEnd },
                    onNextFromLinkedVersion = onNextFromLinkedVersion,
                )
            }
        }
    }
}

// KMK v0.8.25 -->
/** A continuation offer. The actual chapter is resolved with any saved mapping when the action is used. */
data class NextFromLinkedVersion(
    val sourceLabel: String?,
    val versionCount: Int,
)
// KMK <--

@Composable
private fun TransitionText(
    topLabel: String,
    topChapter: Chapter?,
    topChapterDownloaded: Boolean,
    bottomLabel: String,
    bottomChapter: Chapter?,
    bottomChapterDownloaded: Boolean,
    fallbackLabel: String,
    chapterGap: Int,
    onChapterGapAction: (() -> Unit)?,
    offerAtGaps: Boolean = true,
    offerAtEnd: Boolean = true,
    nextFromLinkedVersion: NextFromLinkedVersion? = null,
    onNextFromLinkedVersion: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth(),
    ) {
        if (topChapter != null) {
            ChapterText(
                header = topLabel,
                name = topChapter.name,
                scanlator = topChapter.scanlator,
                downloaded = topChapterDownloaded,
            )

            Spacer(Modifier.height(VerticalSpacerSize))
        } else {
            NoChapterNotification(
                text = fallbackLabel,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }

        if (bottomChapter != null) {
            if (chapterGap > 0) {
                ChapterGapWarning(
                    gapCount = chapterGap,
                    onAlternateSourceGap = onChapterGapAction.takeIf { offerAtGaps },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }

            Spacer(Modifier.height(VerticalSpacerSize))

            ChapterText(
                header = bottomLabel,
                name = bottomChapter.name,
                scanlator = bottomChapter.scanlator,
                downloaded = bottomChapterDownloaded,
            )
        } else {
            // KMK -->
            // The primary source genuinely has no further chapter at all (true end-of-source),
            // not merely a numbered gap between two known chapters -- calculateChapterGap()
            // returns 0 whenever either chapter is null, so the ChapterGapWarning branch above is
            // structurally unreachable here regardless of onChapterGapAction. AlternateSourceBridgePolicy
            // already accepts a PRIMARY_MISSING mapping with only a preceding anchor
            // (ReaderViewModel.alternateSourceEntryRequest's followingChapterId is nullable), so the
            // continuity action must still be offered here when the caller supplied one.
            if (nextFromLinkedVersion != null && onNextFromLinkedVersion != null) {
                // KMK v0.8.25: a linked version has the next chapter, so it reads like any next chapter
                NextFromLinkedVersionRow(
                    header = bottomLabel,
                    next = nextFromLinkedVersion,
                    onClick = onNextFromLinkedVersion,
                )
            } else {
                NoChapterNotification(
                    text = fallbackLabel,
                    onAlternateSourceGap = onChapterGapAction.takeIf { offerAtEnd },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
            // KMK <--
        }
    }
}

@Composable
private fun NoChapterNotification(
    text: String,
    modifier: Modifier = Modifier,
    // KMK -->
    onAlternateSourceGap: (() -> Unit)? = null,
    // KMK <--
) {
    OutlinedCard(
        modifier = modifier,
        colors = CardColor,
    ) {
        // KMK -->
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    tint = MaterialTheme.colorScheme.primary,
                    contentDescription = null,
                )

                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            onAlternateSourceGap?.let { action ->
                AlternateSourceGapAction(action, Modifier.align(Alignment.End))
            }
        }
        // KMK <--
    }
}

@Composable
private fun ChapterGapWarning(
    gapCount: Int,
    onAlternateSourceGap: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(
        modifier = modifier,
        colors = CardColor,
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Warning,
                    tint = MaterialTheme.colorScheme.error,
                    contentDescription = null,
                )

                Text(
                    text = pluralStringResource(MR.plurals.missing_chapters_warning, count = gapCount, gapCount),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            onAlternateSourceGap?.let { action ->
                AlternateSourceGapAction(action, Modifier.align(Alignment.End))
            }
        }
    }
}

@Composable
private fun ChapterHeaderText(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
private fun ChapterText(
    header: String,
    name: String,
    scanlator: String?,
    downloaded: Boolean,
) {
    Column {
        ChapterHeaderText(
            text = header,
            modifier = Modifier.padding(bottom = 4.dp),
        )

        Text(
            text = buildAnnotatedString {
                if (downloaded) {
                    appendInlineContent(DOWNLOADED_ICON_ID)
                    append(' ')
                }
                append(name)
            },
            fontSize = 20.sp,
            maxLines = 5,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleLarge,
            inlineContent = persistentMapOf(
                DOWNLOADED_ICON_ID to InlineTextContent(
                    Placeholder(
                        width = 22.sp,
                        height = 22.sp,
                        placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = stringResource(MR.strings.label_downloaded),
                    )
                },
            ),
        )

        scanlator?.let {
            Text(
                text = it,
                modifier = Modifier
                    .secondaryItemAlpha()
                    .padding(top = 2.dp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private val CardColor: CardColors
    @Composable
    get() = CardDefaults.outlinedCardColors(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    )

private val VerticalSpacerSize = 24.dp
private const val DOWNLOADED_ICON_ID = "downloaded"

private fun previewChapter(name: String, scanlator: String, chapterNumber: Double) = Chapter.create().copy(
    id = 0L,
    mangaId = 0L,
    url = "",
    name = name,
    scanlator = scanlator,
    chapterNumber = chapterNumber,
)
private val FakeChapter = previewChapter(
    name = "Vol.1, Ch.1 - Fake Chapter Title",
    scanlator = "Scanlator Name",
    chapterNumber = 1.0,
)
private val FakeGapChapter = previewChapter(
    name = "Vol.5, Ch.44 - Fake Gap Chapter Title",
    scanlator = "Scanlator Name",
    chapterNumber = 44.0,
)
private val FakeChapterLongTitle = previewChapter(
    name = "Vol.1, Ch.0 - The Mundane Musings of a Metafictional Manga: A Chapter About a Chapter, Featuring" +
        " an Absurdly Long Title and a Surprisingly Normal Day in the Lives of Our Heroes, as They Grapple with the " +
        "Daily Challenges of Existence, from Paying Rent to Finding Love, All While Navigating the Strange World of " +
        "Fictional Realities and Reality-Bending Fiction, Where the Fourth Wall is Always in Danger of Being Broken " +
        "and the Line Between Author and Character is Forever Blurred.",
    scanlator = "Long Long Funny Scanlator Sniper Group Name Reborn",
    chapterNumber = 1.0,
)

@PreviewLightDark
@Composable
private fun TransitionTextPreview() {
    TachiyomiPreviewTheme {
        Surface(modifier = Modifier.padding(48.dp)) {
            ChapterTransition(
                transition = ChapterTransition.Next(ReaderChapter(FakeChapter), ReaderChapter(FakeChapter)),
                currChapterDownloaded = false,
                goingToChapterDownloaded = true,
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun TransitionTextLongTitlePreview() {
    TachiyomiPreviewTheme {
        Surface(modifier = Modifier.padding(48.dp)) {
            ChapterTransition(
                transition = ChapterTransition.Next(ReaderChapter(FakeChapterLongTitle), ReaderChapter(FakeChapter)),
                currChapterDownloaded = true,
                goingToChapterDownloaded = true,
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun TransitionTextWithGapPreview() {
    TachiyomiPreviewTheme {
        Surface(modifier = Modifier.padding(48.dp)) {
            ChapterTransition(
                transition = ChapterTransition.Next(ReaderChapter(FakeChapter), ReaderChapter(FakeGapChapter)),
                currChapterDownloaded = true,
                goingToChapterDownloaded = false,
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun TransitionTextNoNextPreview() {
    TachiyomiPreviewTheme {
        Surface(modifier = Modifier.padding(48.dp)) {
            ChapterTransition(
                transition = ChapterTransition.Next(ReaderChapter(FakeChapter), null),
                currChapterDownloaded = true,
                goingToChapterDownloaded = false,
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun TransitionTextNoPreviousPreview() {
    TachiyomiPreviewTheme {
        Surface(modifier = Modifier.padding(48.dp)) {
            ChapterTransition(
                transition = ChapterTransition.Prev(ReaderChapter(FakeChapter), null),
                currChapterDownloaded = true,
                goingToChapterDownloaded = false,
            )
        }
    }
}

// KMK --> v0.8.24
/**
 * The alternate-source offer at the end of a chapter: a one-line explanation, the button, and a one-time explanation the
 * first time it is used, so the reader knows what will happen and how to come back before anything switches.
 */
@Composable
private fun NextFromLinkedVersionRow(
    header: String,
    next: NextFromLinkedVersion,
    onClick: () -> Unit,
) {
    val introSeenPreference = remember { Injekt.get<ReaderPreferences>().alternateSourceIntroSeen() }
    var showIntro by remember { mutableStateOf(false) }
    val detail = if (next.versionCount > 1) {
        stringResource(KMR.strings.alternate_source_reader_sources_count, next.versionCount)
    } else {
        next.sourceLabel
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .keepsTapsFromReader(LocalReaderButtonPress.current)
            .clickable(role = Role.Button) { if (introSeenPreference.get()) onClick() else showIntro = true },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            ChapterText(
                header = header,
                name = stringResource(KMR.strings.alternate_source_reader_continue_title),
                scanlator = detail,
                downloaded = false,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
        )
    }
    if (showIntro) {
        AlternateSourceIntroDialog(
            onDismiss = { showIntro = false },
            onContinue = {
                introSeenPreference.set(true)
                showIntro = false
                onClick()
            },
        )
    }
}

@Composable
private fun AlternateSourceIntroDialog(onDismiss: () -> Unit, onContinue: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { AlternateSourceIntroTitle() },
        text = { Text(stringResource(KMR.strings.alternate_source_intro_message)) },
        confirmButton = {
            TextButton(onClick = onContinue) { Text(stringResource(KMR.strings.alternate_source_intro_continue)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(KMR.strings.alternate_source_intro_not_now)) }
        },
    )
}

@Composable
private fun AlternateSourceGapAction(action: () -> Unit, modifier: Modifier = Modifier) {
    val introSeenPreference = remember {
        Injekt.get<ReaderPreferences>().alternateSourceIntroSeen()
    }
    var showIntro by remember { mutableStateOf(false) }
    Column(modifier = modifier.padding(top = 8.dp), horizontalAlignment = Alignment.End) {
        Text(
            text = stringResource(KMR.strings.alternate_source_gap_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.keepsTapsFromReader(LocalReaderButtonPress.current),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = { if (introSeenPreference.get()) action() else showIntro = true },
                modifier = Modifier.height(48.dp),
            ) {
                Text(stringResource(KMR.strings.alternate_source_reader_gap_action))
            }
            // KMK: the gear opens Settings > Reader > Alternate sources; Back returns to this page
            AlternateSourceSettingsButton()
        }
    }
    if (showIntro) {
        AlertDialog(
            onDismissRequest = { showIntro = false },
            title = { AlternateSourceIntroTitle() },
            text = { Text(stringResource(KMR.strings.alternate_source_intro_message)) },
            confirmButton = {
                TextButton(onClick = {
                    introSeenPreference.set(true)
                    showIntro = false
                    action()
                }) { Text(stringResource(KMR.strings.alternate_source_intro_continue)) }
            },
            dismissButton = {
                TextButton(onClick = { showIntro = false }) {
                    Text(stringResource(KMR.strings.alternate_source_intro_not_now))
                }
            },
        )
    }
}

@Composable
private fun AlternateSourceIntroTitle() {
    val context = LocalContext.current
    eu.kanade.presentation.components.TitleWithSettings(
        title = stringResource(KMR.strings.alternate_source_intro_title),
        settingsDescription = stringResource(KMR.strings.kmk_alternate_source_settings),
        onSettingsClick = { context.openAlternateSourceSettings() },
    )
}

@Composable
private fun AlternateSourceSettingsButton() {
    val context = LocalContext.current
    IconButton(onClick = { context.openAlternateSourceSettings() }) {
        Icon(
            imageVector = Icons.Outlined.Settings,
            contentDescription = stringResource(KMR.strings.kmk_alternate_source_settings),
        )
    }
}

/**
 * Told when a button on this page is pressed and released. The paged reader also reads every tap on the page as
 * page navigation, so without this a tap on a button near an edge would also turn the page.
 */
val LocalReaderButtonPress = staticCompositionLocalOf<((pressed: Boolean) -> Unit)?> { null }

private fun Modifier.keepsTapsFromReader(onPress: ((pressed: Boolean) -> Unit)?): Modifier {
    if (onPress == null) return this
    return pointerInput(onPress) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            onPress(true)
            try {
                waitForUpOrCancellation(PointerEventPass.Initial)
            } finally {
                onPress(false)
            }
        }
    }
}

private fun Context.openAlternateSourceSettings() {
    startActivity(
        eu.kanade.tachiyomi.ui.setting.InContextSettingsActivity.intent(
            this,
            eu.kanade.tachiyomi.ui.setting.InContextSettingsActivity.Target.ALTERNATE_SOURCES,
        ),
    )
}
// KMK <--
