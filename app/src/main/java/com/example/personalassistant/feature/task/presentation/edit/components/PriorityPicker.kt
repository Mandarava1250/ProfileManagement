package com.example.personalassistant.feature.task.presentation.edit.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.personalassistant.core.ui.theme.LocalAppColors
import com.example.personalassistant.feature.task.domain.model.TaskPriority

/** v3 优先级选择器：一行 5 枚 38dp 圆形小旗（44dp 触达区）+ 11sp 标签。 */
@Composable
fun PriorityPicker(
    current: TaskPriority,
    onSelect: (TaskPriority) -> Unit,
    modifier: Modifier = Modifier,
) {
    val appColors = LocalAppColors.current
    val ordered = listOf(
        TaskPriority.NONE,
        TaskPriority.NOT_URGENT_NOT_IMPORTANT,
        TaskPriority.NOT_URGENT_IMPORTANT,
        TaskPriority.URGENT_NOT_IMPORTANT,
        TaskPriority.URGENT_IMPORTANT,
    )
    Row(modifier = modifier.fillMaxWidth()) {
        ordered.forEach { priority ->
            val selected = current == priority
            val tint = priorityInk(priority, appColors)
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable { onSelect(priority) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (selected) tint.copy(alpha = 0.14f) else Color.Transparent)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) tint else MaterialTheme.colorScheme.outlineVariant,
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Flag,
                            contentDescription = priority.label,
                            tint = if (selected) tint else MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Text(
                    text = if (priority == TaskPriority.NONE) "无" else priority.label,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    color = if (selected) tint else MaterialTheme.colorScheme.outline,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun priorityInk(
    priority: TaskPriority,
    appColors: com.example.personalassistant.core.ui.theme.AppSemanticColors,
): Color = when (priority) {
    TaskPriority.URGENT_IMPORTANT -> appColors.priorityHighInk
    TaskPriority.NOT_URGENT_IMPORTANT -> appColors.priorityMediumInk
    TaskPriority.URGENT_NOT_IMPORTANT -> appColors.priorityBlueInk
    TaskPriority.NOT_URGENT_NOT_IMPORTANT -> appColors.priorityTealInk
    TaskPriority.NONE -> MaterialTheme.colorScheme.outline
}
