package com.example.personalassistant.feature.task.presentation.edit.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.personalassistant.core.share.ShareLauncher
import com.example.personalassistant.core.storage.StoredAttachment
import com.example.personalassistant.core.ui.theme.AppSpacing
import java.io.File

/** 新建 / 编辑任务共用：选择图片或普通文件、显示名称、打开或移除。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskAttachmentSection(
    attachments: List<StoredAttachment>,
    isImporting: Boolean = false,
    onPicked: (List<Uri>) -> Unit,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
    allowEditing: Boolean = true,
    showSelectedAttachments: Boolean = true,
) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) onPicked(uris)
    }

    Row(
        modifier = modifier.padding(horizontal = AppSpacing.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
        Text("附件", style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
        if (allowEditing) {
            OutlinedButton(
                onClick = { picker.launch(arrayOf("*/*")) },
                enabled = !isImporting,
            ) {
                Icon(Icons.Rounded.AttachFile, contentDescription = null)
                Text("添加附件", modifier = Modifier.padding(start = AppSpacing.xs))
            }
        }
        if (isImporting) {
            Text(
                text = "正在复制…",
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = androidx.compose.material3.MaterialTheme.colorScheme.outline,
            )
        }
    }
    if (showSelectedAttachments && attachments.isNotEmpty()) {
        FlowRow(
            modifier = Modifier.padding(horizontal = AppSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        ) {
            attachments.forEach { attachment ->
                InputChip(
                    selected = false,
                    onClick = { openAttachment(context, attachment) },
                    label = {
                        Text(
                            text = attachment.displayName,
                            maxLines = 1,
                        )
                    },
                    trailingIcon = if (allowEditing) {
                        {
                            androidx.compose.material3.IconButton(
                                onClick = { onRemove(attachment.uri) },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "移除 ${attachment.displayName}",
                                )
                            }
                        }
                    } else null,
                )
            }
        }
    }
}

private fun openAttachment(context: Context, attachment: StoredAttachment) {
    val file = Uri.parse(attachment.uri).path?.let(::File) ?: return
    if (!file.isFile) {
        Toast.makeText(context, "附件文件不存在", Toast.LENGTH_SHORT).show()
        return
    }
    val uri = runCatching {
        FileProvider.getUriForFile(
            context,
            ShareLauncher.fileProviderAuthority(context),
            file,
        )
    }.getOrNull() ?: run {
        Toast.makeText(context, "附件路径无效", Toast.LENGTH_SHORT).show()
        return
    }
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, attachment.mimeType ?: "*/*")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "没有可打开此文件的应用", Toast.LENGTH_SHORT).show()
    }
}
