package com.example.personalassistant.feature.calendar.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.personalassistant.feature.calendar.presentation.WeekDayColumn
import com.example.personalassistant.feature.calendar.presentation.WeekTimeline
import com.example.personalassistant.feature.task.domain.model.Task
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class WeekCalendarViewTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val zone = ZoneId.systemDefault()
    private val day = LocalDate.now(zone)
    private val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
    private val start = day.atTime(14, 0).atZone(zone).toInstant().toEpochMilli()
    private val end = day.atTime(16, 0).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun no_time_task_is_below_date_and_click_opens_detail() {
        val task = Task(id = 707L, title = "无时间任务", dueDate = start)
        var clicked: Task? = null
        composeTestRule.setContent {
            WeekCalendarView(
                timeline = timeline(task),
                selectedDate = dayStart,
                onDateClick = {},
                onTaskClick = { clicked = it },
            )
        }

        composeTestRule.onNodeWithText("无时间任务").assertIsDisplayed().performClick()
        assertEquals(707L, clicked?.id)
    }

    @Test
    fun timed_task_click_opens_detail() {
        val task = Task(id = 708L, title = "有时间任务", startAt = start, endAt = end)
        var clicked: Task? = null
        composeTestRule.setContent {
            WeekCalendarView(
                timeline = timeline(task),
                selectedDate = dayStart,
                onDateClick = {},
                onTaskClick = { clicked = it },
            )
        }

        composeTestRule.onNodeWithText("有时间任务").assertIsDisplayed().performClick()
        assertEquals(708L, clicked?.id)
    }

    @Test
    fun no_time_task_is_above_timed_task() {
        val noTime = Task(id = 710L, title = "日期下任务", dueDate = start)
        val timed = Task(id = 711L, title = "时间轴任务", startAt = start, endAt = end)
        composeTestRule.setContent {
            WeekCalendarView(
                timeline = WeekTimeline(
                    weekStart = dayStart,
                    days = listOf(
                        WeekDayColumn(
                            date = dayStart,
                            dayOfWeek = day.dayOfWeek.value,
                            tasks = listOf(noTime, timed),
                        ),
                    ),
                ),
                selectedDate = dayStart,
                onDateClick = {},
            )
        }

        val noTimeTop = composeTestRule.onNodeWithText("日期下任务")
            .fetchSemanticsNode().boundsInRoot.top
        val timedTop = composeTestRule.onNodeWithText("时间轴任务")
            .fetchSemanticsNode().boundsInRoot.top
        assert(noTimeTop < timedTop) {
            "无开始时间任务应位于时间轴具体时间列表上方：$noTimeTop >= $timedTop"
        }
    }

    @Test
    fun undated_task_is_shown_above_week_and_click_opens_detail() {
        val task = Task(id = 709L, title = "未安排事项")
        var clicked: Task? = null
        composeTestRule.setContent {
            WeekCalendarView(
                timeline = WeekTimeline(
                    weekStart = dayStart,
                    undatedTasks = listOf(task),
                ),
                selectedDate = dayStart,
                onDateClick = {},
                onTaskClick = { clicked = it },
            )
        }

        composeTestRule.onNodeWithText("无日期任务").assertIsDisplayed()
        composeTestRule.onNodeWithText("未安排事项").assertIsDisplayed().performClick()
        assertEquals(709L, clicked?.id)
    }

    private fun timeline(task: Task): WeekTimeline {
        val monday = day.with(java.time.DayOfWeek.MONDAY)
        val weekStart = monday.atStartOfDay(zone).toInstant().toEpochMilli()
        return WeekTimeline(
            weekStart = weekStart,
            days = (0..6).map { offset ->
                val date = weekStart + offset * WeekTimeline.ONE_DAY_MILLIS
                WeekDayColumn(
                    date = date,
                    dayOfWeek = offset + 1,
                    tasks = if (date == dayStart) listOf(task) else emptyList(),
                )
            },
        )
    }
}
