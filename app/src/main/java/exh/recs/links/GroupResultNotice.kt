package exh.recs.links

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

// KMK 0.9.6-fix1: the caller owns acknowledgement, expiry and recovery.
@Composable
internal fun <T : Any> GroupResultNotice(
    result: T?,
    enabled: Boolean,
    onDismiss: (T) -> Unit,
    message: @Composable (T, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    leading: @Composable (T) -> Unit = {},
    actions: @Composable (T, Boolean) -> Unit,
) {
    // Keep the outgoing text and cover through the exit, never its active controls.
    // AnimatedVisibility can retain the previous content lambda while it animates out.
    // Read current state inside that lambda so even the first exit frame has no live controls.
    val current by rememberUpdatedState(result)
    val interactive by rememberUpdatedState(enabled)
    var previous by remember { mutableStateOf(result) }
    SideEffect { if (result != null) previous = result }
    AnimatedVisibility(
        visible = result != null,
        modifier = modifier,
        enter = fadeIn(tween(180)) + expandVertically(tween(180), expandFrom = Alignment.Bottom),
        exit = fadeOut(tween(160)) + shrinkVertically(tween(160), shrinkTowards = Alignment.Bottom),
    ) {
        val displayed = current ?: previous ?: return@AnimatedVisibility
        val active = current != null && interactive
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = SnackbarDefaults.shape,
            color = SnackbarDefaults.color,
            contentColor = SnackbarDefaults.contentColor,
        ) {
            Column(
                Modifier.padding(
                    start = MaterialTheme.padding.medium,
                    top = MaterialTheme.padding.small,
                    end = MaterialTheme.padding.extraSmall,
                    bottom = MaterialTheme.padding.extraSmall,
                ),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    leading(displayed)
                    Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                        message(displayed, active)
                    }
                    IconButton(onClick = { onDismiss(displayed) }, enabled = active) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(MR.strings.action_close))
                    }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    actions(displayed, active)
                }
            }
        }
    }
}

@Composable
internal fun groupNoticeActionColors() = ButtonDefaults.textButtonColors(
    contentColor = MaterialTheme.colorScheme.inversePrimary,
    disabledContentColor = SnackbarDefaults.contentColor.copy(alpha = 0.38f),
)
