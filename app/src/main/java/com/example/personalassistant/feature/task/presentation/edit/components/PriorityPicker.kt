package com.example.personalassistant.feature.task.presentation.edit.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.theme.LocalAppColors
import com.example.personalassistant.feature.task.domain.model.TaskPriority
import com.example.personalassistant.feature.task.presentation.components.taskPriorityInk

/** 一行 5 枚 38dp 圆形小旗；文字标签只保留在无障碍语义中。 */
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
    Row(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ordered.forEach { priority ->
            val selected = current == priority
            val tint = taskPriorityInk(
                priority = priority,
                colors = appColors,
                neutral = MaterialTheme.colorScheme.outline,
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .selectable(
                        selected = selected,
                        role = Role.RadioButton,
                        onClick = { onSelect(priority) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(if (selected) tint.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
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
        }
    }
}
