package com.example.personalassistant.core.share

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Phase 30 P8：分享方式选择框（分享给其他应用 / 复制到剪贴板）
 *
 * ## 为什么是显式的对话框
 *
 * 「分享」和「复制」是**两个后果不同**的动作：
 * - 分享 → 弹系统分享面板，内容递到别的 App
 * - 复制 → 内容进剪贴板，自己去别处粘贴
 *
 * 之前试过「点 = 分享、长按 = 复制」，但这版 Material3 的 `IconButton` 没有
 * `onLongClick` 重载，用 `combinedClickable` 硬凑的话这颗按钮的触控区 / 涟漪
 * 跟旁边几颗 IconButton 不一致 —— 顶栏几个按钮长得不一样，看着就是 bug。
 *
 * 所以改成显式对话框：让用户看得见自己在选什么。
 * 这跟 P6.4「生成日历事件」的选择框是同一个形态（点图标 → 弹选择框），
 * 两个页面的交互也就统一了。
 *
 * ## 分层
 *
 * 本文件是 Compose UI，但**不认任何领域模型** —— 它只收文案和回调，
 * 「要分享什么」由调用方（各 feature）自己准备。
 */
@Composable
fun ShareChoiceDialog(
    title: String,
    description: String,
    shareLabel: String,
    shareDescription: String,
    copyLabel: String,
    copyDescription: String,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    description,
                    style = MaterialTheme.typography.bodyMedium,
                )
                // 两个动作各占一行：标题 + 一句说明
                // （说明写在标题下面 —— 光看「分享给其他应用」六个字，
                //   用户猜不出它跟「复制」到底差在哪）
                TextButton(
                    onClick = onShare,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.Start,
                    ) {
                        Text(shareLabel, style = MaterialTheme.typography.labelLarge)
                        Text(
                            shareDescription,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                TextButton(
                    onClick = onCopy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.Start,
                    ) {
                        Text(copyLabel, style = MaterialTheme.typography.labelLarge)
                        Text(
                            copyDescription,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
