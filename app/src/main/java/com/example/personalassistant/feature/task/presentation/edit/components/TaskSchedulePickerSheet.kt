package com.example.personalassistant.feature.task.presentation.edit.components

import com.example.personalassistant.core.ui.components.ClockTimePickerDialog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.theme.AppSpacing
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private enum class SchedulePage { DATE, TIME }
private enum class TimeField { START, END }

/**
 * 任务的日期与起止时间面板。日期页只改日期，保留已选时刻；时间段页按小时、分钟两步选择。
 * 首次打开时间选择时，开始时间使用当前时刻，结束时间默认随后一小时。
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TaskSchedulePickerSheet(
    dueDate: Long?,
    startAt: Long?,
    endAt: Long?,
    hasCustomEndTime: Boolean,
    onConfirm: (dueDate: Long?, startAt: Long?, endAt: Long?, hasCustomEndTime: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val zone = remember { ZoneId.systemDefault() }
    val initialNow = remember { LocalDateTime.now(zone).withSecond(0).withNano(0) }
    val initialDate = remember {
        (dueDate ?: startAt)?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            ?: initialNow.toLocalDate()
    }
    var page by remember { mutableStateOf(SchedulePage.DATE) }
    var selectedZone by remember { mutableStateOf(zone) }
    var hasEndBeenCustomized by remember { mutableStateOf(hasCustomEndTime) }
    var selectedDate by remember { mutableStateOf(initialDate) }
    var startTime by remember {
        mutableStateOf(startAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() })
    }
    var endTime by remember {
        mutableStateOf((endAt ?: startAt)?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() })
    }
    var endNextDay by remember {
        mutableStateOf(
            startAt != null && endAt != null &&
                Instant.ofEpochMilli(endAt).atZone(zone).toLocalDate() >
                Instant.ofEpochMilli(startAt).atZone(zone).toLocalDate()
        )
    }
    var editingTime by remember { mutableStateOf<TimeField?>(null) }
    val dateState = rememberDatePickerState(
        initialSelectedDateMillis = selectedDate.atStartOfDay(zone).toInstant().toEpochMilli(),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth()) {
            TabRow(selectedTabIndex = page.ordinal) {
                Tab(selected = page == SchedulePage.DATE, onClick = { page = SchedulePage.DATE }, text = { Text("日期") })
                Tab(selected = page == SchedulePage.TIME, onClick = { page = SchedulePage.TIME }, text = { Text("时间段") })
            }
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
            ) {
                if (page == SchedulePage.DATE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                        val today = LocalDate.now(zone)
                        listOf("今天" to today, "明天" to today.plusDays(1), "下周一" to today.plusWeeks(1).with(java.time.DayOfWeek.MONDAY)).forEach { (label, date) ->
                            FilterChip(
                                selected = selectedDate == date,
                                onClick = {
                                    selectedDate = date
                                    dateState.selectedDateMillis = date.atStartOfDay(ZoneId.of("UTC"))
                                        .toInstant().toEpochMilli()
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                    DatePicker(
                        state = dateState,
                        showModeToggle = false,
                        title = null,
                        headline = null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    TimeSettingRow("开始时间", startTime) {
                        if (startTime == null) {
                            val now = if (selectedDate == initialNow.toLocalDate()) {
                                initialNow.toLocalTime()
                            } else {
                                LocalTime.now(selectedZone).withSecond(0).withNano(0)
                            }
                            startTime = now
                            if (endTime == null) {
                                // 未设置过结束时间时，默认与开始时间相同。
                                endTime = now
                                endNextDay = false
                            }
                        }
                        editingTime = TimeField.START
                    }
                    TimeSettingRow("结束时间", endTime, endNextDay && endTime != null) {
                        if (endTime == null) {
                            endTime = startTime ?: LocalTime.now(selectedZone).withSecond(0).withNano(0)
                            endNextDay = false
                        }
                        editingTime = TimeField.END
                    }
                    if (startTime != null || endTime != null) {
                        TextButton(onClick = {
                            startTime = null
                            endTime = null
                            endNextDay = false
                            hasEndBeenCustomized = false
                        }) { Text("清除时间段") }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                TextButton(onClick = {
                        val resolvedDate = dateState.selectedDateMillis?.let { millis ->
                            // DatePicker 的选中值是 UTC 日零点，必须只取它代表的那一天。
                            Instant.ofEpochMilli(millis).atZone(ZoneId.of("UTC")).toLocalDate()
                        } ?: selectedDate
                        val start = startTime?.let { resolvedDate.atTime(it).atZone(selectedZone).toInstant().toEpochMilli() }
                        val end = endTime?.let {
                            val endDate = if (endNextDay || (startTime != null && it.isBefore(startTime))) {
                                resolvedDate.plusDays(1)
                            } else resolvedDate
                            endDate.atTime(it).atZone(selectedZone).toInstant().toEpochMilli()
                        }
                        val originalTime = dueDate?.let { Instant.ofEpochMilli(it).atZone(selectedZone).toLocalTime() }
                            ?: LocalTime.MIDNIGHT
                        val due = resolvedDate.atTime(originalTime).atZone(selectedZone).toInstant().toEpochMilli()
                        val resolvedEnd = if (hasEndBeenCustomized) end ?: start else start
                        onConfirm(due, start, resolvedEnd, hasEndBeenCustomized && start != null && resolvedEnd != null)
                    },
                ) { Text("确定") }
            }
        }
    }

    editingTime?.let { field ->
        val value = if (field == TimeField.START) startTime ?: LocalTime.MIDNIGHT else endTime ?: LocalTime.MIDNIGHT
        ClockTimePickerDialog(
            title = if (field == TimeField.START) "开始时间" else "结束时间",
            initial = value,
            initialZone = selectedZone,
            onConfirm = { value, pickedZone ->
                selectedZone = pickedZone
                if (field == TimeField.START) {
                    startTime = value
                    if (!hasEndBeenCustomized) endTime = value
                    endNextDay = false
                } else {
                    endTime = value
                    hasEndBeenCustomized = true
                    endNextDay = false
                }
                editingTime = null
            },
            onDismiss = { editingTime = null },
        )
    }
}

@Composable
private fun TimeSettingRow(label: String, value: LocalTime?, nextDay: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = AppSpacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(label)
                Text(value?.let { "${if (nextDay) "次日 " else ""}%02d:%02d".format(it.hour, it.minute) } ?: "未设置")
            }
        }
    }
}

