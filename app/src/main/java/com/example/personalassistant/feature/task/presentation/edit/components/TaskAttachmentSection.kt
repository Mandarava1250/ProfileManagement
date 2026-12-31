package com.example.personalassistant.feature.task.presentation.edit.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.storage.StoredAttachment
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.feature.task.presentation.components.ImageAttachmentPreviewDialog
import com.example.personalassistant.feature.task.presentation.components.TaskAttachmentCard
import com.example.personalassistant.feature.task.presentation.components.isImageAttachment
import com.example.personalassistant.feature.task.presentation.components.openAttachmentExternally

/** 新建 / 编辑任务共用：选择图片或普通文件，并以卡片形式预览、打开或移除。 */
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
    var previewAttachment by remember { mutableStateOf<StoredAttachment?>(null) }
    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) onPicked(uris)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
            Text(
                text = "附件 · ${attachments.size}",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            if (allowEditing) {
                OutlinedButton(
                    onClick = { picker.launch(arrayOf("*/*")) },
                    enabled = !isImporting,
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AttachFile,
                        contentDescription = null,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                    Text("添加附件")
                }
            }
        }
        if (isImporting) {
            Text(
                text = "正在复制附件…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (showSelectedAttachments && attachments.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
            ) {
                attachments.forEach { attachment ->
                    TaskAttachmentCard(
                        attachment = attachment,
                        onClick = {
                            if (attachment.isImageAttachment) previewAttachment = attachment
                            else openAttachmentExternally(context, attachment)
                        },
                        onRemove = if (allowEditing) {
                            { onRemove(attachment.uri) }
                        } else {
                            null
                        },
                        imageMaxHeight = 180.dp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    previewAttachment?.let { attachment ->
        ImageAttachmentPreviewDialog(
            attachment = attachment,
            onDismiss = { previewAttachment = null },
        )
    }
}
