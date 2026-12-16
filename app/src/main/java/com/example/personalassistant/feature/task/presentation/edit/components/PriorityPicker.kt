package com.example.personalassistant.feature.task.presentation.edit.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.theme.AppRadii
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.core.ui.theme.LocalAppColors
import com.example.personalassistant.feature.task.domain.model.TaskPriority

/**
 * Phase 34：优先级选择器（滴答式「图标 + 文字」的横向可选行）。
 *
 * ## 为什么不用 SegmentedButton
 *
 * 之前是 5 个 `SegmentedButton` 挤在一行 —— 360dp 的屏上每格只剩 ~64dp，
 * 而「紧急」两个字加上按钮内边距几乎占满整格，点都点不准。
 *
 * 现在改成：**一行 5 个圆形图标**，每个图标下面是优先级文字。
 * 图标带方向（往上 = 更高），颜色走语义色（高 / 中 / 低），跟任务卡上的优先级标记同一套。
 * 触达区 44dp，够手指点。
 *
 * 语义色取自 [LocalAppColors] —— 与 [com.example.personalassistant.feature.task.presentation.components.TaskItem]
 * 里的任务卡完全一致（同一档优先级在两处是同一个颜色）。
 */
@Composable
fun PriorityPicker(
    current: TaskPriority,
    onSelect: (TaskPriority) -> Unit,
    modifier: Modifier = Modifier,
) {
    val appColors = LocalAppColors.current

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "优先级",
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(AppSpacing.xs))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        ) {
            TaskPriority.entries.forEach { priority ->
                PriorityOption(
                    priority = priority,
                    selected = current == priority,
                    tint = priorityInk(priority, appColors),
                    onClick = { onSelect(priority) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 一枚优先级选项：圆形图标 + 下面的文字 */
@Composable
private fun PriorityOption(
    priority: TaskPriority,
    selected: Boolean,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(if (selected) tint.copy(alpha = 0.16f) else Color.Transparent)
                .border(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) tint else MaterialTheme.colorScheme.outlineVariant,
                    shape = CircleShape,
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = priority.icon(),
                contentDescription = priority.label,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.height(AppSpacing.xxs))
        Text(
            text = priority.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) tint else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** 优先级图标：箭头方向表示「越高越朝上」。 */
private fun TaskPriority.icon(): ImageVector = when (this) {
    TaskPriority.URGENT -> Icons.Rounded.ArrowUpward
    TaskPriority.HIGH -> Icons.Rounded.ArrowUpward
    TaskPriority.MEDIUM -> Icons.Rounded.Remove
    TaskPriority.NORMAL -> Icons.Rounded.Remove
    TaskPriority.LOW -> Icons.Rounded.ArrowDownward
}

/** 优先级语义色（与任务卡 `TaskItem` 同一套 token）。 */
@Composable
private fun priorityInk(
    priority: TaskPriority,
    appColors: com.example.personalassistant.core.ui.theme.AppSemanticColors,
): Color = when (priority) {
    TaskPriority.URGENT, TaskPriority.HIGH -> appColors.priorityHighInk
    TaskPriority.MEDIUM -> appColors.priorityMediumInk
    TaskPriority.NORMAL -> appColors.priorityLowInk
    TaskPriority.LOW -> MaterialTheme.colorScheme.outline
}
