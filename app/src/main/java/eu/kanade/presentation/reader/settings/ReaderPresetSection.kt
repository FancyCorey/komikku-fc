package eu.kanade.presentation.reader.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import eu.kanade.tachiyomi.ui.reader.setting.ReaderSettingsScreenModel
import eu.kanade.tachiyomi.util.system.toast
import exh.reader.presets.ReaderPreset
import exh.reader.presets.ReaderPresets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.SettingsChipRow
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource

// KMK v0.8.25 -->
/**
 * The first row under "For this series" in the reader settings, in the same chip format as reading mode and orientation: one
 * chip for the usual settings and one per saved preset (the series' current one is selected), then the actions that save,
 * update or delete a preset. A preset is applied when the reader opens and the usual settings return when it closes, and it
 * follows the series to its linked versions.
 */
@Composable
internal fun ReaderPresetSection(screenModel: ReaderSettingsScreenModel) {
    val manga by screenModel.mangaFlow.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val failure = stringResource(KMR.strings.reader_preset_save_failed)
    val success = stringResource(KMR.strings.reader_preset_saved)
    var saving by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    val presets = remember(version) { screenModel.presets.presets() }
    var selection by remember(manga) { mutableStateOf<ReaderPresets.Selection?>(null) }
    var loadFailed by remember(manga) { mutableStateOf(false) }
    val assigned = selection?.name
    var naming by rememberSaveable { mutableStateOf(false) }
    var newName by rememberSaveable { mutableStateOf("") }
    var replacement by remember { mutableStateOf<ReaderPreset?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val linkedVersions = selection?.otherVersions ?: 0

    LaunchedEffect(manga, version) {
        loadFailed = false
        val current = manga ?: return@LaunchedEffect
        try {
            selection = withContext(Dispatchers.IO) { screenModel.presets.selectionFor(current) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            selection = null
            loadFailed = true
        }
    }

    fun edit(action: suspend () -> Unit) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                context.toast(failure)
            } finally {
                saving = false
            }
        }
    }

    fun use(name: String?) {
        val current = manga ?: return
        edit {
            withContext(Dispatchers.IO) { screenModel.presets.select(current, name) }
            version++
        }
    }

    fun save(expected: ReaderPreset? = null) {
        val current = manga ?: return
        val name = newName
        val values = screenModel.presets.currentValues()
        edit {
            val result = withContext(Dispatchers.IO) { screenModel.presets.saveAndAssign(current, name, values, expected) }
            when (result) {
                ReaderPresets.SaveResult.Saved -> {
                    naming = false
                    replacement = null
                    version++
                    context.toast(success)
                }
                is ReaderPresets.SaveResult.Duplicate -> replacement = result.existing
                ReaderPresets.SaveResult.Removed -> {
                    replacement = null
                    context.toast(failure)
                }
            }
        }
    }

    if (loadFailed) {
        TextButton(onClick = { version++ }) {
            Text(stringResource(KMR.strings.reader_presets_load_retry))
        }
        return
    }

    SettingsChipRow(KMR.strings.reader_presets_label) {
        FilterChip(
            selected = selection != null && assigned == null,
            enabled = selection != null && !saving,
            onClick = { use(null) },
            label = { Text(stringResource(KMR.strings.reader_presets_none)) },
        )
        presets.forEach { preset ->
            FilterChip(
                selected = assigned == preset.name,
                enabled = selection != null && !saving,
                onClick = { use(preset.name) },
                label = { Text(preset.name) },
            )
        }
        AssistChip(
            enabled = selection != null && !saving,
            onClick = {
                newName = ""
                naming = true
            },
            label = { Text(stringResource(KMR.strings.reader_presets_save_chip)) },
        )
        assigned?.let { name ->
            AssistChip(
                enabled = selection != null && !saving,
                onClick = {
                    val expected = presets.firstOrNull { it.name == name } ?: return@AssistChip
                    newName = name
                    naming = true
                    replacement = expected
                },
                label = { Text(stringResource(KMR.strings.reader_presets_update_named, name)) },
            )
            AssistChip(
                enabled = selection != null && !saving,
                onClick = { confirmDelete = true },
                label = { Text(stringResource(KMR.strings.reader_presets_delete_named, name)) },
            )
        }
    }
    // KMK v0.8.25: say which titles a choice here reaches, so a preset on one version is never a surprise on another
    if (linkedVersions > 0) {
        Text(
            text = pluralStringResource(KMR.plurals.reader_presets_scope_linked, linkedVersions, linkedVersions),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
        )
    }

    if (naming && replacement == null) {
        AlertDialog(
            onDismissRequest = { if (!saving) naming = false },
            title = { Text(stringResource(KMR.strings.reader_presets_save_new)) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(stringResource(KMR.strings.reader_presets_new_name)) },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newName.isNotBlank() && !saving,
                    onClick = { save() },
                ) { Text(stringResource(MR.strings.action_save)) }
            },
            dismissButton = {
                TextButton(enabled = !saving, onClick = { naming = false }) { Text(stringResource(MR.strings.action_cancel)) }
            },
        )
    }

    replacement?.let { expected ->
        val name = expected.name
        val backToName = { if (!saving) replacement = null }
        AlertDialog(
            onDismissRequest = backToName,
            title = { Text(stringResource(KMR.strings.reader_preset_replace_title)) },
            text = {
                Text(
                    text = stringResource(KMR.strings.reader_preset_replace_message, name),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        save(expected)
                    },
                    enabled = !saving,
                ) { Text(stringResource(KMR.strings.reader_preset_replace_action)) }
            },
            dismissButton = {
                TextButton(enabled = !saving, onClick = backToName) { Text(stringResource(KMR.strings.reader_preset_back_to_name)) }
            },
        )
    }

    val toDelete = assigned
    if (confirmDelete && toDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(KMR.strings.reader_presets_delete_confirm, toDelete)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        edit {
                            withContext(Dispatchers.IO) { screenModel.presets.delete(toDelete) }
                            confirmDelete = false
                            version++
                        }
                    },
                ) { Text(stringResource(MR.strings.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(MR.strings.action_cancel)) }
            },
        )
    }
}
// KMK <--
