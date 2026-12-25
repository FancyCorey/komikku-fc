package exh.recs.links

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.R
import exh.util.EvaluationModeFormatter
import exh.util.rememberEvaluationModeEnabled
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.i18n.stringResource
import androidx.compose.ui.res.pluralStringResource as androidPluralString
import androidx.compose.ui.res.stringResource as androidString

// KMK 0.9.6 -->
/** Moves the main source of the selected groups: which main to replace, what to use instead, and what that will change. */
@Composable
internal fun ChangeMainSourceDialog(
    read: CatalogueRead<MainSourceChoices>,
    onDismiss: () -> Unit,
    onChange: (plan: MainSourcePlan, sourceName: String) -> Unit,
) {
    val choices = (read as? CatalogueRead.Loaded)?.value
    var from by rememberSaveable { mutableStateOf<Long?>(null) }
    var to by rememberSaveable { mutableStateOf<Long?>(null) }
    val targets = remember(choices, from) { choices?.targets(from).orEmpty() }
    val plan = remember(choices, from, to) { to?.let { choices?.plan(from, it) } }
    val masked = rememberEvaluationModeEnabled()
    val unnamed = stringResource(KMR.strings.linked_version_list_missing)
    fun name(source: Long) = if (masked) EvaluationModeFormatter.sourceLabel(source) else choices?.name(source) ?: unnamed
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(androidString(R.string.main_source_change)) },
        text = {
            if (choices == null) {
                CatalogueReadNotice(read)
            } else {
                val scope = choices.scope(from).size
                // With little room everything scrolls together; otherwise the result stays in view below the sources.
                val together = LocalDensity.current.fontScale > 1.3f || LocalConfiguration.current.screenHeightDp < 600
                Column(if (together) Modifier.verticalScroll(rememberScrollState()) else Modifier) {
                    Text(androidPluralString(R.plurals.main_source_selected, choices.groups.size, choices.groups.size))
                    SectionLabel(androidString(R.string.main_source_now))
                    CurrentMainField(choices, from, ::name) {
                        from = it
                        if (choices.targets(it).none { target -> target.source == to }) to = null
                    }
                    if (targets.isEmpty()) {
                        Text(androidString(R.string.main_source_none), Modifier.padding(top = 16.dp))
                    } else {
                        SectionLabel(androidString(R.string.main_source_new))
                        Column(
                            Modifier
                                .then(if (together) Modifier else Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()))
                                .selectableGroup(),
                        ) {
                            targets.forEach { target ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .selectable(selected = to == target.source, role = Role.RadioButton) { to = target.source }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = to == target.source, onClick = null)
                                    Column(Modifier.padding(start = 12.dp)) {
                                        Text(name(target.source), color = MaterialTheme.colorScheme.onSurface)
                                        Text(
                                            androidPluralString(R.plurals.main_source_in_groups, scope, target.groups, scope),
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                }
                            }
                        }
                        plan?.let { PlanResult(it, name(it.source)) }
                    }
                }
            }
        },
        confirmButton = {
            if (targets.isNotEmpty()) {
                val changes = plan?.changes?.size ?: 0
                Button(enabled = changes > 0, onClick = { plan?.let { onChange(it, name(it.source)) } }) {
                    Text(if (changes > 0) androidString(R.string.main_source_confirm_count, changes) else androidString(R.string.main_source_confirm))
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(MR.strings.action_cancel)) } },
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() },
    )
}

@Composable
private fun ColumnScope.PlanResult(plan: MainSourcePlan, source: String) {
    HorizontalDivider(Modifier.padding(vertical = 12.dp))
    Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        Text(
            androidPluralString(R.plurals.main_source_will_change, plan.changes.size, plan.changes.size),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (plan.already > 0) Text(androidPluralString(R.plurals.main_source_already, plan.already, plan.already, source))
        if (plan.without.isNotEmpty()) {
            Text(androidPluralString(R.plurals.main_source_without, plan.without.size, plan.without.size, source))
        }
        Text(androidString(R.string.main_source_effect), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun CurrentMainField(
    choices: MainSourceChoices,
    selected: Long?,
    name: (Long) -> String,
    onSelect: (Long?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val unnamed = stringResource(KMR.strings.linked_version_list_missing)
    val any = androidString(R.string.main_source_any)
    Box {
        OutlinedCard(onClick = { open = true }, modifier = Modifier.fillMaxWidth().semantics { role = Role.DropdownList }) {
            Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                val count = choices.scope(selected).size
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(selected?.let(name) ?: any)
                    Text(androidPluralString(R.plurals.main_source_groups, count, count), style = MaterialTheme.typography.bodySmall)
                }
                Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val options = listOf(MainSourceOption(null, choices.groups.size)) + choices.mains.map { MainSourceOption(it.source, it.groups) }
            options.forEach { option ->
                val groups = androidPluralString(R.plurals.main_source_groups, option.groups, option.groups)
                DropdownMenuItem(
                    text = {
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(option.source?.let(name) ?: any)
                            Text(
                                // A source without a saved name is already labelled "Source not installed"
                                if (option.source == null || option.source in choices.installed || name(option.source) == unnamed) {
                                    groups
                                } else {
                                    androidString(R.string.main_source_not_installed, groups)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    onClick = {
                        open = false
                        onSelect(option.source)
                    },
                )
            }
        }
    }
}

private data class MainSourceOption(val source: Long?, val groups: Int)

/** What the last change did, kept until the next change or its undo. */
internal data class MainSourceNotice(
    val changed: Int,
    val stillSelected: Int,
    val source: Long,
    val sourceName: String,
) : java.io.Serializable

@Composable
internal fun mainSourceNoticeText(notice: MainSourceNotice): String {
    val source = if (rememberEvaluationModeEnabled()) EvaluationModeFormatter.sourceLabel(notice.source) else notice.sourceName
    val changed = androidPluralString(R.plurals.main_source_changed, notice.changed, notice.changed)
    if (notice.stillSelected == 0) return changed
    return changed + " " + androidPluralString(R.plurals.main_source_still_selected, notice.stillSelected, notice.stillSelected, source)
}
// KMK <--
