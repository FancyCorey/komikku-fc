package eu.kanade.tachiyomi.ui.reader.viewer

import android.content.Context
import android.util.AttributeSet
import androidx.annotation.ColorInt
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.AbstractComposeView
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.reader.ChapterTransition
import eu.kanade.presentation.reader.NextFromLinkedVersion
import eu.kanade.presentation.theme.TachiyomiTheme
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.ui.reader.ReaderViewModel
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderAheadChecker
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderAheadPolicy
import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import tachiyomi.domain.manga.model.Manga
import tachiyomi.source.local.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class ReaderTransitionView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    // KMK -->
    @ColorInt private val seedColor: Int? = null,
    // KMK <--
) :
    AbstractComposeView(context, attrs) {

    private var data: Data? by mutableStateOf(null)

    // KMK v0.8.25 -->
    private var linkedVersionAhead: LinkedVersionAhead? by mutableStateOf(null)
    private var linkedVersionCoverage by mutableStateOf(AlternateSourceReaderAheadChecker.Coverage.UNKNOWN)
    private var linkedVersionAheadJob: Job? = null

    /**
     * On the last chapter, asks the confirmed linked versions what they have after it and shows the answer as the Next row when
     * there is one. Until it answers, or when nothing is ahead, the end screen is what it always was.
     */
    fun observeLinkedVersionsAhead(scope: CoroutineScope, viewModel: ReaderViewModel, transition: ChapterTransition) {
        linkedVersionAheadJob?.cancel()
        linkedVersionAhead = null
        linkedVersionCoverage = AlternateSourceReaderAheadChecker.Coverage.UNKNOWN
        val finishedId = (transition as? ChapterTransition.Next)
            ?.takeIf { it.to == null }
            ?.from?.chapter?.id
            ?: return
        viewModel.checkLinkedVersionsAhead(finishedId)
        linkedVersionAheadJob = scope.launch {
            viewModel.linkedVersionsAhead.collect { state ->
                val matchingState = state?.takeIf { it.finishedChapterId == finishedId }
                linkedVersionCoverage = matchingState?.report?.coverage ?: AlternateSourceReaderAheadChecker.Coverage.UNKNOWN
                linkedVersionAhead = matchingState?.let { answered ->
                    when (val offer = answered.report.offer) {
                        AlternateSourceReaderAheadPolicy.Offer.None -> null
                        is AlternateSourceReaderAheadPolicy.Offer.One -> LinkedVersionAhead(
                            next = NextFromLinkedVersion(
                                sourceLabel = answered.report.candidatesByKey[offer.ahead.key]
                                    ?.let(viewModel::linkedVersionLabel),
                                versionCount = 1,
                            ),
                            open = { viewModel.openLinkedVersionsAhead(finishedId, offer.ahead.key) },
                        )
                        is AlternateSourceReaderAheadPolicy.Offer.Several -> LinkedVersionAhead(
                            next = NextFromLinkedVersion(
                                sourceLabel = null,
                                versionCount = offer.versions.size,
                            ),
                            open = { viewModel.openLinkedVersionsAhead(finishedId, null) },
                        )
                    }
                }
            }
        }
    }

    override fun onDetachedFromWindow() {
        linkedVersionAheadJob?.cancel()
        super.onDetachedFromWindow()
    }

    private class LinkedVersionAhead(val next: NextFromLinkedVersion, val open: () -> Unit)
    // KMK <--

    init {
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    }

    // KMK -->
    /** Told when a button on this page is pressed and released; see [eu.kanade.presentation.reader.LocalReaderButtonPress]. */
    var onButtonPress: ((pressed: Boolean) -> Unit)? = null
    // KMK <--

    fun bind(
        transition: ChapterTransition,
        downloadManager: DownloadManager,
        manga: Manga?,
        onAlternateSourceGap: ((Long, Long?) -> Unit)? = null,
    ) {
        data = if (manga != null) {
            Data(
                transition = transition,
                currChapterDownloaded = transition.from.pageLoader?.isLocal == true,
                goingToChapterDownloaded = manga.isLocal() ||
                    transition.to?.chapter?.let { goingToChapter ->
                        downloadManager.isChapterDownloaded(
                            chapterName = goingToChapter.name,
                            chapterScanlator = goingToChapter.scanlator,
                            chapterUrl = goingToChapter.url,
                            mangaTitle = /* SY --> */ manga.ogTitle, /* SY <-- */
                            sourceId = manga.source,
                            mangaId = manga.id,
                            skipCache = true,
                        )
                    } ?: false,
                onAlternateSourceGap = if (transition is ChapterTransition.Next) {
                    val precedingId = transition.from.chapter.id
                    val followingId = transition.to?.chapter?.id
                    if (precedingId != null && onAlternateSourceGap != null) {
                        { onAlternateSourceGap(precedingId, followingId) }
                    } else {
                        null
                    }
                } else {
                    null
                },
            )
        } else {
            null
        }
    }

    @Composable
    override fun Content() {
        data?.let {
            // KMK -->
            val uiPreferences = Injekt.get<UiPreferences>()
            val themeCoverBased = uiPreferences.themeCoverBased.get()
            // KMK <--
            TachiyomiTheme(
                // KMK -->
                seedColor = seedColor?.let { Color(seedColor) }.takeIf { themeCoverBased },
                // KMK <--
            ) {
                CompositionLocalProvider(
                    LocalTextStyle provides MaterialTheme.typography.bodySmall,
                    LocalContentColor provides MaterialTheme.colorScheme.onBackground,
                    // KMK -->
                    eu.kanade.presentation.reader.LocalReaderButtonPress provides onButtonPress,
                    // KMK <--
                ) {
                    // KMK v0.8.24: Settings > Reader > Alternate sources decides where the offer appears
                    val readerPreferences = Injekt.get<eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences>()
                    ChapterTransition(
                        transition = it.transition,
                        currChapterDownloaded = it.currChapterDownloaded,
                        goingToChapterDownloaded = it.goingToChapterDownloaded,
                        onAlternateSourceGap = it.onAlternateSourceGap,
                        offerAtGaps = readerPreferences.alternateSourceOfferAtGaps().get(),
                        offerAtEnd = readerPreferences.alternateSourceOfferAtEnd().get(),
                        nextFromLinkedVersion = linkedVersionAhead?.next,
                        onNextFromLinkedVersion = linkedVersionAhead?.open,
                        linkedVersionCoverage = linkedVersionCoverage,
                    )
                }
            }
        }
    }

    private data class Data(
        val transition: ChapterTransition,
        val currChapterDownloaded: Boolean,
        val goingToChapterDownloaded: Boolean,
        val onAlternateSourceGap: (() -> Unit)?,
    )
}
