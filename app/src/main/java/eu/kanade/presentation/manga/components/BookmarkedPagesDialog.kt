package eu.kanade.presentation.manga.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import eu.kanade.domain.chapter.interactor.PageBookmark
import kotlinx.collections.immutable.ImmutableList
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.ScrollbarLazyColumn
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.secondaryItemAlpha

/** KMK: the pages bookmarked in this manga. A removed one stays listed until this closes, so it can be put back. */
@Composable
fun BookmarkedPagesDialog(
    pages: ImmutableList<PageBookmark>,
    onDismissRequest: () -> Unit,
    onOpen: (PageBookmark) -> Unit,
    onBookmark: (PageBookmark, bookmarked: Boolean) -> Unit,
) {
    val listed = remember { pages }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(KMR.strings.page_bookmarks)) },
        text = {
            ScrollbarLazyColumn {
                items(listed, key = { "${it.chapterId}:${it.page}" }) { bookmark ->
                    val bookmarked = bookmark in pages
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpen(bookmark) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = MaterialTheme.padding.small),
                        ) {
                            Text(bookmark.chapterName, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = stringResource(MR.strings.chapter_progress, bookmark.page + 1),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.secondaryItemAlpha(),
                            )
                        }
                        IconButton(onClick = { onBookmark(bookmark, !bookmarked) }) {
                            Icon(
                                imageVector = if (bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = stringResource(
                                    if (bookmarked) KMR.strings.page_bookmark_remove else KMR.strings.page_bookmark,
                                ),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) { Text(stringResource(MR.strings.action_close)) }
        },
    )
}
