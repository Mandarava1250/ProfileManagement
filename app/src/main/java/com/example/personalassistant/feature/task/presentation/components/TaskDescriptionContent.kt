package com.example.personalassistant.feature.task.presentation.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.personalassistant.core.share.ShareLauncher
import com.example.personalassistant.core.storage.ATTACHMENT_PLACEHOLDER
import com.example.personalassistant.core.storage.StoredAttachment
import com.example.personalassistant.core.storage.normalizeDescriptionAttachments
import com.example.personalassistant.core.ui.theme.AppRadii
import com.example.personalassistant.core.ui.theme.AppSpacing
import java.io.File

/** 描述里的图片节点与文件节点。编辑页使用同一顺序的文本节点，详情页按此组件展示。 */
@Composable
internal fun TaskDescriptionContent(
    description: String?,
    attachments: List<StoredAttachment>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val normalized = remember(description, attachments) {
        normalizeDescriptionAttachments(description.orEmpty(), attachments.size)
    }
    var preview by remember { mutableStateOf<StoredAttachment?>(null) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
        val parts = normalized.split(ATTACHMENT_PLACEHOLDER)
        parts.forEachIndexed { index, text ->
            if (text.isNotEmpty()) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (index < parts.lastIndex) {
                attachments.getOrNull(index)?.let { attachment ->
                    DescriptionAttachmentNode(
                        attachment = attachment,
                        onClick = {
                            if (attachment.isImageAttachment) preview = attachment
                            else openAttachmentExternally(context, attachment)
                        },
                    )
                }
            }
        }
    }

    preview?.let { attachment ->
        ImageAttachmentPreviewDialog(
            attachment = attachment,
            onDismiss = { preview = null },
        )
    }
}

@Composable
private fun DescriptionAttachmentNode(
    attachment: StoredAttachment,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(AppRadii.card)
    if (attachment.isImageAttachment) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Image,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(32.dp),
            )
            AsyncImage(
                model = attachment.localFile(),
                contentDescription = "查看图片 ${attachment.displayName}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(150.dp),
            )
        }
    } else {
        Surface(
            onClick = onClick,
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = AppSpacing.sm, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Description,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = attachment.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
internal fun ImageAttachmentPreviewDialog(
    attachment: StoredAttachment,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(AppRadii.hero),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier.padding(AppSpacing.md),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
                Text(
                    text = attachment.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                AsyncImage(
                    model = attachment.localFile(),
                    contentDescription = attachment.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 520.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text("关闭")
                }
            }
        }
    }
}

internal val StoredAttachment.isImageAttachment: Boolean
    get() = mimeType?.startsWith("image/", ignoreCase = true) == true ||
        displayName.substringAfterLast('.', missingDelimiterValue = "").lowercase() in IMAGE_EXTENSIONS

internal fun StoredAttachment.localFile(): File? = Uri.parse(uri).path?.let(::File)

/** 普通文件沿用系统查看器；图片节点走应用内预览。 */
internal fun openAttachmentExternally(context: Context, attachment: StoredAttachment) {
    val file = attachment.localFile() ?: run {
        Toast.makeText(context, "附件路径无效", Toast.LENGTH_SHORT).show()
        return
    }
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

private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
