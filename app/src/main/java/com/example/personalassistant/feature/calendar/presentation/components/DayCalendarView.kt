package com.example.personalassistant.feature.calendar.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.personalassistant.core.ui.components.AppCard
import com.example.personalassistant.core.ui.components.CanvasSurface
import com.example.personalassistant.core.ui.components.SectionLabel
import com.example.personalassistant.core.ui.components.PriorityCheckbox
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.core.ui.theme.AppRowTitle
import com.example.personalassistant.core.ui.theme.LocalAppColors
import com.example.personalassistant.core.ui.theme.LocalAppSurfaces
import com.example.personalassistant.feature.calendar.domain.model.CalendarConflictEntry
import com.example.personalassistant.feature.calendar.domain.model.CalendarHabitItem
import com.example.personalassistant.feature.calendar.domain.model.DayDetail
import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskPriority
import com.example.personalassistant.feature.timetable.domain.model.Course
import java.time.Instant
import java.time.ZoneId

/**
 * 日视图 = 今日总览（Phase 14）
 *
 * 自上而下两段，顺序是刻意的 —— 先看要做什么，再看时间怎么排：
 *
 * 1. **今日待办**：来自 [DayDetail.tasks]，可直接勾选完成
 * 2. **时间轴**：课程、事件、任务按真实时段平铺
 *
 * 预算与零钱池入口保留在顶栏「更多」菜单里，避免占用 v3 中当日待办的视觉起点。
 *
 * 与 Phase 7c 的区别：原来是「全天 / 日程 / 任务 / 课程」四段卡片流，
 * 时间块只写 `HH:mm 标题` 不占位置；现在是真正的时间轴
 * （行高固定 1 小时，块的高度就是它真实占的时长）。
 *
 * 时间轴本体在 [DayTimelineView] —— 日视图和周视图共用同一份画法。
 */
@Composable
fun DayCalendarView(
    date: Long,
    dayDetail: DayDetail?,
    modifier: Modifier = Modifier,
    onToggleTask: (Task, Boolean) -> Unit = { _, _ -> },
    // Phase 20.6：点标题跳清单项详情
    onTaskClick: (Task) -> Unit = {},
    onCourseClick: (Course) -> Unit = {},
    onEventClick: (Event) -> Unit = {},
    // Phase 20.1：点时钟图标设置清单项的时间段
    onTaskTimeRangeClick: (Task) -> Unit = {},
    // Phase 20.5：清单项 ↔ 课程 的冲突
    conflicts: List<CalendarConflictEntry> = emptyList(),
    // Phase 24B：习惯打卡的 + / −（habitId, delta）
    onHabitCheckIn: (Long, Int) -> Unit = { _, _ -> },
) {
    val allDayEvents = remember(dayDetail) {
        dayDetail?.events?.filter { it.isEffectivelyAllDay }.orEmpty()
    }
    val timedEvents = remember(dayDetail) {
        dayDetail?.events?.filter { !it.isEffectivelyAllDay && it.startTime != null }.orEmpty()
    }
    val tasks = remember(dayDetail) { dayDetail?.tasks.orEmpty() }
    val courses = remember(dayDetail) { dayDetail?.courses.orEmpty() }
    val habits = remember(dayDetail) { dayDetail?.habits.orEmpty() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 84.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (tasks.isNotEmpty()) {
            CanvasSurface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 2.dp),
                fillContent = false,
            ) {
                DayTodoSection(
                    tasks = tasks,
                    onToggleTask = onToggleTask,
                    onTaskClick = onTaskClick,
                    onTaskTimeRangeClick = onTaskTimeRangeClick,
                )
            }
        }

        if (habits.isNotEmpty()) {
            CanvasSurface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                fillContent = false,
            ) {
                DayHabitSection(
                    habits = habits,
                    onCheckIn = { habitId, delta -> onHabitCheckIn(habitId, delta) },
                )
            }
        }

        // Phase 20.5：清单项与课程撞车了 —— 复用事件编辑器那套冲突横幅
        conflicts.forEach { conflict ->
            ConflictWarningBanner(info = conflict.toEventConflictInfo())
        }

        // ===== 全天事件 =====
        if (allDayEvents.isNotEmpty()) {
            CanvasSurface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                fillContent = false,
            ) {
                AllDayRow(events = allDayEvents)
            }
        }

        // ===== 3. 时间轴（v3：时间列 + 3dp 色条 + 标题/地点 的平铺行）=====
        CanvasSurface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            fillContent = false,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                DayTimelineSection(
                    courses = courses,
                    timedEvents = timedEvents,
                    tasks = tasks,
                    date = date,
                    onTaskClick = onTaskClick,
                    onCourseClick = onCourseClick,
                    onEventClick = onEventClick,
                )
            }
        }
    }
}

@Composable
private fun DayTimelineSection(
    courses: List<com.example.personalassistant.feature.timetable.domain.model.Course>,
    timedEvents: List<Event>,
    tasks: List<Task>,
    date: Long,
    onTaskClick: (Task) -> Unit,
    onCourseClick: (Course) -> Unit,
    onEventClick: (Event) -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val blocks = remember(courses, timedEvents, tasks, date, primary) {
        buildTimelineBlocks(courses, timedEvents, tasks, primary, date)
            .sortedBy { it.startMinute }
    }
    SectionLabel(title = "时间轴", count = "${blocks.size} 项")
    if (blocks.isEmpty()) {
        Text(
            text = "今天没有课程和日程",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
        )
        return
    }

    val nowMinute = remember { com.example.personalassistant.core.utils.DateUtils.currentMinuteOfDay() }
    val nowInk = LocalAppColors.current.nowInk
    val nowIndex = if (isToday(date)) {
        blocks.indexOfFirst { it.startMinute > nowMinute }.let { if (it < 0) blocks.size else it }
    } else {
        -1
    }
    blocks.forEachIndexed { index, block ->
        if (index == nowIndex) {
            DayNowRow(nowInk = nowInk, nowMinute = nowMinute)
        }
        val color = block.color
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    when (block.sourceKind) {
                        TimelineSourceKind.COURSE -> courses
                            .firstOrNull { it.id == block.sourceId }
                            ?.let(onCourseClick)
                        TimelineSourceKind.EVENT -> timedEvents
                            .firstOrNull { it.id == block.sourceId }
                            ?.let(onEventClick)
                        TimelineSourceKind.TASK -> tasks
                            .firstOrNull { it.id == block.sourceId }
                            ?.let(onTaskClick)
                        null -> Unit
                    }
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.width(46.dp)) {
                Text(
                    text = com.example.personalassistant.core.utils.DateUtils.formatMinutesOfDay(block.startMinute),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                Text(
                    text = com.example.personalassistant.core.utils.DateUtils.formatMinutesOfDay(block.endMinute),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = block.title,
                    style = AppRowTitle,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = listOfNotNull(
                    block.subtitle?.takeIf { it.isNotBlank() },
                    if (block.crossesMidnight) "跨天" else null,
                ).joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
        }
    }
    if (nowIndex == blocks.size) {
        DayNowRow(nowInk = nowInk, nowMinute = nowMinute)
    }
}

@Composable
private fun DayNowRow(nowInk: Color, nowMinute: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(nowInk),
        )
        Spacer(Modifier.width(7.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(nowInk),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = "${com.example.personalassistant.core.utils.DateUtils.formatMinutesOfDay(nowMinute)} 现在",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = nowInk,
        )
    }
}

// =====================================================================
// 2. 今日待办
// =====================================================================

/**
 * 待办列表（日视图与周视图共用）
 */
@Composable
internal fun DayTodoSection(
    tasks: List<Task>,
    onToggleTask: (Task, Boolean) -> Unit,
    title: String = "今日待办",
    onTaskClick: (Task) -> Unit = {},
    onTaskTimeRangeClick: (Task) -> Unit = {},
) {
    if (tasks.isEmpty()) return
    val appColors = LocalAppColors.current

    Column(modifier = Modifier.fillMaxWidth()) {
        SectionLabel(title = title, count = "${tasks.size}")
        tasks.forEach { task ->
            DayTodoRow(
                task = task,
                onToggle = { done -> onToggleTask(task, done) },
                onClick = { onTaskClick(task) },
                onTimeRangeClick = { onTaskTimeRangeClick(task) },
            )
        }
    }
}

@Composable
internal fun DayTodoRow(
    task: Task,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit = {},
    onTimeRangeClick: () -> Unit = {},
) {
    val appColors = LocalAppColors.current
    val priorityColor = when (task.priority) {
        TaskPriority.URGENT_IMPORTANT -> appColors.priorityHighInk
        TaskPriority.NOT_URGENT_IMPORTANT -> appColors.priorityMediumInk
        TaskPriority.URGENT_NOT_IMPORTANT -> appColors.priorityBlueInk
        TaskPriority.NOT_URGENT_NOT_IMPORTANT -> appColors.priorityTealInk
        TaskPriority.NONE -> MaterialTheme.colorScheme.outline
    }
    // Phase 20.1：带时间段的清单项显示它自己的时段（没有才显示截止时刻）
    val rangeText = remember(task.startAt, task.endAt) { taskTimeRangeText(task) }

    val timeText = rangeText ?: task.dueDate?.let { due ->
        remember(due, ZoneId.systemDefault()) { dueTimeText(due) }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            PriorityCheckbox(
                checked = task.isCompleted,
                priorityColor = priorityColor,
                onCheckedChange = onToggle,
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = AppRowTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = null,
                    color = if (task.isCompleted) MaterialTheme.colorScheme.outline
                    else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.clickable { onClick() },
                )
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (timeText != null) {
                        CalendarMetaItem(
                            icon = Icons.Outlined.CalendarMonth,
                            text = timeText,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                    task.amount?.let { amount ->
                        Text(
                            text = String.format(java.util.Locale.CHINA, "¥%.2f", amount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                            maxLines = 1,
                        )
                    }
                }
            }
            IconButton(
                onClick = onTimeRangeClick,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = "设置时间段",
                    tint = if (rangeText != null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

// =====================================================================
// 3. 习惯打卡
// =====================================================================

/**
 * 当天的习惯打卡列表（Phase 24B）
 *
 * 习惯没有时刻，所以它不进时间轴 —— 摆在「今日待办」下面，
 * 每行一个「+ / −」，点一下就打卡 / 撤销。
 *
 * count 记的是**这一天**的次数 —— 日视图显示的是选中日，不是「今天」。
 */
@Composable
internal fun DayHabitSection(
    habits: List<CalendarHabitItem>,
    onCheckIn: (habitId: Long, delta: Int) -> Unit,
    title: String = "习惯打卡",
) {
    if (habits.isEmpty()) return

    Column(modifier = Modifier.fillMaxWidth()) {
        SectionLabel(title = title, count = "${habits.size}")
        habits.forEach { habit ->
            CalendarHabitRow(
                habit = habit,
                onCheckIn = { onCheckIn(habit.habitId, 1) },
                onUndo = { onCheckIn(habit.habitId, -1) },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

@Composable
private fun CalendarMetaItem(
    icon: ImageVector,
    text: String,
    color: Color,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(13.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = color,
            maxLines = 1,
        )
    }
}

/**
 * Phase 20.1：清单项的时间段文案（HH:mm-HH:mm），没填时段 → null
 */
private fun taskTimeRangeText(task: Task): String? {
    val start = task.startAt ?: return null
    val end = task.endAt ?: return null
    return "${dueTimeText(start)}-${dueTimeText(end)}"
}

private fun dueTimeText(millis: Long): String {
    val zone = ZoneId.systemDefault()
    val time = Instant.ofEpochMilli(millis).atZone(zone).toLocalTime()
    return String.format(java.util.Locale.CHINA, "%02d:%02d", time.hour, time.minute)
}

// =====================================================================
// 全天事件
// =====================================================================

@Composable
private fun AllDayRow(events: List<Event>) {
    AppCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(AppSpacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.CalendarMonth,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "全天",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(AppSpacing.xxs))
        events.forEach { event ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(event.color)),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
