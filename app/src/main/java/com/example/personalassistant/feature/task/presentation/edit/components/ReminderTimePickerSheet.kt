package com.example.personalassistant.feature.task.presentation.edit.components

import com.example.personalassistant.core.ui.components.ClockTimePickerDialog
import com.example.personalassistant.core.ui.components.clockZoneLabel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.feature.task.domain.model.MAX_TASK_REMINDERS
import com.example.personalassistant.feature.task.domain.model.TaskReminderRule
import com.example.personalassistant.feature.task.presentation.edit.taskReminderRuleLabel
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

private val RELATIVE_PRESETS = listOf(
    0 to "准时",
    5 to "提前5分钟",
    30 to "提前30分钟",
    60 to "提前1小时",
    1440 to "提前1天",
)

/** 多条提醒面板：预设和自定义规则都可反复添加，指定时间与相对时间可混合。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderTimePickerSheet(
    initialRules: List<TaskReminderRule>,
    hasRelativeBase: Boolean,
    initialPersistent: Boolean,
    recentOffsets: List<Int>,
    onConfirm: (rules: List<TaskReminderRule>, persistent: Boolean) -> Unit,
    onRequestDate: () -> Unit,
    onDismiss: () -> Unit,
) {
    val localZone = remember { ZoneId.systemDefault() }
    val now = remember { LocalDateTime.now(localZone).withSecond(0).withNano(0) }
    var selectedRules by remember(initialRules) { mutableStateOf(initialRules) }
    var relative by remember { mutableStateOf(initialRules.any { it.isRelative } || initialRules.isEmpty()) }
    var persistent by remember(initialPersistent) { mutableStateOf(initialPersistent) }
    var showCustom by remember { mutableStateOf(false) }
    var customDays by remember { mutableStateOf("") }
    var customHours by remember { mutableStateOf("") }
    var customMinutes by remember { mutableStateOf("") }
    var selectedDate by remember { mutableStateOf(now.toLocalDate()) }
    var selectedTime by remember { mutableStateOf(now.plusHours(1).toLocalTime()) }
    var selectedZone by remember { mutableStateOf(localZone) }
    var showClock by remember { mutableStateOf(false) }
    val dateState = rememberDatePickerState(
        initialSelectedDateMillis = selectedDate.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli(),
    )
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val customTotal = (customDays.toIntOrNull() ?: 0) * 1440 +
        (customHours.toIntOrNull() ?: 0) * 60 + (customMinutes.toIntOrNull() ?: 0)
    val customHasInput = customDays.isNotBlank() || customHours.isNotBlank() || customMinutes.isNotBlank()
    val customValid = customHasInput && customTotal in 1..525_600 &&
        (customHours.toIntOrNull() ?: 0) in 0..23 &&
        (customMinutes.toIntOrNull() ?: 0) in 0..59
    val atLimit = selectedRules.size >= MAX_TASK_REMINDERS

    fun toggleRelative(offset: Int, atEnd: Boolean = false, create: () -> TaskReminderRule) {
        val existing = selectedRules.firstOrNull { it.offsetMinutes == offset && it.atEnd == atEnd }
        selectedRules = when {
            existing != null -> selectedRules.filterNot { it.id == existing.id }
            atLimit -> selectedRules
            else -> selectedRules + create()
        }
    }

    fun pickedFixedTime(): Long {
        val pickedDate = dateState.selectedDateMillis?.let { millis ->
            Instant.ofEpochMilli(millis).atZone(ZoneId.of("UTC")).toLocalDate()
        } ?: selectedDate
        return selectedTime.atDate(pickedDate).atZone(selectedZone).toInstant().toEpochMilli()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .heightIn(max = 680.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("提醒", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Text("已选 ${selectedRules.size} 条", style = MaterialTheme.typography.labelLarge)
                }
                if (selectedRules.isNotEmpty()) {
                    Text(
                        selectedRules.joinToString(" · ") { taskReminderRuleLabel(it) },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = AppSpacing.xs),
                    )
                }
                Row(
                    modifier = Modifier.padding(top = AppSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                ) {
                    FilterChip(selected = relative, onClick = { relative = true }, label = { Text("按任务时间") })
                    FilterChip(selected = !relative, onClick = { relative = false }, label = { Text("指定时间") })
                }

                if (relative) {
                    if (!hasRelativeBase) {
                        Text(
                            "相对提醒需要先设置任务日期或时间。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = AppSpacing.sm),
                        )
                        TextButton(onClick = onRequestDate) { Text("去设置日期或时间") }
                    } else {
                        ReminderOptionRow(
                            label = "不提醒",
                            selected = selectedRules.isEmpty(),
                            onClick = { selectedRules = emptyList() },
                        )
                        RELATIVE_PRESETS.forEach { (minutes, label) ->
                            ReminderOptionRow(
                                label = label,
                                selected = selectedRules.any { it.offsetMinutes == minutes && !it.atEnd },
                                onClick = { toggleRelative(minutes) { TaskReminderRule.relative(minutes) } },
                            )
                        }
                        ReminderOptionRow(
                            label = "结束时",
                            selected = selectedRules.any { it.offsetMinutes == 0 && it.atEnd },
                            onClick = { toggleRelative(0, atEnd = true) { TaskReminderRule.relative(0, atEnd = true) } },
                        )
                        ReminderOptionRow(
                            label = "自定义提前时间",
                            selected = showCustom,
                            onClick = { showCustom = !showCustom },
                            showArrow = true,
                        )
                        if (showCustom) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                            ) {
                                ReminderNumberField(customDays, { customDays = it.filter(Char::isDigit).take(3) }, "天", Modifier.weight(1f))
                                ReminderNumberField(customHours, { customHours = it.filter(Char::isDigit).take(2) }, "小时", Modifier.weight(1f))
                                ReminderNumberField(customMinutes, { customMinutes = it.filter(Char::isDigit).take(2) }, "分钟", Modifier.weight(1f))
                            }
                            TextButton(
                                enabled = customValid && !atLimit,
                                onClick = {
                                    toggleRelative(customTotal) { TaskReminderRule.relative(customTotal) }
                                    showCustom = false
                                },
                                modifier = Modifier.align(Alignment.End),
                            ) { Text("添加自定义提醒") }
                        }
                        val selectedRelative = selectedRules.filter { it.isRelative }
                        if (selectedRelative.isNotEmpty()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = AppSpacing.sm))
                            Text("已选相对提醒", style = MaterialTheme.typography.labelMedium)
                            selectedRelative.forEach { rule ->
                                ReminderOptionRow(
                                    label = taskReminderRuleLabel(rule),
                                    selected = true,
                                    onClick = { selectedRules = selectedRules.filterNot { it.id == rule.id } },
                                )
                            }
                        }
                    }
                    if (recentOffsets.isNotEmpty() && hasRelativeBase) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = AppSpacing.sm))
                        Text("最近使用", style = MaterialTheme.typography.labelMedium)
                        recentOffsets.take(3).forEach { offset ->
                            ReminderOptionRow(
                                label = taskReminderRuleLabel(TaskReminderRule.relative(offset)),
                                selected = selectedRules.any { it.offsetMinutes == offset && !it.atEnd },
                                onClick = { toggleRelative(offset) { TaskReminderRule.relative(offset) } },
                            )
                        }
                    }
                } else {
                    DatePicker(
                        state = dateState,
                        showModeToggle = false,
                        title = null,
                        headline = null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = { showClock = true }, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("提醒时间")
                            Text(selectedTime.toString().substring(0, 5) + " · " + clockZoneLabel(selectedZone))
                        }
                    }
                    TextButton(
                        enabled = !atLimit && selectedRules.none { it.timeMillis == pickedFixedTime() },
                        onClick = { selectedRules = selectedRules + TaskReminderRule.at(pickedFixedTime()) },
                        modifier = Modifier.align(Alignment.End),
                    ) { Text("添加此提醒时间") }
                    selectedRules.filter { it.timeMillis != null }.forEach { rule ->
                        ReminderOptionRow(
                            label = taskReminderRuleLabel(rule),
                            selected = true,
                            onClick = { selectedRules = selectedRules.filterNot { it.id == rule.id } },
                        )
                    }
                }

                if (atLimit) {
                    Text(
                        "每条任务最多 ${MAX_TASK_REMINDERS} 条提醒",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(top = AppSpacing.sm))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("持续提醒", style = MaterialTheme.typography.bodyLarge)
                        Text("最后一条提醒触发后每 5 分钟提示", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = persistent && selectedRules.isNotEmpty(),
                        enabled = selectedRules.isNotEmpty(),
                        onCheckedChange = { persistent = it },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selectedRules.isNotEmpty()) {
                    TextButton(onClick = { selectedRules = emptyList() }) {
                        Text("清空", color = MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("取消") }
                TextButton(onClick = { onConfirm(selectedRules, persistent && selectedRules.isNotEmpty()) }) {
                    Text("确定")
                }
            }
        }
    }

    if (showClock) {
        ClockTimePickerDialog(
            title = "提醒时间",
            initial = selectedTime,
            initialZone = selectedZone,
            onConfirm = { time, zone ->
                selectedTime = time
                selectedZone = zone
                showClock = false
            },
            onDismiss = { showClock = false },
        )
    }
}

@Composable
private fun ReminderNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        modifier = modifier,
    )
}

@Composable
private fun ReminderOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    showArrow: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(Icons.Rounded.Check, contentDescription = "已选择", tint = MaterialTheme.colorScheme.primary)
        } else if (showArrow) {
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
