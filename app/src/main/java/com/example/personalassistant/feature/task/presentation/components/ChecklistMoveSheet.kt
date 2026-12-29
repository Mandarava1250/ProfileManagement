package com.example.personalassistant.feature.task.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.feature.task.domain.model.TaskListWithCount
import java.time.LocalDate
import java.time.ZoneId

/** 单条任务或清单项的移动目标：日期视图只改截止时间，清单只改归属。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ChecklistMoveSheet(
    currentDueDate: Long?,
    currentListId: Long,
    lists: List<TaskListWithCount>,
    onPickDate: (Long) -> Unit,
    onPickList: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val tomorrow = today.plusDays(1)

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.md)
                .padding(bottom = AppSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
            SheetSection(title = "移动到")

            Text(
                text = "日期",
                style = MaterialTheme.typography.labelLarge,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                MoveTargetChip(
                    label = "今天",
                    selected = dueDateIsOn(currentDueDate, today, zone),
                ) { onPickDate(moveDueDateTo(currentDueDate, today, zone)) }
                MoveTargetChip(
                    label = "明天",
                    selected = dueDateIsOn(currentDueDate, tomorrow, zone),
                ) { onPickDate(moveDueDateTo(currentDueDate, tomorrow, zone)) }
            }

            Text(
                text = "清单",
                style = MaterialTheme.typography.labelLarge,
            )
            if (lists.isEmpty()) {
                Text(
                    text = "还没有可用清单",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                    lists.forEach { entry ->
                        MoveTargetChip(
                            label = entry.list.displayName,
                            selected = entry.list.id == currentListId,
                        ) { onPickList(entry.list.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun MoveTargetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        enabled = !selected,
        onClick = onClick,
        label = { Text(label) },
    )
}
