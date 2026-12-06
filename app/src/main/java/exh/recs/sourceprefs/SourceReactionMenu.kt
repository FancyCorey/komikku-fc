package exh.recs.sourceprefs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import dev.icerock.moko.resources.StringResource
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource

// KMK -->

/**
 * Love, Like and Dislike as menu items, the same on every screen that reacts to a source. The current reaction is
 * checked; picking it again clears it. [installed] picks the meaning line, since a reaction does different things to an
 * installed source (For You) and to a suggested one.
 */
@Composable
internal fun SourceReactionMenuItems(
    reaction: RecommendationSourcePreference,
    installed: Boolean,
    onReact: (RecommendationSourcePreference) -> Unit,
) {
    ReactionItem(
        option = RecommendationSourcePreference.LOVE,
        current = reaction,
        icon = Icons.Outlined.FavoriteBorder,
        label = KMR.strings.source_reaction_love,
        meaning = if (installed) KMR.strings.source_reaction_love_installed else KMR.strings.source_reaction_love_suggestion,
        onReact = onReact,
    )
    ReactionItem(
        option = RecommendationSourcePreference.LIKE,
        current = reaction,
        icon = Icons.Outlined.ThumbUp,
        label = KMR.strings.source_reaction_like,
        meaning = if (installed) KMR.strings.source_reaction_like_installed else KMR.strings.source_reaction_like_suggestion,
        onReact = onReact,
    )
    ReactionItem(
        option = RecommendationSourcePreference.DISLIKE,
        current = reaction,
        icon = Icons.Outlined.ThumbDown,
        label = KMR.strings.source_reaction_dislike,
        meaning = if (installed) KMR.strings.source_reaction_dislike_installed else KMR.strings.source_reaction_dislike_suggestion,
        onReact = onReact,
    )
}

/** "Not interested": hides one suggestion and nothing else. Shown after a divider, below the reactions. */
@Composable
internal fun SourceNotInterestedMenuItem(onClick: () -> Unit) {
    HorizontalDivider()
    DropdownMenuItem(
        leadingIcon = { Icon(Icons.Outlined.VisibilityOff, contentDescription = null) },
        text = { LabelAndMeaning(KMR.strings.source_reaction_not_interested, KMR.strings.source_reaction_not_interested_meaning) },
        onClick = onClick,
    )
}

/** "Loved" or "Liked" for a row's detail line; null when neither applies. */
internal fun reactionLabel(reaction: RecommendationSourcePreference): StringResource? = when (reaction) {
    RecommendationSourcePreference.LOVE -> KMR.strings.source_reaction_loved
    RecommendationSourcePreference.LIKE -> KMR.strings.source_reaction_liked
    else -> null
}

@Composable
private fun ReactionItem(
    option: RecommendationSourcePreference,
    current: RecommendationSourcePreference,
    icon: ImageVector,
    label: StringResource,
    meaning: StringResource,
    onReact: (RecommendationSourcePreference) -> Unit,
) {
    val isSelected = option == current
    DropdownMenuItem(
        leadingIcon = { Icon(icon, contentDescription = null) },
        text = { LabelAndMeaning(label, meaning) },
        trailingIcon = if (isSelected) {
            { Icon(Icons.Outlined.Check, contentDescription = null) }
        } else {
            null
        },
        onClick = { onReact(if (isSelected) RecommendationSourcePreference.NEUTRAL else option) },
        modifier = Modifier
            .semantics { selected = isSelected }
            .then(if (isSelected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier),
    )
}

@Composable
private fun LabelAndMeaning(label: StringResource, meaning: StringResource) {
    Column {
        Text(stringResource(label))
        Text(
            text = stringResource(meaning),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// KMK <--
