package eu.kanade.presentation.category.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.delay
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.CategoryReadingMode
import tachiyomi.domain.category.model.CategoryReadingStatus
import tachiyomi.domain.category.model.CategoryUpdateInterval
import tachiyomi.domain.category.model.mainCategories
import tachiyomi.domain.category.model.promotedNames
import tachiyomi.domain.category.model.subCategoriesOf
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.DISABLED_ALPHA
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.time.Duration.Companion.seconds
import androidx.compose.ui.res.stringResource as androidStringResource

/**
 * KMK: adds a category, or renames and moves one.
 *
 * @param category the one to edit, or null to add one.
 */
@Composable
fun CategoryEditDialog(
    category: Category?,
    categories: ImmutableList<Category>,
    onDismissRequest: () -> Unit,
    onConfirm: (name: String, parentId: Long?) -> Unit,
    onMoveOthersIn: () -> Unit = {},
    /** Set to let the user choose how often automatic updates check this category. */
    updateInterval: CategoryChoice<CategoryUpdateInterval>? = null,
    /** Set to let the user choose how the manga in this category open in the reader. */
    readingMode: CategoryChoice<CategoryReadingMode>? = null,
    /** Set to let the user choose which manga go into this category by themselves. */
    readingStatus: ReadingStatusChoice? = null,
) {
    var name by rememberSaveable { mutableStateOf(category?.name.orEmpty()) }
    var parentId by rememberSaveable { mutableStateOf(category?.parentId) }
    var interval by rememberSaveable { mutableStateOf(updateInterval?.chosen) }
    var mode by rememberSaveable { mutableStateOf(readingMode?.chosen) }
    var status by rememberSaveable { mutableStateOf(readingStatus?.chosen) }

    val hasSubCategories = category != null && categories.subCategoriesOf(category.id).isNotEmpty()
    val mainCategories = categories.mainCategories().filterNot { it.id == category?.id }
    val nameTaken = categories.any { it.id != category?.id && it.parentId == parentId && it.name == name }
    val changed = category == null || name != category.name || parentId != category.parentId ||
        interval != updateInterval?.chosen || mode != readingMode?.chosen || status != readingStatus?.chosen
    val canConfirm = name.isNotEmpty() && !nameTaken && changed
    val focusRequester = remember { FocusRequester() }
    val confirm = {
        // Before moving it, which can write down the choice it was following
        if (interval != updateInterval?.chosen) updateInterval?.onChoose?.invoke(interval)
        if (mode != readingMode?.chosen) readingMode?.onChoose?.invoke(mode)
        onConfirm(name, parentId)
        if (status != readingStatus?.chosen) readingStatus?.onChoose?.invoke(status)
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            TextButton(
                enabled = canConfirm,
                onClick = {
                    confirm()
                    onDismissRequest()
                },
            ) {
                Text(stringResource(if (category == null) MR.strings.action_add else MR.strings.action_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(MR.strings.action_cancel))
            }
        },
        title = {
            Text(
                if (category == null) {
                    stringResource(MR.strings.action_add_category)
                } else {
                    androidStringResource(R.string.sub_categories_edit)
                },
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                OutlinedTextField(
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(MR.strings.name)) },
                    supportingText = when {
                        nameTaken && changed -> ({ Text(stringResource(MR.strings.error_category_exists)) })
                        name.isEmpty() -> ({ Text(stringResource(MR.strings.information_required_plain)) })
                        else -> null
                    },
                    isError = nameTaken && changed,
                    singleLine = true,
                )
                if (mainCategories.isNotEmpty() || hasSubCategories) {
                    MainCategoryField(
                        mainCategories = mainCategories,
                        selected = parentId,
                        onSelect = { parentId = it },
                        enabled = !hasSubCategories,
                        helper = when {
                            hasSubCategories -> androidStringResource(R.string.sub_categories_stays_main, category.name)
                            parentId == null -> androidStringResource(R.string.sub_categories_choose_main)
                            else -> androidStringResource(R.string.sub_categories_choose_none)
                        },
                    )
                }
                if (readingMode != null) {
                    ReadingModeField(
                        main = mainCategories.find { it.id == parentId },
                        selected = mode,
                        onSelect = { mode = it },
                    )
                }
                if (updateInterval != null) {
                    UpdateIntervalField(
                        main = mainCategories.find { it.id == parentId },
                        selected = interval,
                        onSelect = { interval = it },
                    )
                }
                if (readingStatus != null) {
                    ReadingStatusField(choice = readingStatus, selected = status, onSelect = { status = it })
                }
                if (category != null && category.parentId == null && parentId == null &&
                    categories.movableInto(category.id).isNotEmpty()
                ) {
                    TextButton(
                        onClick = {
                            if (canConfirm) confirm()
                            onMoveOthersIn()
                        },
                    ) {
                        Text(androidStringResource(R.string.sub_categories_move_in))
                    }
                }
            }
        },
    )

    if (category == null) {
        LaunchedEffect(focusRequester) {
            // TODO: https://issuetracker.google.com/issues/204502668
            delay(0.1.seconds)
            focusRequester.requestFocus()
        }
    }
}

@Composable
private fun MainCategoryField(
    mainCategories: List<Category>,
    selected: Long?,
    onSelect: (Long?) -> Unit,
    enabled: Boolean,
    helper: String,
) {
    val none = androidStringResource(R.string.sub_categories_none)
    ChoiceField(
        label = androidStringResource(R.string.sub_categories_main),
        options = listOf(null) + mainCategories.map { it.id },
        optionName = { id -> mainCategories.find { it.id == id }?.name ?: none },
        selected = selected,
        onSelect = onSelect,
        enabled = enabled,
        helper = helper,
    )
}

/** @param missing how many manga with a status would be added to the category. */
class ReadingStatusChoice(
    val chosen: CategoryReadingStatus?,
    val missing: suspend (CategoryReadingStatus) -> Int,
    val onChoose: (CategoryReadingStatus?) -> Unit,
)

@Composable
private fun ReadingStatusField(
    choice: ReadingStatusChoice,
    selected: CategoryReadingStatus?,
    onSelect: (CategoryReadingStatus?) -> Unit,
) {
    val names = mapOf(
        CategoryReadingStatus.READING to stringResource(MR.strings.reading),
        CategoryReadingStatus.PLAN_TO_READ to stringResource(MR.strings.plan_to_read),
        CategoryReadingStatus.ON_HOLD to stringResource(MR.strings.on_hold),
        CategoryReadingStatus.COMPLETED to stringResource(MR.strings.completed),
        CategoryReadingStatus.DROPPED to stringResource(MR.strings.dropped),
    )
    val none = stringResource(KMR.strings.category_status_none)
    val missing by produceState<Int?>(null, selected) {
        value = null
        value = selected?.takeIf { it != choice.chosen }?.let { choice.missing(it) }
    }
    ChoiceField(
        label = stringResource(KMR.strings.category_status),
        options = listOf(null) + names.keys,
        optionName = { option -> names[option] ?: none },
        selected = selected,
        onSelect = onSelect,
        helper = missing?.let { pluralStringResource(KMR.plurals.category_status_will_add, it, it) }
            ?: stringResource(KMR.strings.category_status_summary).takeIf { selected != null },
    )
}

/** @param chosen what the category itself chose, or null when it follows its main category. */
class CategoryChoice<T>(
    val chosen: T?,
    val onChoose: (T?) -> Unit,
)

@Composable
private fun ReadingModeField(
    main: Category?,
    selected: CategoryReadingMode?,
    onSelect: (CategoryReadingMode?) -> Unit,
) {
    val none = main?.let { stringResource(KMR.strings.category_update_same_as_main, it.name) }
        ?: stringResource(MR.strings.label_default)
    ChoiceField(
        label = stringResource(MR.strings.pref_category_reading_mode),
        options = listOf(null) + CategoryReadingMode.entries,
        optionName = { option -> option?.let { stringResource(ReadingMode.fromPreference(it.flagValue).stringRes) } ?: none },
        selected = selected,
        onSelect = onSelect,
        helper = stringResource(KMR.strings.category_reading_mode_summary).takeIf { selected != null },
    )
}

@Composable
private fun UpdateIntervalField(
    main: Category?,
    selected: CategoryUpdateInterval?,
    onSelect: (CategoryUpdateInterval?) -> Unit,
) {
    val names = mapOf(
        CategoryUpdateInterval.EVERY_UPDATE to stringResource(KMR.strings.category_update_every_time),
        CategoryUpdateInterval.DAILY to stringResource(KMR.strings.category_update_daily),
        CategoryUpdateInterval.THREE_DAYS to stringResource(KMR.strings.category_update_three_days),
        CategoryUpdateInterval.WEEKLY to stringResource(KMR.strings.category_update_weekly),
        CategoryUpdateInterval.MONTHLY to stringResource(KMR.strings.category_update_monthly),
    )
    val sameAsMain = main?.let { stringResource(KMR.strings.category_update_same_as_main, it.name) }
    ChoiceField(
        label = stringResource(KMR.strings.category_update_interval),
        // A main category has nothing to follow, so every update is simply what it does without a choice
        options = if (main != null) listOf(null) + names.keys else names.keys.toList(),
        optionName = { option -> if (option == null) sameAsMain ?: names.getValue(CategoryUpdateInterval.EVERY_UPDATE) else names.getValue(option) },
        selected = selected,
        onSelect = { onSelect(it.takeUnless { main == null && it == CategoryUpdateInterval.EVERY_UPDATE }) },
        helper = stringResource(KMR.strings.category_update_interval_summary).takeIf { selected != null },
    )
}

@Composable
private fun <T> ChoiceField(
    label: String,
    options: List<T>,
    optionName: @Composable (T) -> String,
    selected: T,
    onSelect: (T) -> Unit,
    helper: String?,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled) expanded = it },
    ) {
        OutlinedTextField(
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled),
            value = optionName(selected),
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            supportingText = helper?.let { { Text(it) } },
            singleLine = true,
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionName(option)) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

/** Main categories with sub-categories of their own stay out, as there are only two levels. */
private fun List<Category>.movableInto(mainId: Long): List<Category> =
    mainCategories().filter { it.id != mainId && subCategoriesOf(it.id).isEmpty() }

/** KMK: puts several main categories into [main] at once. */
@Composable
fun CategoryMoveIntoDialog(
    main: Category,
    categories: ImmutableList<Category>,
    onDismissRequest: () -> Unit,
    onMove: (List<Long>) -> Unit,
) {
    val candidates = categories.movableInto(main.id)
    val takenNames = categories.subCategoriesOf(main.id).map { it.name }
    var selected by remember { mutableStateOf(emptySet<Long>()) }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(androidStringResource(R.string.sub_categories_move_title, main.name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                candidates.forEach { category ->
                    val taken = category.name in takenNames
                    val toggle = {
                        selected = if (category.id in selected) selected - category.id else selected + category.id
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(enabled = !taken, role = Role.Checkbox, onClick = toggle),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = category.id in selected, onCheckedChange = { toggle() }, enabled = !taken)
                        Column(Modifier.padding(horizontal = MaterialTheme.padding.small)) {
                            Text(
                                text = category.name,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (taken) DISABLED_ALPHA else 1f),
                            )
                            if (taken) {
                                Text(
                                    text = androidStringResource(
                                        R.string.sub_categories_name_taken,
                                        main.name,
                                        category.name,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected.isNotEmpty(),
                onClick = {
                    // In the order they are listed in
                    onMove(candidates.map { it.id }.filter { it in selected })
                    onDismissRequest()
                },
            ) {
                Text(androidStringResource(R.string.sub_categories_move))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(MR.strings.action_cancel))
            }
        },
    )
}

/**
 * KMK: says what happens to the manga and sub-categories of [category].
 *
 * @param mangaCount for a sub-category, the manga in it; for a main category, the manga in no other category.
 */
@Composable
fun CategoryDeleteWithSubsDialog(
    category: Category,
    categories: ImmutableList<Category>,
    mangaCount: Int,
    onDismissRequest: () -> Unit,
    onDelete: () -> Unit,
) {
    val main = categories.find { it.id == category.parentId }
    val sentences = buildList {
        add(androidStringResource(R.string.sub_categories_delete, category.name))
        if (main != null) {
            if (mangaCount > 0) {
                add(pluralStringResource(R.plurals.sub_categories_delete_manga_stay, mangaCount, mangaCount, main.name))
            }
            return@buildList
        }
        val names = categories.promotedNames(category)
        val (kept, renamed) = categories.subCategoriesOf(category.id).partition { names[it.id] == it.name }
        if (kept.isNotEmpty()) {
            add(
                pluralStringResource(
                    R.plurals.sub_categories_delete_become_main,
                    kept.size,
                    joinNames(kept.map { it.name }),
                ),
            )
        }
        renamed.forEach {
            add(androidStringResource(R.string.sub_categories_delete_renamed, it.name, names.getValue(it.id)))
        }
        if (mangaCount > 0) {
            add(pluralStringResource(R.plurals.sub_categories_delete_to_default, mangaCount, mangaCount))
        }
    }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(MR.strings.delete_category)) },
        text = {
            Text(
                text = sentences.joinToString(" "),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDelete()
                    onDismissRequest()
                },
            ) {
                Text(stringResource(MR.strings.action_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(MR.strings.action_cancel))
            }
        },
    )
}

@Composable
private fun joinNames(names: List<String>): String = if (names.size < 2) {
    names.joinToString()
} else {
    androidStringResource(R.string.sub_categories_list_two, names.dropLast(1).joinToString(), names.last())
}
