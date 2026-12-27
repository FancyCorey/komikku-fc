package eu.kanade.presentation.history.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import eu.kanade.presentation.category.components.CategoryFilterDialog
import eu.kanade.presentation.components.TabbedDialog
import eu.kanade.presentation.components.TabbedDialogPaddings
import eu.kanade.presentation.more.settings.screen.getCategoriesLabel
import eu.kanade.tachiyomi.ui.history.HistorySettingsScreenModel
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.domain.history.service.HistoryPreferences
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.SettingsItemsPaddings
import tachiyomi.presentation.core.components.TriStateItem
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState

@Composable
fun HistoryFilterDialog(
    onDismissRequest: () -> Unit,
    screenModel: HistorySettingsScreenModel,
) {
    TabbedDialog(
        onDismissRequest = onDismissRequest,
        tabTitles = persistentListOf(
            stringResource(MR.strings.action_filter),
        ),
    ) {
        Column(
            modifier = Modifier
                .padding(vertical = TabbedDialogPaddings.Vertical)
                .verticalScroll(rememberScrollState()),
        ) {
            FilterSheet(screenModel = screenModel)
        }
    }
}

@Composable
private fun ColumnScope.FilterSheet(
    screenModel: HistorySettingsScreenModel,
) {
    val filterUnfinishedManga by screenModel.historyPreferences.filterUnfinishedManga.collectAsState()
    TriStateItem(
        label = stringResource(KMR.strings.action_filter_unfinished_manga),
        state = filterUnfinishedManga,
        onClick = { screenModel.toggleFilter(HistoryPreferences::filterUnfinishedManga) },
    )

    val filterUnfinishedChapter by screenModel.historyPreferences.filterUnfinishedChapter.collectAsState()
    TriStateItem(
        label = stringResource(KMR.strings.action_filter_unfinished_chapter),
        state = filterUnfinishedChapter,
        onClick = { screenModel.toggleFilter(HistoryPreferences::filterUnfinishedChapter) },
    )

    val filterNonLibraryManga by screenModel.historyPreferences.filterNonLibraryManga.collectAsState()
    TriStateItem(
        label = stringResource(KMR.strings.action_filter_non_library_entries),
        state = filterNonLibraryManga,
        onClick = { screenModel.toggleFilter(HistoryPreferences::filterNonLibraryManga) },
    )

    CategoriesFilter(screenModel)

    HorizontalDivider(modifier = Modifier.padding(MaterialTheme.padding.small))

    val panoramaCover by screenModel.historyPreferences.usePanoramaCover.collectAsState()

    Row(
        modifier = Modifier
            .clickable { screenModel.toggleSwitch(HistoryPreferences::usePanoramaCover) }
            .fillMaxWidth()
            .padding(horizontal = SettingsItemsPaddings.Horizontal),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = stringResource(KMR.strings.action_panorama_cover),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium,
        )

        Switch(
            checked = panoramaCover,
            onCheckedChange = { screenModel.toggleSwitch(HistoryPreferences::usePanoramaCover) },
        )
    }
}

/** Nothing to choose from without categories, so it isn't shown then. */
@Composable
private fun CategoriesFilter(screenModel: HistorySettingsScreenModel) {
    val categories by screenModel.categories.collectAsState()
    if (categories.isEmpty()) return
    val include = screenModel.libraryPreferences.historyCategoriesInclude
    val exclude = screenModel.libraryPreferences.historyCategoriesExclude
    val included by include.collectAsState()
    val excluded by exclude.collectAsState()

    var showDialog by rememberSaveable { mutableStateOf(false) }
    if (showDialog) {
        CategoryFilterDialog(
            categories = categories,
            include = include,
            exclude = exclude,
            onDismissRequest = { showDialog = false },
        )
    }

    Column(
        modifier = Modifier
            .clickable(role = Role.Button) { showDialog = true }
            .fillMaxWidth()
            .padding(horizontal = SettingsItemsPaddings.Horizontal, vertical = SettingsItemsPaddings.Vertical),
    ) {
        Text(
            text = stringResource(MR.strings.categories),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = if (included.isEmpty() && excluded.isEmpty()) {
                stringResource(MR.strings.all)
            } else {
                getCategoriesLabel(categories, included, excluded)
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
