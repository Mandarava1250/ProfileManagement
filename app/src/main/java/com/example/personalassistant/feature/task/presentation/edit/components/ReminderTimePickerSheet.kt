package com.example.personalassistant.feature.task.presentation.edit.components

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
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private val RELATIVE_PRESETS = listOf(
    0 to "准时",
    5 to "提前5分钟",
    30 to "提前30分钟",
    60 to "提前1小时",
    1440 to "提前1天",
)

/** 提醒面板：指定日期时间，或按图 1 列表选择相对时间。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderTimePickerSheet(
    initialMillis: Long?,
    initialOffsetMinutes: Int?,
    initialAtEnd: Boolean,
    initialPersistent: Boolean,
    recentOffsets: List<Int>,
    onConfirm: (timeMillis: Long?, offsetMinutes: Int?, atEnd: Boolean, persistent: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val localZone = remember { ZoneId.systemDefault() }
    val now = remember { LocalDateTime.now(localZone).withSecond(0).withNano(0) }
    val initial = remember(initialMillis) {
        initialMillis?.let { Instant.ofEpochMilli(it).atZone(localZone).toLocalDateTime() }
            ?: now.plusHours(1)
    }
    var relative by remember { mutableStateOf(initialMillis == null) }
    var selectedOffset by remember { mutableStateOf(initialOffsetMinutes) }
    var selectedAtEnd by remember {
        mutableStateOf(initialOffsetMinutes != null && initialAtEnd)
    }
    var persistent by remember { mutableStateOf(initialPersistent) }
    var showCustom by remember { mutableStateOf(false) }
    var customDays by remember { mutableStateOf("") }
    var customHours by remember { mutableStateOf("") }
    var customMinutes by remember { mutableStateOf("") }
    var selectedZone by remember { mutableStateOf(localZone) }
    var selectedDate by remember { mutableStateOf(initial.toLocalDate()) }
    var selectedTime by remember { mutableStateOf(initial.toLocalTime()) }
    var showClock by remember { mutableStateOf(false) }
    val dateState = rememberDatePickerState(
        initialSelectedDateMillis = selectedDate.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli(),
    )
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val customTotal = (customDays.toIntOrNull() ?: 0) * 1440 +
        (customHours.toIntOrNull() ?: 0) * 60 +
        (customMinutes.toIntOrNull() ?: 0)
    val customHasInput = customDays.isNotBlank() || customHours.isNotBlank() || customMinutes.isNotBlank()
    val customValid = customHasInput &&
        customTotal in 0..525_600 &&
        (customHours.toIntOrNull() ?: 0) in 0..23 &&
        (customMinutes.toIntOrNull() ?: 0) in 0..59
    val canConfirm = !relative || !showCustom || customValid

    fun openCustom() {
        val total = selectedOffset ?: 0
        customDays = (total / 1440).takeIf { it > 0 }?.toString().orEmpty()
        customHours = ((total % 1440) / 60).takeIf { it > 0 }?.toString().orEmpty()
        customMinutes = (total % 60).takeIf { it > 0 }?.toString().orEmpty()
        selectedAtEnd = false
        showCustom = true
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .heightIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
            ) {
                Text("提醒", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.padding(top = AppSpacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                ) {
                    FilterChip(
                        selected = relative,
                        onClick = { relative = true },
                        label = { Text("提前多久") },
                    )
                    FilterChip(
                        selected = !relative,
                        onClick = { relative = false },
                        label = { Text("指定时间") },
                    )
                }

                if (relative) {
                    if (showCustom) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = { showCustom = false }) { Text("返回") }
                            Text("自定义", style = MaterialTheme.typography.titleSmall)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                        ) {
                            OutlinedTextField(
                                value = customDays,
                                onValueChange = { customDays = it.filter(Char::isDigit).take(3) },
                                label = { Text("天") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = customHours,
                                onValueChange = { customHours = it.filter(Char::isDigit).take(2) },
                                label = { Text("小时") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = customMinutes,
                                onValueChange = { customMinutes = it.filter(Char::isDigit).take(2) },
                                label = { Text("分钟") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        TextButton(
                            enabled = customValid,
                            onClick = {
                                selectedOffset = customTotal
                                selectedAtEnd = false
                                showCustom = false
                            },
                            modifier = Modifier.align(Alignment.End),
                        ) { Text("使用此自定义时间") }
                    } else {
                        ReminderOptionRow(
                            label = "无",
                            selected = selectedOffset == null && !selectedAtEnd,
                            onClick = {
                                selectedOffset = null
                                selectedAtEnd = false
                                persistent = false
                            },
                        )
                        RELATIVE_PRESETS.forEach { (minutes, label) ->
                            ReminderOptionRow(
                                label = label,
                                selected = !selectedAtEnd && selectedOffset == minutes,
                                onClick = {
                                    selectedOffset = minutes
                                    selectedAtEnd = false
                                },
                            )
                        }
                        ReminderOptionRow(
                            label = "结束时",
                            selected = selectedAtEnd,
                            onClick = {
                                selectedOffset = 0
                                selectedAtEnd = true
                            },
                        )
                        val customSelected = !selectedAtEnd &&
                            selectedOffset != null &&
                            RELATIVE_PRESETS.none { it.first == selectedOffset }
                        ReminderOptionRow(
                            label = if (customSelected) {
                                "自定义 · ${reminderOptionLabel(selectedOffset ?: 0)}"
                            } else {
                                "自定义"
                            },
                            selected = customSelected,
                            onClick = { openCustom() },
                            showArrow = true,
                        )
                    }

                    if (recentOffsets.isNotEmpty()) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = AppSpacing.sm))
                        Text(
                            "最近使用",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = AppSpacing.xs),
                        )
                        recentOffsets.forEach { offset ->
                            ReminderOptionRow(
                                label = reminderOptionLabel(offset),
                                selected = !selectedAtEnd && selectedOffset == offset,
                                onClick = {
                                    selectedOffset = offset
                                    selectedAtEnd = false
                                },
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
                }

                HorizontalDivider(modifier = Modifier.padding(top = AppSpacing.sm))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "持续提醒",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = persistent,
                        onCheckedChange = { checked ->
                            persistent = checked
                            if (checked && relative && selectedOffset == null && !selectedAtEnd) {
                                selectedOffset = 0
                            }
                        },
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (initialMillis != null || initialOffsetMinutes != null) {
                    TextButton(onClick = { onConfirm(null, null, false, false) }) {
                        Text("清除", color = MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("取消") }
                TextButton(
                    enabled = canConfirm,
                    onClick = {
                        if (relative) {
                            val offset = when {
                                showCustom && customValid -> customTotal
                                selectedAtEnd -> 0
                                else -> selectedOffset
                            }
                            val atEnd = !showCustom && selectedAtEnd
                            val hasReminder = showCustom && customValid || atEnd || offset != null
                            onConfirm(
                                null,
                                if (hasReminder) offset else null,
                                hasReminder && atEnd,
                                hasReminder && persistent,
                            )
                        } else {
                            val pickedDate = dateState.selectedDateMillis?.let { millis ->
                                Instant.ofEpochMilli(millis).atZone(ZoneId.of("UTC")).toLocalDate()
                            } ?: selectedDate
                            val instant = selectedTime.atDate(pickedDate).atZone(selectedZone).toInstant()
                            onConfirm(instant.toEpochMilli(), null, false, persistent)
                        }
                    },
                ) { Text("确定") }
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
private fun ReminderOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    showArrow: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选择",
                tint = MaterialTheme.colorScheme.primary,
            )
        } else if (showArrow) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun reminderOptionLabel(minutes: Int): String {
    if (minutes == 0) return "准时"
    val days = minutes / 1440
    val hours = (minutes % 1440) / 60
    val mins = minutes % 60
    val parts = buildList {
        if (days > 0) add("${days}天")
        if (hours > 0) add("${hours}小时")
        if (mins > 0) add("${mins}分钟")
    }
    return "提前" + parts.joinToString(" ")
}
