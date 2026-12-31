package com.example.personalassistant.feature.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.example.personalassistant.R
import com.example.personalassistant.feature.settings.dialogs.DoneDialog
import com.example.personalassistant.feature.settings.dialogs.LongPressConfirmDialog
import com.example.personalassistant.feature.settings.dialogs.SuggestBackupBeforeResetDialog
import com.example.personalassistant.feature.settings.sections.AppSettingsSection
import com.example.personalassistant.navigation.Screen
import java.io.InputStream
import kotlinx.coroutines.launch

@Composable
fun AppSettingsScreen(
    navController: NavHostController,
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val snackbarHostState = remember { SnackbarHostState() }
    ModuleSettingsScaffold(
        title = "应用与数据",
        onBack = onBack,
        snackbarHostState = snackbarHostState,
    ) {
        AppSettingsContent(
            navController = navController,
            snackbarHostState = snackbarHostState,
            viewModel = viewModel,
        )
    }
}

/** 汇总设置页和应用专用页共用同一实现，主题、备份和重置状态不会出现两份口径。 */
@Composable
fun AppSettingsContent(
    navController: NavHostController,
    snackbarHostState: SnackbarHostState,
    viewModel: SettingsViewModel = hiltViewModel(),
    handleStatusMessage: Boolean = true,
) {
    val themePreferences by viewModel.themePreferences.collectAsStateWithLifecycle()
    val backupState by viewModel.backupState.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val resetState by viewModel.resetState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var pendingImportStream by remember { mutableStateOf<InputStream?>(null) }
    var showImportConfirm by remember { mutableStateOf(false) }

    if (handleStatusMessage) {
        LaunchedEffect(statusMessage) {
            statusMessage?.let {
                scope.launch { snackbarHostState.showSnackbar(it) }
                viewModel.dismissStatusMessage()
            }
        }
    }

    val openTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            viewModel.setBackupFolderUri(uri.toString())
        }
    }
    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = CreateBackupDocumentContract(),
    ) { uri ->
        if (uri != null) {
            context.contentResolver.openOutputStream(uri)?.let { output ->
                viewModel.exportNow(output) {}
            }
        }
    }
    val launchBackupDocument: () -> Unit = {
        val spec = if (backupState.encryptionEnabled) {
            BackupDocumentSpec(
                mimeType = "application/octet-stream",
                fileName = "cyrene-backup-${System.currentTimeMillis()}.cyrbak",
            )
        } else {
            BackupDocumentSpec(
                mimeType = "application/zip",
                fileName = "cyrene-backup-${System.currentTimeMillis()}.zip",
            )
        }
        createBackupLauncher.launch(spec)
    }
    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            context.contentResolver.openInputStream(uri)?.let { input ->
                pendingImportStream = input
                showImportConfirm = true
            }
        }
    }

    AppSettingsSection(
        themePreferences = themePreferences,
        onThemeModeChange = viewModel::setThemeMode,
        onDynamicColorChange = viewModel::setDynamicColor,
        backupState = backupState,
        onAutoBackupChange = viewModel::setAutoBackup,
        onPickBackupFolder = { openTreeLauncher.launch(null) },
        onBackupNow = launchBackupDocument,
        onPreviewRestore = { navController.navigate(Screen.BackupPreview.route) },
        onQuickRestore = { openBackupLauncher.launch(BackupMimeTypes.ACCEPTED) },
        onEnablePassphraseEncryption = viewModel::enablePassphraseEncryption,
        onEnableDeviceKeyEncryption = viewModel::enableDeviceKeyEncryption,
        onDisableBackupEncryption = viewModel::disableBackupEncryption,
        resetRunning = resetState is SettingsViewModel.ResetUiState.Running,
        onRequestReset = viewModel::requestReset,
        onOpenAppearance = { navController.navigate(Screen.Appearance.route) },
    )

    if (showImportConfirm) {
        AlertDialog(
            onDismissRequest = {
                pendingImportStream?.close()
                pendingImportStream = null
                showImportConfirm = false
            },
            title = { Text(stringResource(R.string.import_replace_confirm_title)) },
            text = { Text(stringResource(R.string.import_replace_confirm_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val stream = pendingImportStream
                        pendingImportStream = null
                        showImportConfirm = false
                        if (stream != null) viewModel.importNow(stream) {}
                    },
                ) {
                    Text(stringResource(R.string.action_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingImportStream?.close()
                        pendingImportStream = null
                        showImportConfirm = false
                    },
                ) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    when (val state = resetState) {
        is SettingsViewModel.ResetUiState.Idle -> Unit
        is SettingsViewModel.ResetUiState.SuggestBackup -> SuggestBackupBeforeResetDialog(
            onBackupThenReset = {
                launchBackupDocument()
                viewModel.cancelReset()
            },
            onSkipBackup = viewModel::skipBackupAndReset,
            onCancel = viewModel::cancelReset,
        )
        is SettingsViewModel.ResetUiState.LongPress -> LongPressConfirmDialog(
            onLongPressComplete = viewModel::confirmResetAfterLongPress,
            onCancel = viewModel::cancelReset,
        )
        is SettingsViewModel.ResetUiState.Running -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.reset_clearing_progress)) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text("正在清空 25 张表与全部偏好，请稍候。")
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {},
        )
        is SettingsViewModel.ResetUiState.Done -> DoneDialog(
            allSucceeded = state.report.allSucceeded,
            detail = "db=${state.report.databaseCleared}, " +
                "ds=${state.report.datastoreCleared}, " +
                "att=${state.report.attachmentsCleared}, " +
                "avt=${state.report.avatarsCleared}, " +
                "avtFail=${state.report.avatarDeleteFailures}",
            avatarDeleteFailures = state.report.avatarDeleteFailures,
            onAck = viewModel::acknowledgeResetDone,
        )
    }
}
