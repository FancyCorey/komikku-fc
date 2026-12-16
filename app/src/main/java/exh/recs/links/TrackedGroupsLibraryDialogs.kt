package exh.recs.links

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.R
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource as resource

@Composable
internal fun TrackedGroupsOptions(
    categories: List<TrackedGroupCategory>,
    category: String?,
    filter: GroupListFilter,
    sort: TrackedGroupSort,
    onCategory: (String?) -> Unit,
    onFilter: (GroupListFilter) -> Unit,
    onSort: (TrackedGroupSort) -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
) {
    var section by rememberSaveable { mutableStateOf(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.kmk_groups_options)) },
        text = {
            Column {
                val measurer = rememberTextMeasurer()
                val style = MaterialTheme.typography.titleSmall
                PrimaryScrollableTabRow(selectedTabIndex = section, edgePadding = 0.dp, minTabWidth = 48.dp) {
                    listOf(R.string.kmk_groups_categories, R.string.kmk_groups_filter, R.string.kmk_groups_sort)
                        .forEachIndexed { index, label ->
                            val title = stringResource(label)
                            // Allow for fractional glyph widths at large font scales.
                            val pixels = measurer.measure(title, style).size.width + 2
                            val width = with(LocalDensity.current) { pixels.toDp() }
                            Tab(
                                selected = section == index,
                                onClick = { section = index },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(
                                    title,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp).width(width),
                                    style = style,
                                )
                            }
                        }
                }
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).selectableGroup()) {
                    when (section) {
                        0 -> {
                            GroupLibraryChoice(resource(MR.strings.all), category == null) { onCategory(null) }
                            for (entry in categories) {
                                GroupLibraryChoice(entry.name, category == entry.id) { onCategory(entry.id) }
                            }
                            TextButton(onClick = onManage) { Text(stringResource(R.string.kmk_groups_manage_categories)) }
                        }
                        1 -> GroupListFilter.entries.forEach {
                            GroupLibraryChoice(it.label(), filter == it) { onFilter(it) }
                        }
                        2 -> TrackedGroupSort.entries.forEach {
                            val label = when (it) {
                                TrackedGroupSort.TITLE_ASC -> R.string.kmk_groups_title_asc
                                TrackedGroupSort.TITLE_DESC -> R.string.kmk_groups_title_desc
                                TrackedGroupSort.RELEVANCE -> R.string.kmk_groups_relevance
                            }
                            GroupLibraryChoice(stringResource(label), sort == it) { onSort(it) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.kmk_groups_done)) } },
    )
}

@Composable
private fun GroupLibraryChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { RadioButton(selected, onClick = null) },
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    )
}

@Composable
internal fun TrackedGroupsCategoriesDialog(
    state: TrackedGroupCategories,
    groupIds: List<String>,
    onChange: ((TrackedGroupCategories) -> TrackedGroupCategories) -> Unit,
    onDismiss: () -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val currentEdit = state.categories.find { it.id == editing }
    val currentDelete = state.categories.find { it.id == deleting }
    val assigning = groupIds.isNotEmpty()
    val memberships = state.effectiveMembership
    val title = when {
        currentDelete != null -> stringResource(R.string.kmk_groups_delete_category)
        creating -> stringResource(R.string.kmk_groups_new_category)
        currentEdit != null -> stringResource(R.string.kmk_groups_rename_category)
        assigning -> stringResource(R.string.kmk_groups_assign_categories)
        else -> stringResource(R.string.kmk_groups_manage_categories)
    }
    fun closeStep() {
        if (creating || editing != null || deleting != null) {
            creating = false
            editing = null
            deleting = null
        } else {
            onDismiss()
        }
    }
    val validName = name.isNotBlank() && state.categories.none { it.id != editing && it.name.equals(name.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = ::closeStep,
        title = { Text(title) },
        text = {
            when {
                currentDelete != null -> Text(stringResource(R.string.kmk_groups_delete_message, currentDelete.name))
                creating || currentEdit != null -> OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.kmk_groups_category_name)) },
                )
                else -> Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    for (category in state.categories) {
                        if (assigning) {
                            val count = groupIds.count { category.id in memberships[it].orEmpty() }
                            val checked = when (count) {
                                0 -> ToggleableState.Off
                                groupIds.size -> ToggleableState.On
                                else -> ToggleableState.Indeterminate
                            }
                            val toggle = { onChange { it.assign(groupIds, category.id, count != groupIds.size) } }
                            ListItem(
                                headlineContent = { Text(category.name) },
                                leadingContent = { TriStateCheckbox(checked, onClick = null) },
                                modifier = Modifier.triStateToggleable(state = checked, role = Role.Checkbox, onClick = toggle),
                            )
                        } else {
                            ListItem(
                                headlineContent = { Text(category.name) },
                                trailingContent = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                                modifier = Modifier.clickable(role = Role.Button) {
                                    editing = category.id
                                    name = category.name
                                },
                            )
                        }
                    }
                    TextButton(onClick = {
                        name = ""
                        creating = true
                    }) { Text(stringResource(R.string.kmk_groups_new_category)) }
                }
            }
        },
        confirmButton = {
            when {
                currentDelete != null -> TextButton(onClick = {
                    onChange { it.remove(currentDelete.id) }
                    closeStep()
                }) { Text(stringResource(R.string.kmk_groups_delete_category)) }
                creating || currentEdit != null -> TextButton(enabled = validName, onClick = {
                    onChange { it.saveName(name, editing) }
                    closeStep()
                }) { Text(stringResource(R.string.kmk_groups_save)) }
                else -> TextButton(onClick = onDismiss) { Text(stringResource(R.string.kmk_groups_done)) }
            }
        },
        dismissButton = {
            if (creating || currentEdit != null || currentDelete != null) {
                if (currentEdit != null && currentDelete == null) {
                    TextButton(onClick = { deleting = currentEdit.id }) {
                        Text(stringResource(R.string.kmk_groups_delete_category))
                    }
                }
                TextButton(onClick = ::closeStep) { Text(resource(MR.strings.action_cancel)) }
            }
        },
    )
}
