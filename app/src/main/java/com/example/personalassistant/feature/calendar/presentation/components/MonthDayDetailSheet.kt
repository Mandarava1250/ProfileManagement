package com.example.personalassistant.feature.calendar.presentation.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.example.personalassistant.core.ui.theme.AppSpacing
import com.example.personalassistant.core.utils.DateUtils
import com.example.personalassistant.feature.calendar.domain.model.CalendarHabitItem
import com.example.personalassistant.feature.calendar.domain.model.DayDetail
import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.timetable.domain.model.Course
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** 月视图点击日期后展开的可滚动清单，保留完成状态并提供超过可视区域时的滑动提示。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthDayDetailSheet(
    detail: DayDetail?,
    onDismiss: () -> Unit,
    onEventClick: (Event) -> Unit,
    onTaskClick: (Task) -> Unit,
    onTaskToggle: (Task, Boolean) -> Unit,
    onCourseClick: (Course) -> Unit,
    onHabitClick: (CalendarHabitItem) -> Unit,
) {
    // 先停在半屏，用户向下看或上滑时再展开到完整高度。
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val listMaxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.84f
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg)) {
            Text("当日事项", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(AppSpacing.xs))
            if (detail == null) {
                Text("正在加载…", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(48.dp))
            } else {
                val completedTasks = detail.tasks.count { it.isCompleted }
                val total = detail.totalCount
                Text(
                    dateTitle(detail.date) + " · 共 " + total + " 项",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (detail.tasks.isNotEmpty()) {
                    Text(
                        "任务完成 " + completedTasks + "/" + detail.tasks.size,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (total > 4) {
                    Text(
                        "上滑展开并查看全部 " + total + " 项",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.height(AppSpacing.xs))
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = listMaxHeight),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                ) {
                    if (detail.events.isNotEmpty()) {
                        item(key = "events-title") { SectionTitle("日程") }
                        items(detail.events, key = { "event-" + it.id }) { event ->
                            DetailRow(event.title, eventTime(event)) { onEventClick(event) }
                        }
                    }
                    if (detail.tasks.isNotEmpty()) {
                        item(key = "tasks-title") { SectionTitle("任务") }
                        items(detail.tasks, key = { "task-" + it.id }) { task ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { onTaskClick(task) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = task.isCompleted,
                                    onCheckedChange = { checked -> onTaskToggle(task, checked) },
                                )
                                Text(
                                    text = task.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    textDecoration = if (task.isCompleted) TextDecoration.LineThrough else null,
                                    color = if (task.isCompleted) MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    if (detail.courses.isNotEmpty()) {
                        item(key = "courses-title") { SectionTitle("课程") }
                        items(detail.courses, key = { "course-" + it.id }) { course ->
                            DetailRow(
                                title = course.name,
                                subtitle = DateUtils.formatMinutesOfDay(course.startTime) + "–" +
                                    DateUtils.formatMinutesOfDay(course.endTime),
                            ) { onCourseClick(course) }
                        }
                    }
                    if (detail.habits.isNotEmpty()) {
                        item(key = "habits-title") { SectionTitle("习惯") }
                        items(detail.habits, key = { "habit-" + it.habitId }) { habit ->
                            DetailRow(
                                title = habit.name,
                                subtitle = (if (habit.isMet) "已达成 " else "未达成 ") + habit.progressText,
                            ) { onHabitClick(habit) }
                        }
                    }
                }
            }
        }
    }
}

private fun dateTitle(date: Long): String {
    val day = Instant.ofEpochMilli(date).atZone(ZoneId.systemDefault()).toLocalDate()
    val week = day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.CHINA)
    return day.monthValue.toString() + "月" + day.dayOfMonth.toString() + "日 " + week
}

private fun eventTime(event: Event): String = when {
    event.isAllDay -> "全天"
    event.startTime != null && event.endTime != null ->
        DateUtils.formatTime(event.startTime) + "–" + DateUtils.formatTime(event.endTime)
    event.startTime != null -> DateUtils.formatTime(event.startTime)
    else -> ""
}

@Composable
private fun SectionTitle(title: String) {
    Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        Spacer(Modifier.height(AppSpacing.xs))
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun DetailRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = AppSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
