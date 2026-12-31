package com.example.personalassistant.feature.task.presentation.edit.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AttachMoney
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.holiday.model.HolidayStrategy
import com.example.personalassistant.core.storage.StoredAttachment
import com.example.personalassistant.core.ui.components.RingCheckbox
import com.example.personalassistant.core.ui.components.GroupEntryRow
import com.example.personalassistant.feature.task.domain.model.Tag
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskPriority
import com.example.personalassistant.feature.task.presentation.components.TagCreatePanel
import com.example.personalassistant.feature.task.presentation.components.TagChip
import android.net.Uri

@Composable
private fun EditorPickerSheet(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
fun TaskPriorityPickerSheet(
    current: TaskPriority,
    onSelect: (TaskPriority) -> Unit,
    onDismiss: () -> Unit,
) {
    EditorPickerSheet("优先级", onDismiss) {
        PriorityPicker(
            current = current,
            onSelect = {
                onSelect(it)
                onDismiss()
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskTagPickerSheet(
    tags: List<Tag>,
    selectedIds: Set<Long>,
    onToggle: (Tag) -> Unit,
    onCreateTag: (displayName: String, colorHex: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    EditorPickerSheet("标签", onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            if (tags.isEmpty()) {
                Text(
                    text = "还没有标签，可使用下方默认标签或自定义新建",
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tags.forEach { tag ->
                        TagChip(
                            tag = tag,
                            selected = tag.id in selectedIds,
                            onClick = { onToggle(tag) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = "新建标签",
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.height(8.dp))
            TagCreatePanel(
                existingTags = tags,
                onCreate = onCreateTag,
            )
        }
    }
}

@Composable
fun TaskAttachmentPickerSheet(
    attachments: List<StoredAttachment>,
    isImporting: Boolean,
    onPicked: (List<Uri>) -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            TaskAttachmentSection(
                attachments = attachments,
                isImporting = isImporting,
                onPicked = onPicked,
                onRemove = onRemove,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            Text(
                text = "支持图片和普通文件；点击图片可放大预览，普通文件使用系统查看器打开。移除附件会同步清理描述中的对应位置。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
fun TaskAmountEditSheet(
    amountText: String,
    error: String?,
    onValueChange: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    EditorPickerSheet("金额", onDismiss) {
        TaskPlainTextField(
            value = amountText,
            onValueChange = onValueChange,
            placeholder = "输入金额（元）",
            singleLine = true,
            textStyle = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        )
        error?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(12.dp))
        Button(onClick = onDismiss, enabled = error == null, modifier = Modifier.fillMaxWidth()) {
            Text("完成")
        }
    }
}

@Composable
fun TaskSubtaskEditSheet(
    subTasks: List<Task>,
    input: String,
    onInputChange: (String) -> Unit,
    onAdd: () -> Unit,
    onToggle: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    EditorPickerSheet("步骤", onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            subTasks.forEach { item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                ) {
                    RingCheckbox(
                        checked = item.isCompleted,
                        onCheckedChange = { onToggle(item.id) },
                    )
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    IconButton(onClick = { onDelete(item.id) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "删除步骤")
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                TaskPlainTextField(
                    value = input,
                    onValueChange = onInputChange,
                    placeholder = "添加步骤",
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        onAdd()
                    },
                    enabled = input.isNotBlank(),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "添加步骤")
                }
            }
        }
    }
}

@Composable
fun TaskHolidayStrategySheet(
    current: HolidayStrategy,
    enabled: Boolean,
    onChange: (HolidayStrategy) -> Unit,
    onDismiss: () -> Unit,
) {
    EditorPickerSheet("节假日策略", onDismiss) {
        if (!enabled) {
            Text(
                text = "设置重复规则后可选择节假日处理方式。当前选择会被保留。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        HolidayStrategy.entries.forEach { strategy ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = enabled) { onChange(strategy) }
                    .padding(vertical = 6.dp),
            ) {
                RadioButton(
                    selected = current == strategy,
                    onClick = if (enabled) ({ onChange(strategy) }) else null,
                    enabled = enabled,
                )
                Text(holidayStrategyLabel(strategy), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** “更多”菜单中的任务属性子页，分层收纳非高频配置项。 */
@Composable
fun TaskMoreAttributesSheet(
    category: String?,
    reminder: String,
    repeat: String,
    holidayStrategy: String,
    amount: String,
    subtasks: String,
    onCategory: () -> Unit,
    onReminder: () -> Unit,
    onRepeat: () -> Unit,
    onHolidayStrategy: () -> Unit,
    onAmount: () -> Unit,
    onSubtasks: () -> Unit,
    onDismiss: () -> Unit,
) {
    EditorPickerSheet("任务属性", onDismiss) {
        GroupEntryRow(
            title = "分类",
            value = category ?: "无分类",
            valueMuted = category == null,
            icon = { Icon(Icons.Rounded.Category, contentDescription = null) },
            onClick = onCategory,
        )
        GroupEntryRow(
            title = "提醒",
            value = reminder,
            valueMuted = reminder == "未设置",
            icon = { Icon(Icons.Rounded.Alarm, contentDescription = null) },
            onClick = onReminder,
        )
        GroupEntryRow(
            title = "重复",
            value = repeat,
            valueMuted = repeat == "不重复",
            icon = { Icon(Icons.Rounded.Repeat, contentDescription = null) },
            onClick = onRepeat,
        )
        GroupEntryRow(
            title = "节假日策略",
            value = holidayStrategy,
            valueMuted = true,
            icon = { Icon(Icons.Rounded.EventAvailable, contentDescription = null) },
            onClick = onHolidayStrategy,
        )
        GroupEntryRow(
            title = "金额",
            value = amount.ifBlank { "未设置" },
            valueMuted = amount.isBlank(),
            icon = { Icon(Icons.Rounded.AttachMoney, contentDescription = null) },
            onClick = onAmount,
        )
        GroupEntryRow(
            title = "步骤",
            value = subtasks,
            valueMuted = subtasks == "未设置",
            icon = { Icon(Icons.Rounded.Checklist, contentDescription = null) },
            onClick = onSubtasks,
        )
    }
}

private fun holidayStrategyLabel(strategy: HolidayStrategy): String = when (strategy) {
    HolidayStrategy.SKIP -> "跳过本次提醒"
    HolidayStrategy.ADVANCE -> "提前到上一个工作日"
    HolidayStrategy.POSTPONE -> "推迟到下一个工作日"
    HolidayStrategy.KEEP_NORMAL -> "照常提醒（不休假）"
}
