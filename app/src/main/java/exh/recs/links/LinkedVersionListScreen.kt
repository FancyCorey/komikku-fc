package exh.recs.links

// KMK --> v0.8.0
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import java.util.Locale

/**
 * Focused version-list view for one confirmed cross-source link group. Loads directly from
 * persisted group data by [groupId] — does not depend on the rated screen's in-memory state.
 */
class LinkedVersionListScreen(private val groupId: String) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel(tag = "linked_versions_$groupId") {
            LinkedVersionListScreenModel(groupId = groupId)
        }
        val state by screenModel.state.collectAsState()
        var refresh by remember { mutableIntStateOf(0) }
        val isCurrentScreen = navigator.lastItem.key == key
        LaunchedEffect(screenModel, isCurrentScreen, refresh) {
            if (isCurrentScreen) screenModel.load()
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(KMR.strings.linked_version_list_title),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            when (val s = state) {
                is LinkedVersionListScreenModel.State.Loading -> Box(
                    modifier = Modifier.fillMaxSize().padding(contentPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }

                is LinkedVersionListScreenModel.State.Empty -> Box(
                    modifier = Modifier.fillMaxSize().padding(contentPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(KMR.strings.linked_version_list_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(MaterialTheme.padding.medium),
                    )
                }

                is LinkedVersionListScreenModel.State.Error -> Box(
                    modifier = Modifier.fillMaxSize().padding(contentPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier.padding(MaterialTheme.padding.medium),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = stringResource(KMR.strings.linked_version_list_error),
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(onClick = { refresh++ }) {
                            Text(stringResource(MR.strings.action_retry))
                        }
                    }
                }

                is LinkedVersionListScreenModel.State.Success -> {
                    LazyColumn(contentPadding = contentPadding) {
                        item {
                            TextButton(
                                onClick = { navigator.push(LinkGroupManagementScreen(focusedGroupId = groupId)) },
                                modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                            ) {
                                Text(stringResource(KMR.strings.rated_manga_action_manage_group))
                            }
                        }
                        items(s.rows, key = { "${it.key.source}|${it.key.url}" }) { row ->
                            LinkedVersionRowCard(
                                row = row,
                                onOpen = { row.mangaId?.let { navigator.push(MangaScreen(it, true)) } },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LinkedVersionRowCard(
    row: LinkedVersionRow,
    onOpen: () -> Unit,
) {
    val hideSourceNames = exh.util.rememberEvaluationModeEnabled()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.extraSmall),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(MaterialTheme.padding.small),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ManageGroupThumbnail(masked = hideSourceNames) { row.cover }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = row.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (row.isPrimary) FontWeight.Bold else FontWeight.Normal,
                )
                if (row.isPrimary) {
                    Text(
                        text = stringResource(KMR.strings.linked_version_list_primary_marker),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = buildString {
                        append(
                            if (hideSourceNames) {
                                exh.util.EvaluationModeFormatter.sourceLabel(row.key.source)
                            } else {
                                row.sourceName
                                    ?: stringResource(KMR.strings.source_evaluation_unknown_source)
                            },
                        )
                        if (row.lang.isNotBlank()) append(" (${row.lang.uppercase(Locale.ROOT)})")
                        append(" · ")
                        append(
                            if (row.isInstalled) {
                                stringResource(KMR.strings.linked_version_list_installed)
                            } else {
                                stringResource(KMR.strings.linked_version_list_missing)
                            },
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = buildString {
                        append(ratingLabel(row.rating))
                        if (row.isFavorite) append(" · ★")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (row.mangaId != null) {
                TextButton(onClick = onOpen) {
                    Text(stringResource(KMR.strings.linked_version_list_open))
                }
            }
        }
    }
}

@Composable
private fun ratingLabel(rating: MangaRating?): String = when (rating) {
    MangaRating.LOVE -> stringResource(KMR.strings.rated_manga_rating_love)
    MangaRating.LIKE -> stringResource(KMR.strings.rated_manga_rating_like)
    MangaRating.DISLIKE -> stringResource(KMR.strings.rated_manga_rating_dislike)
    MangaRating.NOT_INTERESTED -> stringResource(KMR.strings.rec_mark_seen)
    null -> stringResource(KMR.strings.rated_manga_rating_none)
}
// KMK <--
