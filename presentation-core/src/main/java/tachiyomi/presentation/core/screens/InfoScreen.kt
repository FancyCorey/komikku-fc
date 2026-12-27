package tachiyomi.presentation.core.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.util.plus
import tachiyomi.presentation.core.util.secondaryItemAlpha

@Composable
fun InfoScreen(
    icon: ImageVector,
    headingText: String,
    subtitleText: String,
    acceptText: String,
    onAcceptClick: () -> Unit,
    canAccept: Boolean = true,
    rejectText: String? = null,
    onRejectClick: (() -> Unit)? = null,
    // KMK F2-05.0 (KFC-V0.8.21-FIX2-CORRECTIVE-RECHECK-AND-RELEASE-PROGRAM): a stable, locale- and
    // text-independent Compose semantics tag for this screen's accept button, so a Compose-level
    // test (e.g. ComposeTestRule.onNodeWithTag) can find and click it without locale-sensitive text
    // matching or raw coordinates. NOTE: this is Modifier.testTag() only -- it does NOT yet expose a
    // matching Android View resource-id for UI Automator's own By.res() matching (that requires
    // additionally enabling testTagsAsResourceId semantics at the Compose root, which F2-05.1's own
    // benchmark harness work should wire up together with its actual UI Automator driver code, once
    // it needs it). Null (the default) preserves every existing InfoScreen caller's behavior exactly;
    // this is additive only.
    acceptButtonTestTag: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    // KMK -->
    LazyInfoScreen(
        icon = icon,
        headingText = headingText,
        subtitleText = subtitleText,
        acceptText = acceptText,
        onAcceptClick = onAcceptClick,
        canAccept = canAccept,
        rejectText = rejectText,
        onRejectClick = onRejectClick,
        acceptButtonTestTag = acceptButtonTestTag,
    ) {
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

/**
 * [InfoScreen] whose content is lazy list items, so long content (like release notes) only
 * composes and lays out what's on screen.
 *
 * @param listState the list's state. Content that loads after the first frame should pass a
 * throwaway state until it's loaded, or a restored scroll position gets clamped to the few items
 * shown while loading.
 */
@Composable
fun LazyInfoScreen(
    icon: ImageVector,
    headingText: String,
    subtitleText: String,
    acceptText: String,
    onAcceptClick: () -> Unit,
    canAccept: Boolean = true,
    rejectText: String? = null,
    onRejectClick: (() -> Unit)? = null,
    skipText: String? = null,
    onSkipClick: (() -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    acceptButtonTestTag: String? = null,
    content: LazyListScope.() -> Unit,
) {
    // KMK <--
    Scaffold(
        bottomBar = {
            val strokeWidth = Dp.Hairline
            val borderColor = MaterialTheme.colorScheme.outline
            Column(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.background)
                    .drawBehind {
                        drawLine(
                            borderColor,
                            Offset(0f, 0f),
                            Offset(size.width, 0f),
                            strokeWidth.value,
                        )
                    }
                    .windowInsetsPadding(NavigationBarDefaults.windowInsets)
                    .padding(
                        horizontal = MaterialTheme.padding.medium,
                        vertical = MaterialTheme.padding.small,
                    ),
            ) {
                Button(
                    modifier = Modifier
                        .fillMaxWidth()
                        .let { if (acceptButtonTestTag != null) it.testTag(acceptButtonTestTag) else it },
                    enabled = canAccept,
                    onClick = onAcceptClick,
                ) {
                    Text(text = acceptText)
                }
                if (rejectText != null && onRejectClick != null) {
                    // KMK -->
                    Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                        if (skipText != null && onSkipClick != null) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = onSkipClick,
                            ) {
                                Text(text = skipText, textAlign = TextAlign.Center)
                            }
                        }
                        // KMK <--
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            onClick = onRejectClick,
                        ) {
                            Text(text = rejectText)
                        }
                    }
                }
            }
        },
    ) { paddingValues ->
        // Status bar scrim
        Box(
            modifier = Modifier
                .zIndex(2f)
                .secondaryItemAlpha()
                .background(MaterialTheme.colorScheme.background)
                .fillMaxWidth()
                .height(paddingValues.calculateTopPadding()),
        )

        // KMK -->
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            state = listState,
            contentPadding = paddingValues + PaddingValues(
                top = 48.dp,
                start = MaterialTheme.padding.medium,
                end = MaterialTheme.padding.medium,
            ),
        ) {
            item {
                Column {
                    // KMK <--
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier
                            .padding(bottom = MaterialTheme.padding.small)
                            .size(48.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = headingText,
                        style = MaterialTheme.typography.headlineLarge,
                    )
                    Text(
                        text = subtitleText,
                        modifier = Modifier
                            .secondaryItemAlpha()
                            .padding(vertical = MaterialTheme.padding.small),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    // KMK -->
                }
            }

            content()
        }
        // KMK <--
    }
}

@PreviewLightDark
@Composable
private fun InfoScaffoldPreview() {
    InfoScreen(
        icon = Icons.Outlined.Newspaper,
        headingText = "Heading",
        subtitleText = "Subtitle",
        acceptText = "Accept",
        onAcceptClick = {},
        rejectText = "Reject",
        onRejectClick = {},
    ) {
        Text("Hello world")
    }
}
