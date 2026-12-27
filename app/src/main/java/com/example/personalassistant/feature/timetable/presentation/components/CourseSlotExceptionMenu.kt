package com.example.personalassistant.feature.timetable.presentation.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.core.utils.DateUtils
import com.example.personalassistant.core.ui.components.ClockTimePickerDialog
// 本包里已经有一个同名的 `CourseSlot`（TimetableLayout 里算「块画在哪、多高」的布局结果类），
// 这里要的是**课表上画的那一块**（带状态 / 日期 / 例外 id）—— 用别名导入区分。
import com.example.personalassistant.feature.timetable.presentation.CourseSlot as Slot
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * 课表格子上能触发的**例外操作**（Phase 31 3.1）
 *
 * 用一个枚举而不是三个回调，是为了让「网格 / 时间线」两个视图共用同一套语义 ——
 * 两边传上来的都是同一个 [Slot] 和同一个动作，屏幕层再统一转成 VM 的调用。
 */
enum class CourseSlotAction {
    /** 「这节停课」 */
    SUSPEND,

    /** 「改期到…」 */
    MOVE,

    /** 「取消例外」 */
    CANCEL,
}

/**
 * 课表格子的「停课 / 改期」菜单（Phase 31 3.1）
 *
 * ## 为什么是长按
 *
 * 点击是「进课程编辑页」——这是最高频的动作，不能被抢走。
 * 停课 / 改期是低频的例外操作，长按是 Android 上这类二级动作的惯例
 * （长按文件 → 菜单），也不会挤占网格那一格 60dp 的宽度。
 *
 * ## 菜单项随状态变化
 *
 * - 块上**没有**例外 → 「这节停课」「改期到…」
 * - 块上**已有**例外（停课灰条 / 已改期）→ 「取消例外」「改期到…」
 *
 * 已有例外时不再显示「这节停课」：再点一次停课在数据上等价于「替换成停课」，
 * 而用户想表达的其实是「撤销」—— 给他一个语义直白的「取消例外」更好。
 *
 * ## 这个组件是「纯 UI」
 *
 * 它不碰数据库、不做日期换算 —— 只把用户的选择回调出去。
 * 日期归一化在 [com.example.personalassistant.feature.timetable.domain.usecase.RecordCourseSessionExceptionUseCase]
 * 里做（唯一写入路径），这里不重复实现那套口径。
 */
@Composable
fun CourseSlotExceptionMenu(
    expanded: Boolean,
    slot: Slot,
    onDismiss: () -> Unit,
    /** 「这节停课」 */
    onSuspend: () -> Unit,
    /** 「改期到…」 */
    onMove: () -> Unit,
    /** 「取消例外」 */
    onCancel: () -> Unit,
) {
    // 没有学期 = 没有「具体日期」= 例外无从谈起 → 这块不提供菜单。
    // （正常流程走不到这里：课表页没有学期时会先显示空状态页。）
    if (slot.date == null) return

    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (slot.exceptionId != null) {
            DropdownMenuItem(
                text = { Text("取消例外") },
                onClick = {
                    onDismiss()
                    onCancel()
                },
            )
        } else {
            DropdownMenuItem(
                text = { Text("这节停课") },
                onClick = {
                    onDismiss()
                    onSuspend()
                },
            )
        }
        DropdownMenuItem(
            text = { Text("改期到…") },
            onClick = {
                onDismiss()
                onMove()
            },
        )
    }
}

/**
 * 「改期到…」的目标（Phase 31 3.1）
 *
 * @param courseId 要改期的课
 * @param courseName 课程名（对话框标题用）
 * @param originalDate **原定日期** —— 例外锚在这一天
 * @param originalStartMinute 原时段开始（分钟数）；只用来给「留空」时做提示
 * @param originalEndMinute 原时段结束（分钟数）；只用来给「留空」时做提示
 */
data class MoveSessionTarget(
    val courseId: Long,
    val courseName: String,
    val originalDate: LocalDate,
    val originalStartMinute: Int? = null,
    val originalEndMinute: Int? = null,
)

/**
 * 「改期到…」对话框（Phase 31 3.1）
 *
 * ## 为什么用文本框而不是 Material3 的 DatePicker
 *
 * 1. 项目里已有的日期输入都是文本框（[SemesterCreateDialog] 用 `DateUtils.parseDate`
 *    解析 `yyyy-MM-dd`），保持一致，用户已经会这套输入方式。
 * 2. DatePicker 是实验性 API，且在 60dp 宽的网格场景里要额外处理对话框尺寸。
 *
 * ## 时段可以留空
 *
 * 留空 = 沿用原时段。这不是「不填就出错」，而是一个**有意义的默认值**：
 * 调课最常见的情况就是「换个日子，时间不变」。
 * 底层 `CourseSessionExceptionApplier` 对 `movedStartTime == null` 的处理正是
 * 「回落到锚课时的时段」。
 *
 * @param onConfirm 确认时回调（时段为 null = 沿用原时段）
 */
@Composable
fun MoveSessionDialog(
    target: MoveSessionTarget,
    onConfirm: (movedToDate: LocalDate, startMinute: Int?, endMinute: Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    // 默认目标日期 = 原定日期的**第二天**。
    // 为什么不是「同星期的下一周」：那是个猜测。+1 天是最不需要解释的默认，
    // 用户看到输入框里已有内容、改一下就能用。
    var dateText by remember(target) {
        mutableStateOf(formatDate(target.originalDate.plusDays(1)))
    }
    // 时段默认**留空**（= 沿用原时段），原时段以 placeholder 提示。
    var startText by remember(target) { mutableStateOf("") }
    var endText by remember(target) { mutableStateOf("") }
    var errorText by remember(target) { mutableStateOf<String?>(null) }
    var editingTime by remember(target) { mutableStateOf<Boolean?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("改期：${target.courseName}") },
        text = {
            Column {
                Text(
                    text = "原定日期：${formatDate(target.originalDate)}（${weekdayLabel(target.originalDate)}）",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                OutlinedTextField(
                    value = dateText,
                    onValueChange = {
                        dateText = it
                        errorText = null
                    },
                    label = { Text("改到哪一天") },
                    placeholder = { Text("yyyy-MM-dd") },
                    singleLine = true,
                    isError = errorText != null,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    MoveTimeChoice(
                        label = "开始",
                        value = startText,
                        hint = target.originalStartMinute?.let { DateUtils.formatMinutesOfDay(it) },
                        onClick = {
                            editingTime = true
                            errorText = null
                        },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    MoveTimeChoice(
                        label = "结束",
                        value = endText,
                        hint = target.originalEndMinute?.let { DateUtils.formatMinutesOfDay(it) },
                        onClick = {
                            editingTime = false
                            errorText = null
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = "时段留空 = 沿用原时段（${target.originalStartMinute?.let { DateUtils.formatMinutesOfDay(it) } ?: "?"}–${target.originalEndMinute?.let { DateUtils.formatMinutesOfDay(it) } ?: "?"}）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                errorText?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val parsedDate = DateUtils.parseDate(dateText.trim())
                if (parsedDate == null) {
                    errorText = "日期格式应为 yyyy-MM-dd"
                    return@TextButton
                }
                val startRaw = startText.trim()
                val endRaw = endText.trim()
                val start = if (startRaw.isEmpty()) null else DateUtils.parseMinutesOfDay(startRaw)
                val end = if (endRaw.isEmpty()) null else DateUtils.parseMinutesOfDay(endRaw)
                // 填了但解析不出来 → 格式不对（别把「解析失败」当成「留空」）
                if (startRaw.isNotEmpty() && start == null) {
                    errorText = "时间格式应为 HH:mm"
                    return@TextButton
                }
                if (endRaw.isNotEmpty() && end == null) {
                    errorText = "时间格式应为 HH:mm"
                    return@TextButton
                }
                // 只填一个 → 没法确定是一节多长的课 → 报错，别猜
                if ((start == null) != (end == null)) {
                    errorText = "开始和结束时间要一起填"
                    return@TextButton
                }
                if (start != null && end != null && end <= start) {
                    errorText = "结束时间要晚于开始时间"
                    return@TextButton
                }
                onConfirm(
                    SemesterDateResolver.toLocalDate(parsedDate),
                    start,
                    end,
                )
            }) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )

    editingTime?.let { isStart ->
        val fallback = if (isStart) {
            target.originalStartMinute ?: 8 * 60
        } else {
            target.originalEndMinute ?: target.originalStartMinute?.plus(45) ?: (9 * 60 + 45)
        }
        val minute = DateUtils.parseMinutesOfDay(
            (if (isStart) startText else endText).takeIf { it.isNotBlank() }
                ?: DateUtils.formatMinutesOfDay(fallback)
        ) ?: fallback
        ClockTimePickerDialog(
            title = if (isStart) "开始时间" else "结束时间",
            initial = LocalTime.of((minute / 60).coerceIn(0, 23), minute % 60),
            initialZone = ZoneId.systemDefault(),
            onConfirm = { time, _ ->
                val text = DateUtils.formatMinutesOfDay(time.hour * 60 + time.minute)
                if (isStart) startText = text else endText = text
                editingTime = null
            },
            onDismiss = { editingTime = null },
        )
    }
}

@Composable
private fun MoveTimeChoice(
    label: String,
    value: String,
    hint: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = value.ifBlank { hint ?: "选择时间" },
            style = MaterialTheme.typography.bodyLarge,
            color = if (value.isBlank()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** 本地日期 → `yyyy-MM-dd`（走既有的 [DateUtils.formatDate] 口径，不自己造格式器） */
private fun formatDate(date: LocalDate): String =
    DateUtils.formatDate(SemesterDateResolver.toStartOfDayMillis(date))

/** 本地日期 → 「周一」这种中文星期标签（走既有的 [DateUtils.weekdayLabel]） */
private fun weekdayLabel(date: LocalDate): String =
    DateUtils.weekdayLabel(date.dayOfWeek.value)
