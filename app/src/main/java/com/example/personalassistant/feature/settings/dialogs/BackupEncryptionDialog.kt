package com.example.personalassistant.feature.settings.dialogs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.personalassistant.R
import com.example.personalassistant.core.backup.crypto.BackupEncryptionMode

/**
 * Phase 30 P7.1：开启备份加密的弹窗。
 *
 * ## 两种模式
 * - **口令模式**：用户自己设口令，PBKDF2 派生密钥。换设备也能用口令恢复。
 * - **免口令模式**：直接用 Android Keystore 里不可导出的设备密钥。
 *   不用记口令，但**换设备就打不开**——所以这个选项的说明文字必须写清楚。
 *
 * ## 口令不落明文
 * 这里拿到的口令字符串只用来校验「两次输入一致」，真正入库走
 * [com.example.personalassistant.feature.settings.SettingsViewModel.enablePassphraseEncryption]，
 * 由它交给 Keystore 加密后再写 DataStore。
 */
@Composable
fun BackupEncryptionDialog(
    initialMode: BackupEncryptionMode = BackupEncryptionMode.PASSPHRASE,
    onConfirmPassphrase: (passphrase: String, confirm: String) -> Unit,
    onConfirmDeviceKey: () -> Unit,
    onDismiss: () -> Unit,
) {
    var mode by remember { mutableStateOf(initialMode) }
    var passphrase by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }

    // 两次输入不一致 / 为空时禁用「确定」——
    // 与其在弹窗里弹一句错，不如让按钮直接点不动（但仍给出提示文字）。
    val mismatch = confirm.isNotEmpty() && passphrase != confirm
    val canConfirm = when (mode) {
        BackupEncryptionMode.PASSPHRASE ->
            passphrase.isNotEmpty() && confirm.isNotEmpty() && !mismatch
        BackupEncryptionMode.DEVICE_KEY -> true
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_encryption_dialog_title)) },
        text = {
            Column {
                // ===== 模式一：口令 =====
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = mode == BackupEncryptionMode.PASSPHRASE,
                        onClick = { mode = BackupEncryptionMode.PASSPHRASE },
                    )
                    Column(modifier = Modifier.padding(start = 4.dp)) {
                        Text(
                            stringResource(R.string.backup_encryption_mode_passphrase),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            stringResource(R.string.backup_encryption_mode_passphrase_desc),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                // ===== 模式二：免口令（本机密钥）=====
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = mode == BackupEncryptionMode.DEVICE_KEY,
                        onClick = { mode = BackupEncryptionMode.DEVICE_KEY },
                    )
                    Column(modifier = Modifier.padding(start = 4.dp)) {
                        Text(
                            stringResource(R.string.backup_encryption_mode_device_key),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            stringResource(R.string.backup_encryption_mode_device_key_desc),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                // ===== 口令输入 =====
                if (mode == BackupEncryptionMode.PASSPHRASE) {
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text(stringResource(R.string.backup_encryption_passphrase_label)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                    )
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { confirm = it },
                        label = {
                            Text(stringResource(R.string.backup_encryption_passphrase_confirm_label))
                        },
                        singleLine = true,
                        isError = mismatch,
                        supportingText = if (mismatch) {
                            { Text(stringResource(R.string.backup_encryption_mismatch)) }
                        } else {
                            null
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (mode == BackupEncryptionMode.PASSPHRASE) {
                        onConfirmPassphrase(passphrase, confirm)
                    } else {
                        onConfirmDeviceKey()
                    }
                },
                enabled = canConfirm,
            ) { Text(stringResource(R.string.backup_encryption_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.backup_encryption_cancel))
            }
        },
    )
}
