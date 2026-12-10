package eu.kanade.presentation.history.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.tachiyomi.data.download.model.Download
import kotlinx.coroutines.flow.sample
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.domain.manga.model.MangaCover as Cover

// KMK -->
@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
internal fun HistoryDownloadShortcut(
    item: Download,
    running: Boolean,
    onOpenQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    key(item.chapter.id) {
        val status by item.statusFlow.collectAsState()
        val downloading = running && status == Download.State.DOWNLOADING
        val progress = if (downloading) {
            val sampled = remember(item) { item.progressFlow.sample(250) }
            val percent by sampled.collectAsState(initial = item.progress)
            val animated by animateFloatAsState(
                targetValue = (percent / 100f).coerceIn(0f, 1f),
                animationSpec = tween(180),
                label = "history-download-progress",
            )
            animated
        } else {
            null
        }
        HistoryDownloadCard(
            title = item.manga.title,
            cover = item.manga.asMangaCover(),
            statusLabel = stringResource(
                when {
                    downloading -> MR.strings.ext_downloading
                    status == Download.State.ERROR -> MR.strings.update_check_notification_download_error
                    !running -> MR.strings.paused
                    else -> MR.strings.label_download_queue
                },
            ),
            progress = progress,
            onOpenQueue = onOpenQueue,
            modifier = modifier,
        )
    }
}

@Composable
internal fun HistoryDownloadCard(
    title: String,
    cover: Cover?,
    statusLabel: String,
    progress: Float?,
    onOpenQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val queueLabel = stringResource(MR.strings.label_download_queue)
    val openQueue by rememberUpdatedState(onOpenQueue)
    Surface(
        onClick = onOpenQueue,
        modifier = modifier
            .widthIn(max = 360.dp)
            .fillMaxWidth()
            .pointerInput(Unit) {
                var delta = 0f
                detectVerticalDragGestures(
                    onDragStart = { delta = 0f },
                    onDragEnd = {
                        if (delta < -24.dp.toPx()) openQueue()
                    },
                    onVerticalDrag = { change, drag ->
                        change.consume()
                        delta += drag
                    },
                )
            }
            .semantics {
                role = Role.Button
                contentDescription = queueLabel
            },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = MaterialTheme.padding.medium,
                vertical = MaterialTheme.padding.small,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            MangaCover.Book(data = cover, modifier = Modifier.width(34.dp).height(46.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall)) {
                Text(
                    text = statusLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                    )
                }
            }
            Icon(Icons.Outlined.ExpandLess, contentDescription = null)
        }
    }
}
// KMK <--
