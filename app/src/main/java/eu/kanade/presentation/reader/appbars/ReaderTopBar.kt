package eu.kanade.presentation.reader.appbars

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun ReaderTopBar(
    mangaTitle: String?,
    chapterTitle: String?,
    navigateUp: () -> Unit,
    bookmarked: Boolean,
    onToggleBookmarked: () -> Unit,
    onOpenInWebView: (() -> Unit)?,
    onOpenInBrowser: (() -> Unit)?,
    onShare: (() -> Unit)?,
    onUseAsMain: (() -> Unit)?,
    onReturnToPrimarySource: (() -> Unit)?,
    onCorrectAlternateSourceMapping: (() -> Unit)?,
    onSkipAlternateSourceChapter: (() -> Unit)?,
    onAddAlternateSourceToLibrary: (() -> Unit)?,
    onRemoveAlternateSourceFromLibrary: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    AppBar(
        modifier = modifier,
        backgroundColor = Color.Transparent,
        title = mangaTitle,
        subtitle = chapterTitle,
        navigateUp = navigateUp,
        actions = {
            AppBarActions(
                actions = persistentListOf<AppBar.AppBarAction>().builder()
                    .apply {
                        add(
                            AppBar.Action(
                                title = stringResource(
                                    if (bookmarked) {
                                        MR.strings.action_remove_bookmark
                                    } else {
                                        MR.strings.action_bookmark
                                    },
                                ),
                                icon = if (bookmarked) {
                                    Icons.Outlined.Bookmark
                                } else {
                                    Icons.Outlined.BookmarkBorder
                                },
                                onClick = onToggleBookmarked,
                            ),
                        )
                        onOpenInWebView?.let {
                            add(
                                AppBar.OverflowAction(
                                    title = stringResource(MR.strings.action_open_in_web_view),
                                    onClick = it,
                                ),
                            )
                        }
                        onOpenInBrowser?.let {
                            add(
                                AppBar.OverflowAction(
                                    title = stringResource(MR.strings.action_open_in_browser),
                                    onClick = it,
                                ),
                            )
                        }
                        onShare?.let {
                            add(
                                AppBar.OverflowAction(
                                    title = stringResource(MR.strings.action_share),
                                    onClick = it,
                                ),
                            )
                        }
                        onUseAsMain?.let {
                            add(
                                AppBar.Action(
                                    title = stringResource(KMR.strings.linked_version_list_set_primary),
                                    // KMK: a pin, so it isn’t read as “favorite”
                                    icon = Icons.Outlined.PushPin,
                                    onClick = it,
                                ),
                            )
                        }
                        onReturnToPrimarySource?.let {
                            add(
                                AppBar.Action(
                                    title = stringResource(KMR.strings.alternate_source_reader_return),
                                    icon = Icons.AutoMirrored.Outlined.Undo,
                                    onClick = it,
                                ),
                            )
                        }
                        onCorrectAlternateSourceMapping?.let {
                            add(
                                AppBar.OverflowAction(
                                    title = stringResource(KMR.strings.alternate_source_reader_correct),
                                    onClick = it,
                                ),
                            )
                        }
                        onSkipAlternateSourceChapter?.let {
                            add(
                                AppBar.OverflowAction(
                                    title = stringResource(KMR.strings.alternate_source_reader_skip),
                                    onClick = it,
                                ),
                            )
                        }
                        // KMK: an outline heart adds this source to the library. Once added here, a filled heart
                        // stays so a second tap can undo it.
                        onAddAlternateSourceToLibrary?.let {
                            add(
                                AppBar.Action(
                                    title = stringResource(MR.strings.add_to_library),
                                    icon = Icons.Outlined.FavoriteBorder,
                                    onClick = it,
                                ),
                            )
                        }
                        onRemoveAlternateSourceFromLibrary?.let {
                            add(
                                AppBar.Action(
                                    title = stringResource(MR.strings.remove_from_library),
                                    icon = Icons.Filled.Favorite,
                                    onClick = it,
                                ),
                            )
                        }
                    }
                    .build(),
            )
        },
    )
}
