// KMK -->
package eu.kanade.presentation.components

import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * A dialog or panel title with a gear that opens the settings controlling it. Used wherever a screen behaves
 * according to settings that aren't on that screen.
 */
@Composable
fun TitleWithSettings(
    title: String,
    settingsDescription: String,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(text = title, modifier = Modifier.weight(1f))
        IconButton(onClick = onSettingsClick) {
            Icon(imageVector = Icons.Outlined.Settings, contentDescription = settingsDescription)
        }
    }
}
// KMK <--
