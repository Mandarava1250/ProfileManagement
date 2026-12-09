package com.example.personalassistant.feature.task.presentation.edit.components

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
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 日期 + 时间选择 BottomSheet。
 *
 * ## 为什么单独抽一个组件
 *
 * Material3 的 DatePicker 默认高约 568dp、TimePicker 约 340dp，两个加起来
 * 远超手机屏高。老的 [ReminderTimePickerSheet] 把它们直接叠在一个**不可滚动**
 * 的 Column 里 → 底部的「确定」按钮被挤出屏幕，用户根本提交不了。
 *
 * 现在改成三段式：
 * - 上半段：**高度受限 + 可滚动**的选择区（日期网格 + 时钟）
 * - 下半段：**固定**的操作行（清除 / 取消 / 确定）—— 永远在屏幕上，滚不到丢
 *
 * 高度上限按屏幕高度的 62% 算，剩下的留给操作行，保证整个 sheet 装得下。
 *
 * ## 产出的时间戳
 *
 * 是**本地时区**的绝对毫秒（`LocalDateTime → atZone(zone) → toInstant`），
 * 不是 DatePicker 那个 UTC 零点 —— UTC 零点落库后本地会差一个时区偏移。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimePickerSheet(
    initialMillis: Long?,
    title: String = "选择日期与时间",
    subtitle: String = "选择日期与时间",
    clearLabel: String = "清除",
    onConfirm: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val zone = remember { ZoneId.systemDefault() }
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val pickerAreaMaxHeight = (screenHeightDp * 0.62f).dp

    // 初始 LocalDateTime：没给值就默认「一小时后的整点」
    val initialDateTime: LocalDateTime = remember(initialMillis) {
        initialMillis?.let {
            Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime()
        } ?: LocalDateTime.now(zone).plusHours(1).withMinute(0).withSecond(0).withNano(0)
    }

    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialDateTime.atZone(zone).toInstant().toEpochMilli()
    )
    val timePickerState = rememberTimePickerState(
        initialHour = initialDateTime.hour,
        initialMinute = initialDateTime.minute,
        is24Hour = true,
    )

    ModalBottomSheet(
        sheetState = sheetState,
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // ===== 上半段：可滚动的选择区（高度受限）=====
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = pickerAreaMaxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))

                DatePicker(state = datePickerState)
                Spacer(Modifier.height(8.dp))
                TimePicker(state = timePickerState)
                Spacer(Modifier.height(8.dp))
            }

            // ===== 下半段：固定操作行（永远可见）=====
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 16.dp),
            ) {
                TextButton(onClick = { onConfirm(null) }) {
                    Text(clearLabel)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) {
                    Text("取消")
                }
                Button(onClick = {
                    // selectedDateMillis 是 Long?（UTC 毫秒），用它转 LocalDate；
                    // 用户没点过日期（null）时用初始值兜底
                    val pickedDateMillis = datePickerState.selectedDateMillis
                        ?: initialDateTime.atZone(zone).toInstant().toEpochMilli()
                    val pickedDate = Instant.ofEpochMilli(pickedDateMillis)
                        .atZone(zone)
                        .toLocalDate()
                    val pickedTime = LocalTime.of(timePickerState.hour, timePickerState.minute)
                    val millis = LocalDateTime.of(pickedDate, pickedTime)
                        .atZone(zone)
                        .toInstant()
                        .toEpochMilli()
                    onConfirm(millis)
                }) {
                    Text("确定")
                }
            }
        }
    }
}
