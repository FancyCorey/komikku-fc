package eu.kanade.presentation.manga.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import eu.kanade.domain.track.interactor.RelatedStory
import eu.kanade.tachiyomi.data.track.StoryRelationType
import kotlinx.collections.immutable.ImmutableList
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.ScrollbarLazyColumn
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.secondaryItemAlpha

/** KMK: other manga of the same story. One in the library opens, any other is searched for. */
@Composable
fun RelatedStoriesDialog(
    stories: ImmutableList<RelatedStory>,
    onDismissRequest: () -> Unit,
    onClick: (RelatedStory) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(KMR.strings.related_stories_title)) },
        text = {
            ScrollbarLazyColumn {
                items(stories) { story ->
                    val type = stringResource(
                        when (story.type) {
                            StoryRelationType.PREQUEL -> KMR.strings.related_stories_prequel
                            StoryRelationType.MAIN_STORY -> KMR.strings.related_stories_main
                            StoryRelationType.SEQUEL -> KMR.strings.related_stories_sequel
                            StoryRelationType.SIDE_STORY -> KMR.strings.related_stories_side
                            StoryRelationType.SPIN_OFF -> KMR.strings.related_stories_spin_off
                        },
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismissRequest()
                                onClick(story)
                            }
                            .padding(vertical = MaterialTheme.padding.small),
                    ) {
                        Text(story.title, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = if (story.mangaId != null) "$type · ${stringResource(MR.strings.in_library)}" else type,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.secondaryItemAlpha(),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) { Text(stringResource(MR.strings.action_close)) }
        },
    )
}
