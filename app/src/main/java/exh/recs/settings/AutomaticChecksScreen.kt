package exh.recs.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.core.model.rememberNavigatorScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.more.settings.widget.SwitchPreferenceWidget
import eu.kanade.presentation.more.settings.widget.TextPreferenceWidget
import eu.kanade.presentation.util.Screen
import exh.recs.evaluation.SOURCE_CHECK_STATUS_ANCHOR
import exh.recs.evaluation.SourceAutoRecheckPolicy
import exh.recs.evaluation.SourceAutoRecheckScheduler
import exh.recs.evaluation.SourceCheckScreen
import exh.recs.evaluation.SourceEvaluationDialogs
import exh.recs.evaluation.SourceEvaluationScreen
import exh.recs.evaluation.SourceEvaluationScreenModel
import exh.recs.evaluation.SourceEvaluationUpdateResultsDialog
import exh.recs.evaluation.sourceEvaluationInstallerItems
import exh.recs.evaluation.sourceEvaluationInstallerKeys
import exh.recs.evaluation.sourceEvaluationLeftoverItem
import exh.recs.evaluation.sourceEvaluationLeftoverKeys
import exh.recs.evaluation.sourceEvaluationUpdateItems
import exh.recs.evaluation.sourceEvaluationUpdateKeys
import exh.util.PreferenceJournalActionType
import exh.util.PreferenceUndoJournal
import exh.util.PreferenceUndoRecorder
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import tachiyomi.core.common.preference.Preference
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.DateFormat
import java.util.Date

// KMK v0.9.4 -->
/**
 * "Automatic checks": re-checks the sources you have installed on a schedule you set. It is off until turned on and never
 * installs anything (see [SourceAutoRecheckPolicy]). It used to be a section of [FindNewSourcesScreen], which is about
 * sources you don't have yet. The preference keys, scheduler and Action History entries are unchanged.
 */
class AutomaticChecksScreen(
    /** A settings-search result scrolls to this row; options hidden while the check is off land on its switch. */
    private val anchor: String? = null,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val navigateUp = rememberRecommendationSettingsNavigateUp(navigator)
        val context = LocalContext.current
        val preferences = remember { Injekt.get<SourcePreferences>() }
        val appContext = context.applicationContext
        val autoEnabledPref = remember { preferences.recommendationAutoRecheckEnabled() }
        val intervalPref = remember { preferences.recommendationAutoRecheckIntervalDays() }
        val unmeteredPref = remember { preferences.recommendationAutoRecheckUnmeteredOnly() }
        val batteryPref = remember { preferences.recommendationAutoRecheckBatteryGuard() }
        val applyPref = remember { preferences.recommendationAutoRecheckApplyToForYou() }
        val autoEnabled by autoEnabledPref.collectAsState()
        val intervalDays by intervalPref.collectAsState()
        val unmeteredOnly by unmeteredPref.collectAsState()
        val batteryGuard by batteryPref.collectAsState()
        val applyToForYou by applyPref.collectAsState()
        if (autoEnabled) {
            LaunchedEffect(appContext, preferences) {
                SourceAutoRecheckScheduler.ensureScheduled(appContext, preferences)
            }
        }
        var showIntervalDialog by rememberSaveable { mutableStateOf(false) }
        val lazyListState = rememberLazyListState()
        val itemKeysInOrder = remember(autoEnabled) {
            listOf("auto_recheck_enabled") + (if (autoEnabled) AUTO_RECHECK_DEPENDENT_KEYS else emptyList())
        }
        val resolvedAnchor = if (!autoEnabled && anchor in AUTO_RECHECK_DEPENDENT_KEYS) "auto_recheck_enabled" else anchor
        ScrollToAnchorEffect(lazyListState, itemKeysInOrder, resolvedAnchor)

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(KMR.strings.rec_hub_automatic_checks),
                    navigateUp = navigateUp,
                    scrollBehavior = scrollBehavior,
                    actions = {
                        AppBarActions(
                            persistentListOf(
                                AppBar.Action(
                                    title = stringResource(KMR.strings.rec_settings_search),
                                    icon = Icons.Outlined.Search,
                                    onClick = { navigator.push(RecommendationSettingsSearchScreen()) },
                                ),
                            ),
                        )
                    },
                )
            },
        ) { contentPadding ->
            LazyColumn(state = lazyListState, contentPadding = contentPadding) {
                item(key = "auto_recheck_enabled") {
                    SwitchPreferenceWidget(
                        title = stringResource(KMR.strings.rec_auto_recheck),
                        subtitle = stringResource(KMR.strings.rec_auto_recheck_summary),
                        checked = autoEnabled,
                        onCheckedChanged = {
                            journalled(preferences, "autoRecheckEnabled", autoEnabledPref, it) {
                                SourceAutoRecheckScheduler.sync(appContext, preferences)
                            }
                        },
                    )
                }
                if (autoEnabled) {
                    item(key = "auto_recheck_interval") {
                        val every = pluralStringResource(KMR.plurals.rec_auto_recheck_every_days, count = intervalDays, intervalDays)
                        val scheduleFlow = remember(appContext) { SourceAutoRecheckScheduler.observeSchedule(appContext) }
                        val schedule by scheduleFlow.collectAsStateWithLifecycle(SourceAutoRecheckScheduler.Schedule())
                        val nextDue = schedule.nextMillis
                        val now by produceState(System.currentTimeMillis(), nextDue) {
                            value = System.currentTimeMillis()
                            if (nextDue != null && nextDue > value) {
                                delay(nextDue - value)
                                value = System.currentTimeMillis()
                            }
                        }
                        TextPreferenceWidget(
                            title = stringResource(KMR.strings.rec_auto_recheck_interval),
                            subtitle = when {
                                schedule.running -> stringResource(KMR.strings.rec_auto_recheck_interval_running, every)
                                schedule.isDue(now) -> stringResource(KMR.strings.rec_auto_recheck_interval_due, every)
                                nextDue != null -> stringResource(
                                    KMR.strings.rec_auto_recheck_interval_next,
                                    every,
                                    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(nextDue)),
                                )
                                else -> every
                            },
                            onPreferenceClick = { showIntervalDialog = true },
                        )
                    }
                    item(key = "auto_recheck_unmetered") {
                        SwitchPreferenceWidget(
                            title = stringResource(KMR.strings.rec_auto_recheck_unmetered),
                            subtitle = stringResource(KMR.strings.rec_auto_recheck_unmetered_summary),
                            checked = unmeteredOnly,
                            onCheckedChanged = {
                                journalled(preferences, "autoRecheckUnmeteredOnly", unmeteredPref, it) {
                                    SourceAutoRecheckScheduler.sync(appContext, preferences)
                                }
                            },
                        )
                    }
                    item(key = "auto_recheck_apply") {
                        SwitchPreferenceWidget(
                            title = stringResource(KMR.strings.rec_auto_recheck_apply),
                            subtitle = stringResource(KMR.strings.rec_auto_recheck_apply_summary),
                            checked = applyToForYou,
                            onCheckedChanged = { journalled(preferences, "autoRecheckApplyToForYou", applyPref, it) },
                        )
                    }
                    item(key = "auto_recheck_battery") {
                        SwitchPreferenceWidget(
                            title = stringResource(KMR.strings.rec_auto_recheck_battery),
                            subtitle = stringResource(KMR.strings.rec_auto_recheck_battery_summary),
                            checked = batteryGuard,
                            onCheckedChanged = {
                                journalled(preferences, "autoRecheckBatteryGuard", batteryPref, it) {
                                    SourceAutoRecheckScheduler.sync(appContext, preferences)
                                }
                            },
                        )
                    }
                }
            }
        }

        if (showIntervalDialog) {
            AutoRecheckIntervalDialog(
                currentDays = intervalDays,
                onDismiss = { showIntervalDialog = false },
                onConfirm = { days ->
                    journalled(preferences, "autoRecheckIntervalDays", intervalPref, SourceAutoRecheckPolicy.coerceIntervalDays(days)) {
                        SourceAutoRecheckScheduler.sync(appContext, preferences)
                    }
                    showIntervalDialog = false
                },
            )
        }
    }
}

/** Writes [newValue] and records it in Action History, so the change can be undone like other recommendation settings. */
internal fun <T> journalled(
    preferences: SourcePreferences,
    identityKey: String,
    preference: Preference<T>,
    newValue: T,
    onChanged: () -> Unit = {},
) {
    val entry = PreferenceUndoRecorder.buildPreferenceEntry(
        preferences,
        PreferenceJournalActionType.AUTO_RECHECK,
        identityKey,
        preference,
        preference.get(),
        newValue,
    )
    preference.set(newValue)
    onChanged()
    entry?.let {
        PreferenceUndoJournal.record(
            it.copy(restore = { value ->
                it.restore(value)
                onChanged()
            }),
        )
    }
}

/** Options that only apply while Check automatically is on; hidden otherwise. */
private val AUTO_RECHECK_DEPENDENT_KEYS = listOf(
    "auto_recheck_interval",
    "auto_recheck_unmetered",
    "auto_recheck_apply",
    "auto_recheck_battery",
)

@Composable
private fun AutoRecheckIntervalDialog(
    currentDays: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val startsCustom = !SourceAutoRecheckPolicy.isPreset(currentDays)
    var selectedPreset by rememberSaveable { mutableStateOf(if (startsCustom) null else currentDays) }
    var customText by rememberSaveable { mutableStateOf(currentDays.toString()) }
    val customDays = customText.toIntOrNull()
    val customValid = customDays != null && customDays in SourceAutoRecheckPolicy.MIN_INTERVAL_DAYS..SourceAutoRecheckPolicy.MAX_INTERVAL_DAYS
    val chosen = selectedPreset ?: customDays

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(KMR.strings.rec_auto_recheck_interval)) },
        text = {
            Column {
                Text(
                    text = stringResource(KMR.strings.rec_auto_recheck_dialog_hint),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = MaterialTheme.padding.small),
                )
                SourceAutoRecheckPolicy.PRESET_DAYS.forEach { days ->
                    IntervalOptionRow(
                        label = pluralStringResource(KMR.plurals.rec_auto_recheck_every_days, count = days, days),
                        selected = selectedPreset == days,
                        onSelect = { selectedPreset = days },
                    )
                }
                IntervalOptionRow(
                    label = stringResource(KMR.strings.rec_auto_recheck_custom),
                    selected = selectedPreset == null,
                    onSelect = { selectedPreset = null },
                )
                if (selectedPreset == null) {
                    OutlinedTextField(
                        value = customText,
                        onValueChange = { customText = it.filter(Char::isDigit).take(3) },
                        label = { Text(stringResource(KMR.strings.rec_auto_recheck_custom_days)) },
                        singleLine = true,
                        isError = !customValid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth().padding(top = MaterialTheme.padding.small),
                    )
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(MR.strings.action_cancel)) } },
        confirmButton = {
            TextButton(
                enabled = selectedPreset != null || customValid,
                onClick = { chosen?.let(onConfirm) },
            ) { Text(stringResource(MR.strings.action_ok)) }
        },
    )
}

@Composable
private fun IntervalOptionRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
// KMK <--
