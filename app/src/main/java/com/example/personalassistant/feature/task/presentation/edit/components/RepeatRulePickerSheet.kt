package com.example.personalassistant.feature.task.presentation.edit.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import com.example.personalassistant.feature.task.domain.model.RepeatRule
import com.example.personalassistant.feature.task.domain.model.RepeatType
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 重复规则入口只展示常用周期；自定义规则进入下一页，集中设置间隔、星期和结束方式。
 * 两步流程避免把全部高级字段堆在首次打开的面板上。
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun RepeatRulePickerSheet(
    current: RepeatRule,
    anchorDate: LocalDate,
    onConfirm: (RepeatRule) -> Unit,
    onDismiss: () -> Unit,
) {
    var editingCustom by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        if (editingCustom) {
            CustomRepeatEditor(
                current = current,
                anchorDate = anchorDate,
                onConfirm = onConfirm,
                onBack = { editingCustom = false },
            )
        } else {
            RepeatPresetList(current = current, onConfirm = onConfirm, onCustom = { editingCustom = true })
        }
    }
}

@Composable
private fun RepeatPresetList(
    current: RepeatRule,
    onConfirm: (RepeatRule) -> Unit,
    onCustom: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md)) {
        Text("重复", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(AppSpacing.sm))
        PresetRow("无", current.frequency == RepeatType.NONE) { onConfirm(RepeatRule.None) }
        PresetRow("每天") { onConfirm(RepeatRule.Daily) }
        PresetRow("每周（${weekDayLabel(current.days.firstOrNull() ?: LocalDate.now().dayOfWeek)}）") {
            onConfirm(RepeatRule.Weekly)
        }
        PresetRow("每月（${LocalDate.now().dayOfMonth}日）") { onConfirm(RepeatRule.Monthly) }
        PresetRow("每年（${LocalDate.now().monthValue}月${LocalDate.now().dayOfMonth}日）") {
            onConfirm(RepeatRule.Yearly)
        }
        HorizontalDivider(Modifier.padding(vertical = AppSpacing.sm))
        PresetRow("自定义重复", current.frequency != RepeatType.NONE && current.interval > 1, onCustom)
    }
}

@Composable
private fun PresetRow(label: String, selected: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        if (selected) Text("✓", color = MaterialTheme.colorScheme.primary)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CustomRepeatEditor(
    current: RepeatRule,
    anchorDate: LocalDate,
    onConfirm: (RepeatRule) -> Unit,
    onBack: () -> Unit,
) {
    var frequency by remember { mutableStateOf(if (current.frequency == RepeatType.NONE) RepeatType.DAILY else current.frequency) }
    var interval by remember { mutableStateOf(current.interval.toString()) }
    var days by remember { mutableStateOf(current.days.ifEmpty { setOf(anchorDate.dayOfWeek) }) }
    var endDate by remember { mutableStateOf(current.endDate) }
    var count by remember { mutableStateOf(current.count?.toString().orEmpty()) }
    var endMode by remember { mutableStateOf(if (current.endDate != null) 1 else if (current.count != null) 2 else 0) }
    var showDatePicker by remember { mutableStateOf(false) }
    val parsedInterval = interval.toIntOrNull()?.takeIf { it in 1..999 }
    val parsedCount = if (endMode == 2) count.toIntOrNull()?.takeIf { it in 1..999 } else null
    val valid = parsedInterval != null && (frequency != RepeatType.WEEKLY || days.isNotEmpty()) &&
        (endMode != 2 || parsedCount != null)

    Column(
        Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md)
            .verticalScroll(rememberScrollState()),
    ) {
        TextButton(onClick = onBack) { Text("‹ 自定义重复") }
        Text("周期", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            Frequency.entries.forEach { item ->
                FilterChip(
                    selected = frequency == item.type,
                    onClick = { frequency = item.type },
                    label = { Text(item.label) },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("每", style = MaterialTheme.typography.bodyLarge)
            OutlinedTextField(
                value = interval,
                onValueChange = { value -> interval = value.filter(Char::isDigit).take(3) },
                singleLine = true,
                isError = parsedInterval == null,
                modifier = Modifier.padding(horizontal = AppSpacing.xs).weight(1f),
            )
            Text(when (frequency) {
                RepeatType.DAILY -> "天"
                RepeatType.WEEKLY -> "周"
                RepeatType.MONTHLY -> "个月"
                RepeatType.YEARLY -> "年"
                RepeatType.NONE -> ""
            })
        }
        if (frequency == RepeatType.WEEKLY) {
            Text("星期", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DayOfWeek.entries.forEach { day ->
                    FilterChip(
                        selected = day in days,
                        onClick = { days = if (day in days) days - day else days + day },
                        label = { Text(weekDayLabel(day)) },
                    )
                }
            }
        }
        Text("结束", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            FilterChip(endMode == 0, { endMode = 0 }, { Text("永不") })
            FilterChip(endMode == 1, { endMode = 1 }, { Text("日期") })
            FilterChip(endMode == 2, { endMode = 2 }, { Text("次数") })
        }
        when (endMode) {
            1 -> TextButton(onClick = { showDatePicker = true }) {
                Text(endDate?.let { "结束日期 $it" } ?: "选择结束日期")
            }
            2 -> OutlinedTextField(
                value = count,
                onValueChange = { value -> count = value.filter(Char::isDigit).take(3) },
                label = { Text("总次数（包含首次）") },
                singleLine = true,
                isError = parsedCount == null,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(AppSpacing.md))
        Button(
            onClick = {
                onConfirm(
                    RepeatRule(
                        frequency = frequency,
                        interval = parsedInterval ?: 1,
                        days = if (frequency == RepeatType.WEEKLY) days else emptySet(),
                        endDate = if (endMode == 1) endDate else null,
                        count = parsedCount,
                    ),
                )
            },
            enabled = valid,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("确定") }
        Spacer(Modifier.height(16.dp))
    }
    if (showDatePicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = (endDate ?: anchorDate).atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    endDate = state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneId.of("UTC")).toLocalDate() }
                    showDatePicker = false
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("取消") } },
        ) { DatePicker(state = state) }
    }
}

private enum class Frequency(val type: RepeatType, val label: String) {
    DAILY(RepeatType.DAILY, "天"),
    WEEKLY(RepeatType.WEEKLY, "周"),
    MONTHLY(RepeatType.MONTHLY, "月"),
    YEARLY(RepeatType.YEARLY, "年"),
}

private fun weekDayLabel(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.TUESDAY -> "周二"
    DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"
    DayOfWeek.FRIDAY -> "周五"
    DayOfWeek.SATURDAY -> "周六"
    DayOfWeek.SUNDAY -> "周日"
}
