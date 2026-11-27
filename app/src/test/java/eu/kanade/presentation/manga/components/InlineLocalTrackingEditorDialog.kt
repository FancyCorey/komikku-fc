package eu.kanade.presentation.manga.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.unit.dp
import tachiyomi.presentation.core.components.material.AlertDialogContent

// Exercise the real editor slots in the Activity root. Android tests cover the Dialog window.
internal val inlineLocalTrackingEditorDialog: LocalTrackingEditorDialog =
    { _, title, text, dismissButton, confirmButton ->
        AlertDialogContent(
            title = title,
            text = text,
            buttons = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    dismissButton()
                    confirmButton()
                }
            },
        )
    }
