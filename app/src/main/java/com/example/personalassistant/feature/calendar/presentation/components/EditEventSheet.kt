package com.example.personalassistant.feature.calendar.presentation.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.personalassistant.R
import com.example.personalassistant.feature.calendar.presentation.EventEditState
import com.example.personalassistant.feature.calendar.domain.model.EventCategory
import com.example.personalassistant.feature.calendar.domain.model.EventConflictInfo
import com.example.personalassistant.feature.calendar.domain.recurrence.RecurrenceFreq
import com.example.personalassistant.feature.calendar.domain.recurrence.RecurrenceRule
import com.example.personalassistant.feature.calendar.domain.recurrence.WeekDay
import com.example.personalassistant.core.utils.DateUtils
import com.example.personalassistant.core.ui.components.ClockTimePickerDialog
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Phase 7c Sub-step 5：事件编辑 BottomSheet（新建 / 编辑复用）
 *
 * ## 接口（Stateless）
 * - 父组件持有 [EventEditState] + 派发修改回调
 * - 父组件负责判断「保存」按钮是否禁用（这里只调用 onSave）
 * - 时间字段：hasTime=false → 隐藏时段；hasTime=true → 显示 hh:mm 输入框
 *
 * ## 字段
 * - 标题（必填）
 * - 日期显示（read-only，编辑日期通过主日历导航，不在此 Sheet 内改）
 * - 全天开关：true → 隐藏开始/结束时间
 * - 有时段开关：true → 显示开始/结束时间
 * - 分类 / 备注 / 提醒分钟数
 * - 删除按钮（仅 originalId > 0 显示）
 *
 * 设计取舍：
 * - 表单字段用本地 mutableStateOf 而不是直接 EventEditState.copy（避免每次按键触发整个 UIState 重组）
 * - onTitleChange / onNoteChange 父组件调用时手动 copy 一次
 * - 时间字段用两个 TextField 拼"HH:mm"格式，不引 DatePickerDialog（保持轻量）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditEventSheet(
    state: EventEditState,
    onTitleChange: (String) -> Unit,
    onToggleAllDay: (Boolean) -> Unit,
    onToggleHasTime: (Boolean) -> Unit,
    onStartTimeChange: (hour: Int, minute: Int) -> Unit,
    onEndTimeChange: (hour: Int, minute: Int) -> Unit,
    onCategoryChange: (Long?) -> Unit,
    onManageCategories: () -> Unit = {},
    onNoteChange: (String) -> Unit,
    onReminderChange: (Int?) -> Unit,
    /**
     * Phase 31：重复规则变化（频率 / 间隔 / BYDAY / 结束方式）
     *
     * - null → 不重复
     * - 非 null → 提交时 toRfcString() 写入 DB 的 `events.rrule`
     */
    onRecurrenceChange: (RecurrenceRule?) -> Unit = {},
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    availableCategories: List<EventCategory> = emptyList(),
    /**
     * Phase 8 Sub-step 9 Step 4.2：实时冲突检测结果（debounce 150ms 后）
     * - null = 编辑器未打开 / 整天事件 / 无学期 / 学期外
     * - 非 null = [DetectEventLiveConflictsUseCase] 的最新结果
     *
     - 只在 [state.hasTime] = true 时显示（整天模式下时段隐藏，不可能冲突）
     */
    liveConflict: EventConflictInfo? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    val dateText = remember(state.date) {
        Instant.ofEpochMilli(state.date).atZone(zone).toLocalDate()
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyy 年 M 月 d 日 EEEE", java.util.Locale.CHINA))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            // 顶部标题
            Text(
                // Phase 33：日历不再新建事件，这个 sheet 只服务「编辑已有事件」
                text = "编辑事件",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = dateText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))

            // ===== 标题 =====
            OutlinedTextField(
                value = state.title,
                onValueChange = onTitleChange,
                label = { Text("标题") },
                singleLine = true,
                isError = state.title.isBlank(),
                supportingText = if (state.title.isBlank()) {
                    { Text("标题不能为空") }
                } else null,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))

            // ===== 全天开关 =====
            ToggleRow(
                label = "全天",
                checked = state.isAllDay,
                onCheckedChange = onToggleAllDay,
            )

            // ===== 有时段开关 =====
            ToggleRow(
                label = "指定时段",
                checked = state.hasTime,
                onCheckedChange = onToggleHasTime,
            )

            // ===== 时段选择（hasTime=true 时显示）=====
            if (state.hasTime) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TimeField(
                        label = "开始",
                        hour = state.startHour,
                        minute = state.startMinute,
                        onChange = onStartTimeChange,
                        modifier = Modifier.weight(1f),
                    )
                    TimeField(
                        label = "结束",
                        hour = state.endHour,
                        minute = state.endMinute,
                        onChange = onEndTimeChange,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Phase 8 Sub-step 9 Step 4.2：实时冲突横幅（debounce 后）
                // - info.conflictingCourses 为空时组件内部短路不渲染
                // - 整天模式 hasTime=false 时本块根本不进入
                if (liveConflict != null && liveConflict.conflictingCourses.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    ConflictWarningBanner(info = liveConflict)
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))

            // ===== 分类选择 =====
            // Phase 8 Sub-step 9：从 TextField 改为 Chip 风格选择器 + “管理分类”入口
            CategorySelectorRow(
                selectedCategoryId = state.categoryId,
                onSelect = onCategoryChange,
                onManageCategories = onManageCategories,
                // 修复：这里原本漏传了 availableCategories —— 子组件默认值是 emptyList()，
                // 导致分类 chip 行永远只渲染出「无」一个，用户一个分类都选不了。
                availableCategories = availableCategories,
            )
            Spacer(Modifier.height(12.dp))

            // ===== 备注 =====
            OutlinedTextField(
                value = state.note,
                onValueChange = onNoteChange,
                label = { Text("备注（可选）") },
                singleLine = false,
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))

            // ===== 提醒 =====
            ReminderRow(
                reminderMinutes = state.reminderMinutes,
                onChange = onReminderChange,
            )

            Spacer(Modifier.height(12.dp))

            // ===== 重复规则（Phase 31）=====
            RecurrenceSection(
                rule = state.recurrence,
                eventDate = remember(state.date, zone) {
                    Instant.ofEpochMilli(state.date).atZone(zone).toLocalDate()
                },
                onChange = onRecurrenceChange,
            )

            Spacer(Modifier.height(20.dp))

            // ===== 操作按钮 =====
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!state.isNew) {
                    OutlinedButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = null)
                        Spacer(Modifier.padding(end = 4.dp))
                        Text("删除")
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) {
                    Text("取消")
                }
                Button(
                    onClick = onSave,
                    enabled = state.title.isNotBlank(),
                ) {
                    Text("保存")
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * Phase 8 Sub-step 9：分类选择行（Chip + 「管理」按钮）
 *
 * - 水平滚动展示所有预置 + 自定义分类（按 sortOrder）
 * - 选中状态用边框 + 填充色高亮
 * - 「管理」按钮跳到 [CategoryManagementDialog]
 */
@Composable
fun CategorySelectorRow(
    selectedCategoryId: Long?,
    onSelect: (Long?) -> Unit,
    onManageCategories: () -> Unit,
    availableCategories: List<EventCategory> = emptyList(),
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("分类", style = MaterialTheme.typography.bodyLarge)
            TextButton(
                onClick = onManageCategories,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.size(4.dp))
                Text("管理", style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.size(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CategoryChip(
                label = "无",
                color = MaterialTheme.colorScheme.outline,
                selected = selectedCategoryId == null,
                onClick = { onSelect(null) },
            )
            availableCategories.forEach { category ->
                CategoryChip(
                    label = category.name,
                    color = Color(category.color),
                    selected = selectedCategoryId == category.id,
                    onClick = { onSelect(category.id) },
                )
            }
        }
    }
}

/**
 * 单个分类 Chip
 */
@Composable
private fun CategoryChip(
    label: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val containerColor = if (selected) color.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = if (selected) androidx.compose.foundation.BorderStroke(2.dp, color) else null,
        modifier = Modifier
            .heightIn(min = 36.dp)
            .padding(vertical = 4.dp),
    ) {
        TextButton(
            onClick = onClick,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        ) {
            androidx.compose.foundation.layout.Box(modifier = Modifier.size(10.dp)) {
                androidx.compose.material3.Surface(
                    color = color,
                    shape = androidx.compose.foundation.shape.CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {}
            }
            Spacer(Modifier.size(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeField(
    label: String,
    hour: Int?,
    minute: Int?,
    onChange: (hour: Int, minute: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPicker by remember { mutableStateOf(false) }
    val resolvedHour = hour ?: 0
    val resolvedMinute = minute ?: 0
    Column(
        modifier = modifier
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
            .clickable { showPicker = true }
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = if (hour != null && minute != null) "%02d:%02d".format(hour, minute) else "未设置",
            style = MaterialTheme.typography.bodyLarge,
        )
    }
    if (showPicker) {
        ClockTimePickerDialog(
            title = "${label}时间",
            initial = LocalTime.of(resolvedHour, resolvedMinute),
            initialZone = ZoneId.systemDefault(),
            onConfirm = { time, _ ->
                onChange(time.hour, time.minute)
                showPicker = false
            },
            onDismiss = { showPicker = false },
        )
    }
}

/**
 * 提醒分钟数：null = 不提醒；常见值 0/5/10/15/30/60
 */
@Composable
private fun ReminderRow(
    reminderMinutes: Int?,
    onChange: (Int?) -> Unit,
) {
    val options = remember { listOf<Pair<String, Int?>>(
        "无" to null,
        "准时" to 0,
        "5 分钟" to 5,
        "15 分钟" to 15,
        "30 分钟" to 30,
        "1 小时" to 60,
    ) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text("提醒", style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (label, value) ->
                val selected = reminderMinutes == value
                if (selected) {
                    Button(
                        onClick = { onChange(value) },
                        modifier = Modifier.weight(1f).heightIn(min = 40.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    ) { Text(label, maxLines = 1) }
                } else {
                    OutlinedButton(
                        onClick = { onChange(value) },
                        modifier = Modifier.weight(1f).heightIn(min = 40.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    ) { Text(label, maxLines = 1) }
                }
            }
        }
    }
}

/**
 * Phase 31：重复规则区块
 *
 * ## 结构
 * - 频率：不重复 / 每天 / 每周 / 每月 / 每年
 * - 间隔：每 N（天 / 周 / 月 / 年）
 * - 重复的星期（只有「每周」才有）
 * - 结束：永不 / 指定日期 / 重复次数
 *
 * ## 为什么默认规则「贴着事件本身」推
 *
 * - 「每周」默认选中**事件那天的星期几**（点周三的会想要每周三，不是每周一）
 * - 「每月」默认用**事件那天的号数**（15 号的会想要每月 15 号）
 * - 「每年」默认用**事件那天的月 + 号**
 *
 * ## 为什么结束方式只有三种
 *
 * RFC 5545 的 COUNT 与 UNTIL 互斥，UI 上只能二选一；
 * 「永不」= 两个都不填。
 */
@Composable
private fun RecurrenceSection(
    rule: RecurrenceRule?,
    eventDate: LocalDate,
    onChange: (RecurrenceRule?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val freq = rule?.freq
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.calendar_repeat_title),
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RecurrenceChip(
                label = stringResource(R.string.calendar_repeat_none),
                selected = freq == null,
                onClick = { onChange(null) },
            )
            RecurrenceChip(
                label = stringResource(R.string.calendar_repeat_daily),
                selected = freq == RecurrenceFreq.DAILY,
                onClick = { onChange(rule.buildFor(RecurrenceFreq.DAILY, eventDate)) },
            )
            RecurrenceChip(
                label = stringResource(R.string.calendar_repeat_weekly),
                selected = freq == RecurrenceFreq.WEEKLY,
                onClick = { onChange(rule.buildFor(RecurrenceFreq.WEEKLY, eventDate)) },
            )
            RecurrenceChip(
                label = stringResource(R.string.calendar_repeat_monthly),
                selected = freq == RecurrenceFreq.MONTHLY,
                onClick = { onChange(rule.buildFor(RecurrenceFreq.MONTHLY, eventDate)) },
            )
            RecurrenceChip(
                label = stringResource(R.string.calendar_repeat_yearly),
                selected = freq == RecurrenceFreq.YEARLY,
                onClick = { onChange(rule.buildFor(RecurrenceFreq.YEARLY, eventDate)) },
            )
        }

        if (rule == null) return@Column

        // ===== 间隔 =====
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.calendar_repeat_interval),
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(
                onClick = { onChange(rule.copy(interval = (rule.interval - 1).coerceAtLeast(1))) },
                enabled = rule.interval > 1,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
            ) { Text("-") }
            Text(
                text = rule.interval.toString(),
                style = MaterialTheme.typography.bodyLarge,
            )
            OutlinedButton(
                onClick = {
                    onChange(rule.copy(interval = (rule.interval + 1).coerceAtMost(MAX_INTERVAL)))
                },
                enabled = rule.interval < MAX_INTERVAL,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
            ) { Text("+") }
            Text(
                text = stringResource(rule.freq.unitLabelRes()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // ===== 重复的星期（只有「每周」有）=====
        if (rule.freq == RecurrenceFreq.WEEKLY) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.calendar_repeat_weekdays),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WeekDay.values().forEach { weekDay ->
                    RecurrenceChip(
                        label = stringResource(weekDay.labelRes()),
                        selected = weekDay in rule.byDay,
                        onClick = {
                            val next = if (weekDay in rule.byDay) {
                                rule.byDay - weekDay
                            } else {
                                rule.byDay + weekDay
                            }
                            // 一个星期都不选 = 每天都重复（等价于「不选 BYDAY」）
                            onChange(rule.copy(byDay = next))
                        },
                    )
                }
            }
        }

        // ===== 结束方式 =====
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.calendar_repeat_end),
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RecurrenceChip(
                label = stringResource(R.string.calendar_repeat_end_never),
                selected = rule.count == null && rule.until == null,
                onClick = { onChange(rule.copy(count = null, until = null)) },
            )
            RecurrenceChip(
                label = stringResource(R.string.calendar_repeat_end_on),
                selected = rule.until != null,
                onClick = {
                    val until = rule.until ?: eventDate.plusMonths(1)
                    onChange(rule.copy(count = null, until = until))
                },
            )
            RecurrenceChip(
                label = stringResource(R.string.calendar_repeat_end_count),
                selected = rule.count != null,
                onClick = {
                    val count = rule.count ?: DEFAULT_REPEAT_COUNT
                    onChange(rule.copy(count = count, until = null))
                },
            )
        }

        if (rule.until != null) {
            Spacer(Modifier.height(8.dp))
            var untilText by remember(rule.until) { mutableStateOf(rule.until.toString()) }
            OutlinedTextField(
                value = untilText,
                onValueChange = { text ->
                    untilText = text
                    val parsed = runCatching { LocalDate.parse(text.trim()) }.getOrNull()
                    if (parsed != null) onChange(rule.copy(count = null, until = parsed))
                },
                label = { Text(stringResource(R.string.calendar_repeat_until_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (rule.count != null) {
            Spacer(Modifier.height(8.dp))
            var countText by remember(rule.count) { mutableStateOf(rule.count.toString()) }
            OutlinedTextField(
                value = countText,
                onValueChange = { text ->
                    countText = text
                    val parsed = text.trim().toIntOrNull()
                    if (parsed != null && parsed >= 1) onChange(rule.copy(count = parsed, until = null))
                },
                label = { Text(stringResource(R.string.calendar_repeat_count_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 重复规则用的 Chip（沿用分类 Chip 的视觉风格） */
@Composable
private fun RecurrenceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    CategoryChip(
        label = label,
        color = MaterialTheme.colorScheme.primary,
        selected = selected,
        onClick = onClick,
    )
}

/**
 * 换频率时构造新的规则
 *
 * - 保留原来的间隔 / 结束方式
 * - BYDAY / BYMONTHDAY / BYMONTH 沿用原来的；没有就按**事件本身**推一个默认值
 */
private fun RecurrenceRule?.buildFor(freq: RecurrenceFreq, eventDate: LocalDate): RecurrenceRule {
    val old = this
    val interval = old?.interval ?: 1
    val count = old?.count
    val until = old?.until
    return when (freq) {
        RecurrenceFreq.DAILY -> RecurrenceRule(
            freq = freq,
            interval = interval,
            count = count,
            until = until,
        )
        RecurrenceFreq.WEEKLY -> RecurrenceRule(
            freq = freq,
            interval = interval,
            count = count,
            until = until,
            byDay = old?.byDay?.takeIf { it.isNotEmpty() } ?: setOf(eventDate.toWeekDay()),
        )
        RecurrenceFreq.MONTHLY -> RecurrenceRule(
            freq = freq,
            interval = interval,
            count = count,
            until = until,
            byMonthDay = old?.byMonthDay?.takeIf { it.isNotEmpty() } ?: setOf(eventDate.dayOfMonth),
        )
        RecurrenceFreq.YEARLY -> RecurrenceRule(
            freq = freq,
            interval = interval,
            count = count,
            until = until,
            byMonth = old?.byMonth?.takeIf { it.isNotEmpty() } ?: setOf(eventDate.monthValue),
            byMonthDay = old?.byMonthDay?.takeIf { it.isNotEmpty() } ?: setOf(eventDate.dayOfMonth),
        )
    }
}

/** 本地日历日 → 星期几 */
private fun LocalDate.toWeekDay(): WeekDay = when (dayOfWeek) {
    java.time.DayOfWeek.MONDAY -> WeekDay.MONDAY
    java.time.DayOfWeek.TUESDAY -> WeekDay.TUESDAY
    java.time.DayOfWeek.WEDNESDAY -> WeekDay.WEDNESDAY
    java.time.DayOfWeek.THURSDAY -> WeekDay.THURSDAY
    java.time.DayOfWeek.FRIDAY -> WeekDay.FRIDAY
    java.time.DayOfWeek.SATURDAY -> WeekDay.SATURDAY
    java.time.DayOfWeek.SUNDAY -> WeekDay.SUNDAY
}

/** 频率的单位文案（天 / 周 / 月 / 年） */
private fun RecurrenceFreq.unitLabelRes(): Int = when (this) {
    RecurrenceFreq.DAILY -> R.string.calendar_repeat_unit_day
    RecurrenceFreq.WEEKLY -> R.string.calendar_repeat_unit_week
    RecurrenceFreq.MONTHLY -> R.string.calendar_repeat_unit_month
    RecurrenceFreq.YEARLY -> R.string.calendar_repeat_unit_year
}

/** 星期几的文案 */
private fun WeekDay.labelRes(): Int = when (this) {
    WeekDay.MONDAY -> R.string.calendar_repeat_weekday_1
    WeekDay.TUESDAY -> R.string.calendar_repeat_weekday_2
    WeekDay.WEDNESDAY -> R.string.calendar_repeat_weekday_3
    WeekDay.THURSDAY -> R.string.calendar_repeat_weekday_4
    WeekDay.FRIDAY -> R.string.calendar_repeat_weekday_5
    WeekDay.SATURDAY -> R.string.calendar_repeat_weekday_6
    WeekDay.SUNDAY -> R.string.calendar_repeat_weekday_7
}

/** 间隔上限（再大就没意义了） */
private const val MAX_INTERVAL = 30

/** 「重复次数」的默认值 */
private const val DEFAULT_REPEAT_COUNT = 10
