package com.example.personalassistant.feature.settings.sections

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.personalassistant.R
import com.example.personalassistant.core.backup.crypto.BackupEncryptionMode
import com.example.personalassistant.core.ui.components.GroupEntryRow
import com.example.personalassistant.feature.settings.BackupPreferencesUi
import com.example.personalassistant.feature.settings.dialogs.BackupEncryptionDialog
import com.example.personalassistant.feature.settings.theme.ThemeMode
import com.example.personalassistant.feature.settings.theme.ThemePreferences

/** 应用级设置：主题、备份、系统权限与数据重置；不包含任何业务模块配置。 */
@Composable
fun AppSettingsSection(
    themePreferences: ThemePreferences,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    backupState: BackupPreferencesUi,
    onAutoBackupChange: (Boolean) -> Unit,
    onPickBackupFolder: () -> Unit,
    onBackupNow: () -> Unit,
    onPreviewRestore: () -> Unit,
    onQuickRestore: () -> Unit,
    onEnablePassphraseEncryption: (String, String) -> Unit,
    onEnableDeviceKeyEncryption: () -> Unit,
    onDisableBackupEncryption: () -> Unit,
    resetRunning: Boolean,
    onRequestReset: () -> Unit,
    onOpenAppearance: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showEncryptionDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        GroupEntryRow(
            title = "外观",
            value = "主题模式 · 主题色 · 背景",
            valueMuted = true,
            icon = { SectionIcon(Icons.Rounded.Palette) },
            onClick = onOpenAppearance,
        )
        GroupEntryRow(
            title = "主题模式",
            value = themeModeLabel(themePreferences.themeMode),
            icon = { SectionIcon(Icons.Rounded.WbSunny) },
            onClick = { showThemeDialog = true },
        )
        SettingSwitchRow(
            icon = Icons.Rounded.Palette,
            title = "动态配色",
            checked = themePreferences.dynamicColor,
            onCheckedChange = onDynamicColorChange,
        )
        SettingSwitchRow(
            icon = Icons.Rounded.Backup,
            title = "自动备份",
            checked = backupState.autoBackupEnabled,
            onCheckedChange = onAutoBackupChange,
        )
        GroupEntryRow(
            title = "备份目录",
            value = if (backupState.hasFolderSelected) "更改目录" else "选择目录",
            valueMuted = true,
            icon = { SectionIcon(Icons.Rounded.FolderOpen) },
            onClick = onPickBackupFolder,
        )
        GroupEntryRow(
            title = "立即备份",
            icon = { SectionIcon(Icons.Rounded.Backup) },
            onClick = onBackupNow,
        )
        GroupEntryRow(
            title = "预览后导入",
            icon = { SectionIcon(Icons.Rounded.Restore) },
            onClick = onPreviewRestore,
        )
        GroupEntryRow(
            title = "快速替换",
            icon = { SectionIcon(Icons.Rounded.Restore) },
            onClick = onQuickRestore,
        )
        SettingSwitchRow(
            icon = Icons.Rounded.Security,
            title = stringResource(R.string.backup_encryption_title),
            checked = backupState.encryptionEnabled,
            onCheckedChange = { enabled ->
                if (enabled) showEncryptionDialog = true else onDisableBackupEncryption()
            },
        )
        if (backupState.encryptionEnabled &&
            backupState.encryptionMode == BackupEncryptionMode.PASSPHRASE &&
            !backupState.encryptionHasPassphrase
        ) {
            GroupEntryRow(
                title = stringResource(R.string.backup_encryption_set_passphrase),
                icon = { SectionIcon(Icons.Rounded.Security) },
                onClick = { showEncryptionDialog = true },
            )
        }
        if (!backupState.neverBackedUp) {
            Text(
                text = "上次备份：${formatTimestamp(backupState.lastBackupAt)}",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        NotificationPermissionSection()
        ExactAlarmPermissionSection()

        SettingDangerRow(
            title = if (resetRunning) "正在清除…" else "清除全部数据",
            enabled = !resetRunning,
            onClick = onRequestReset,
        )
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text("主题模式") },
            text = {
                Column {
                    ThemeMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onThemeModeChange(mode)
                                    showThemeDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = themePreferences.themeMode == mode,
                                onClick = null,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(themeModeLabel(mode))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) { Text("取消") }
            },
        )
    }

    if (showEncryptionDialog) {
        BackupEncryptionDialog(
            initialMode = backupState.encryptionMode,
            onConfirmPassphrase = { passphrase, confirm ->
                showEncryptionDialog = false
                onEnablePassphraseEncryption(passphrase, confirm)
            },
            onConfirmDeviceKey = {
                showEncryptionDialog = false
                onEnableDeviceKeyEncryption()
            },
            onDismiss = { showEncryptionDialog = false },
        )
    }
}

/** 「我」模块自己的设置；只包含个人学业展示相关配置。 */
@Composable
fun MeSettingsSection(
    onOpenGpaRule: () -> Unit,
    onOpenProfile: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (onOpenProfile != null) {
            GroupEntryRow(
                title = "个人资料",
                value = "头像与昵称",
                valueMuted = true,
                icon = { SectionIcon(Icons.Rounded.Person) },
                onClick = onOpenProfile,
            )
        }
        GroupEntryRow(
            title = "GPA 规则",
            value = "绩点换算表与上限",
            valueMuted = true,
            icon = { SectionIcon(Icons.Rounded.ShowChart) },
            onClick = onOpenGpaRule,
        )
    }
}

@Composable
private fun SectionIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.outline,
        modifier = Modifier.size(20.dp),
    )
}

private fun themeModeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.LIGHT -> "浅色"
    ThemeMode.DARK -> "深色"
    ThemeMode.SYSTEM -> "跟随系统"
}
