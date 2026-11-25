package eu.kanade.presentation.more.settings.screen.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.work.WorkInfo
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.WarningBanner
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.backup.create.BackupCreateJob
import eu.kanade.tachiyomi.data.backup.create.BackupCreator
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import eu.kanade.tachiyomi.util.export.BackupCleanupRecoveryStore
import eu.kanade.tachiyomi.util.export.SafArtifactOutcome
import eu.kanade.tachiyomi.util.system.DeviceUtil
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.LabeledCheckbox
import tachiyomi.presentation.core.components.LazyColumnWithAction
import tachiyomi.presentation.core.components.SectionCard
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

class CreateBackupScreen : Screen() {

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val model = rememberScreenModel { CreateBackupScreenModel() }
        val state by model.state.collectAsState()
        val scope = rememberCoroutineScope()

        var pendingPicker by rememberSaveable(stateSaver = PendingBackupPicker.Saver) {
            mutableStateOf<PendingBackupPicker?>(null)
        }
        var unclaimedDocuments by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
        val chooseBackupDir = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("application/*"),
        ) { uri ->
            val pending = pendingPicker
            pendingPicker = null
            handleBackupPickerResult(
                pending = pending,
                uri = uri,
                cancel = BackupCleanupRecoveryStore::cancelReservation,
                start = { request, document -> model.createBackup(context, request, document) },
                preserve = { document ->
                    if (BackupCleanupRecoveryStore.canOfferUnclaimedDocument(document)) {
                        val path = document.toString()
                        if (path !in unclaimedDocuments) unclaimedDocuments = ArrayList(unclaimedDocuments + path)
                    } else {
                        context.toast(KMR.strings.generic_export_cleanup_unresolved_body)
                    }
                },
            )
        }

        unclaimedDocuments.firstOrNull()?.let { document ->
            var removing by remember(document) { mutableStateOf(false) }
            val keep = { unclaimedDocuments = ArrayList(unclaimedDocuments - document) }
            AlertDialog(
                onDismissRequest = { if (!removing) keep() },
                title = { Text(stringResource(KMR.strings.generic_export_cleanup_unresolved_title)) },
                text = { Text(stringResource(KMR.strings.generic_export_cleanup_unresolved_body)) },
                confirmButton = {
                    TextButton(
                        enabled = !removing,
                        onClick = {
                            removing = true
                            scope.launch {
                                val removed = withIOContext {
                                    BackupCleanupRecoveryStore.removeUnclaimedDocument(context, document.toUri())
                                }
                                removing = false
                                if (removed) {
                                    keep()
                                    context.toast(KMR.strings.extension_export_cleanup_removed)
                                } else {
                                    context.toast(KMR.strings.extension_export_cleanup_failed)
                                }
                            }
                        },
                    ) { Text(stringResource(KMR.strings.extension_export_cleanup_remove)) }
                },
                dismissButton = {
                    TextButton(enabled = !removing, onClick = keep) {
                        Text(stringResource(KMR.strings.extension_export_cleanup_keep))
                    }
                },
            )
        }

        LaunchedEffect(Unit) {
            model.navigateBack.collectLatest { navigator.pop() }
        }

        Scaffold(
            topBar = {
                AppBar(
                    title = stringResource(MR.strings.pref_create_backup),
                    navigateUp = navigator::pop,
                    scrollBehavior = it,
                )
            },
        ) { contentPadding ->
            LazyColumnWithAction(
                contentPadding = contentPadding,
                actionLabel = stringResource(MR.strings.action_create),
                actionEnabled = state.options.canCreate() && pendingPicker == null && unclaimedDocuments.isEmpty(),
                onClickAction = {
                    if (pendingPicker != null || unclaimedDocuments.isNotEmpty()) return@LazyColumnWithAction
                    if (!BackupCreateJob.isManualJobRunning(context)) {
                        val operationId = BackupCleanupRecoveryStore.beginOperation()
                        if (operationId == null) {
                            context.toast(KMR.strings.saf_export_operation_pending)
                        } else {
                            try {
                                pendingPicker = PendingBackupPicker(operationId, state.options)
                                chooseBackupDir.launch(BackupCreator.getFilename())
                            } catch (e: ActivityNotFoundException) {
                                BackupCleanupRecoveryStore.cancelReservation(operationId)
                                pendingPicker = null
                                context.toast(MR.strings.file_picker_error)
                            }
                        }
                    } else {
                        context.toast(MR.strings.backup_in_progress)
                    }
                },
            ) {
                if (DeviceUtil.isMiui && DeviceUtil.isMiuiOptimizationDisabled()) {
                    item {
                        WarningBanner(MR.strings.restore_miui_warning)
                    }
                }

                item {
                    SectionCard(MR.strings.label_library) {
                        Options(BackupOptions.libraryOptions, state, model)
                    }
                }

                item {
                    SectionCard(MR.strings.label_settings) {
                        Options(BackupOptions.settingsOptions, state, model)
                    }
                }
            }
        }
    }

    @Composable
    private fun Options(
        options: ImmutableList<BackupOptions.Entry>,
        state: CreateBackupScreenModel.State,
        model: CreateBackupScreenModel,
    ) {
        options.forEach { option ->
            LabeledCheckbox(
                label = stringResource(option.label),
                checked = option.getter(state.options),
                onCheckedChange = {
                    model.toggle(option.setter, it)
                },
                enabled = option.enabled(state.options),
            )
        }
    }
}

private class CreateBackupScreenModel : StateScreenModel<CreateBackupScreenModel.State>(State()) {

    private val _navigateBack = Channel<Unit>(Channel.CONFLATED)
    val navigateBack: Flow<Unit> = _navigateBack.receiveAsFlow()

    fun toggle(setter: (BackupOptions, Boolean) -> BackupOptions, enabled: Boolean) {
        mutableState.update {
            it.copy(
                options = setter(it.options, enabled),
            )
        }
    }

    // This write is
    // launched in `ProcessLifecycleOwner`'s application-process-scoped `lifecycleScope`, not
    // `screenModelScope` -- if it ran in `screenModelScope`, navigating away from this screen would
    // cancel the coroutine that polls `BackupCreateJob` to a terminal state, even though the
    // underlying WorkManager job itself keeps running. `ProcessLifecycleOwner.lifecycleScope` is
    // cancelled only when the app process itself is torn down, matching the actual lifetime of the
    // WorkManager job this tracks. The request carries the options confirmed before opening the picker.
    fun createBackup(context: Context, request: PendingBackupPicker, uri: Uri): Boolean {
        val (operationId, options) = request
        if (!BackupCleanupRecoveryStore.isCurrentReservation(operationId)) return false
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: SecurityException) {
            return false
        } catch (_: IllegalArgumentException) {
            return false
        }
        if (!BackupCleanupRecoveryStore.registerPickerUri(operationId, uri)) return false
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            val outcome = BackupCleanupRecoveryStore.performWrite(operationId) {
                // Durably mark the enqueue attempt BEFORE startNow -- if the process dies between
                // this call and startNow actually enqueuing the WorkManager job, startup reconciliation
                // must never assume no backup was ever attempted (see BackupEnqueueState).
                check(BackupCleanupRecoveryStore.markEnqueueAttempted(operationId)) {
                    "Backup recovery state could not be persisted"
                }
                val id = BackupCreateJob.startNow(context, uri, options)
                BackupCleanupRecoveryStore.attachWorkRequest(operationId, id)
                backupJobOutcomeFor(BackupCreateJob.awaitManualJobTerminalState(context, id))
            }
            if (outcome == SafArtifactOutcome.SUCCESS) {
                // A successful backup is never offered for cleanup and never presented as reversible -- clear
                // the recovery-store entry immediately and let the current screen navigate back.
                BackupCleanupRecoveryStore.clear(operationId)
                _navigateBack.trySend(Unit)
            }
            // Any other outcome leaves the offer retained in BackupCleanupRecoveryStore (set by
            // performWrite above) so BackupCleanupRecoveryDialog -- rendered at the application
            // composition root, reachable regardless of which screen is currently active -- can offer
            // Remove/Keep. This screen does not force navigation away on a non-Success outcome.
        }
        return true
    }

    @Immutable
    data class State(
        val options: BackupOptions = BackupOptions(),
    )
}

internal data class PendingBackupPicker(val operationId: String, val options: BackupOptions) {
    companion object {
        val Saver = listSaver<PendingBackupPicker?, Any>(
            save = { pending ->
                if (pending == null) emptyList() else listOf(pending.operationId, pending.options.asBooleanArray())
            },
            restore = { PendingBackupPicker(it[0] as String, BackupOptions.fromBooleanArray(it[1] as BooleanArray)) },
        )
    }
}

internal fun handleBackupPickerResult(
    pending: PendingBackupPicker?,
    uri: Uri?,
    cancel: (String) -> Unit,
    start: (PendingBackupPicker, Uri) -> Boolean,
    preserve: (Uri) -> Unit,
) {
    if (uri != null && pending != null && start(pending, uri)) return
    pending?.let { cancel(it.operationId) }
    if (uri != null) preserve(uri)
}

// Extracted so the WorkInfo.State ->
// SafArtifactOutcome mapping has direct, non-instrumented test coverage. A null state
// (WorkManager has no record at all, e.g. a pruned or KEEP-dropped enqueue) or any other
// non-terminal state observed at this point is honestly unresolved, not evidence that the
// picker-created destination is empty and safe to remove.
internal fun backupJobOutcomeFor(state: WorkInfo.State?): SafArtifactOutcome = when (state) {
    WorkInfo.State.SUCCEEDED -> SafArtifactOutcome.SUCCESS
    WorkInfo.State.FAILED -> SafArtifactOutcome.FAILED
    WorkInfo.State.CANCELLED -> SafArtifactOutcome.CANCELLED
    else -> SafArtifactOutcome.UNRESOLVED
}
