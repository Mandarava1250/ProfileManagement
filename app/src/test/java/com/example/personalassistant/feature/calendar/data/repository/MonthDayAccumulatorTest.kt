package com.example.personalassistant.feature.calendar.data.repository

import com.example.personalassistant.feature.calendar.domain.model.CalendarMonthItemKind
import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.habit.domain.model.Habit
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.timetable.domain.model.Course
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MonthDayAccumulatorTest {

    @Test
    fun buildsCountsAndKeepsSourceOrder() {
        val today = 1_000L
        val accumulator = MonthDayAccumulator(today)

        accumulator.addEvents(listOf(Event(id = 11L, title = "日程", date = today)))
        accumulator.addTasks(
            listOf(
                Task(id = 21L, title = "任务一"),
                Task(id = 22L, title = "任务二"),
            ),
            completed = false,
        )
        accumulator.addTask(Task(id = 23L, title = "已完成"), completed = true)
        accumulator.addCourses(
            listOf(
                Course(
                    id = 31L,
                    name = "课程",
                    dayOfWeek = 1,
                    startTime = 480,
                    endTime = 570,
                    color = 0xFF3366CC.toInt(),
                ),
            ),
        )
        accumulator.addHabits(listOf(Habit(id = 41L, name = "习惯")))

        val summary = accumulator.build(today = today)

        assertEquals(1, summary.eventCount)
        assertEquals(2, summary.taskCount)
        assertEquals(1, summary.completedTaskCount)
        assertEquals(1, summary.courseCount)
        assertEquals(1, summary.habitCount)
        assertTrue(summary.isToday)
        assertEquals(
            listOf(
                CalendarMonthItemKind.EVENT,
                CalendarMonthItemKind.TASK,
                CalendarMonthItemKind.TASK,
                CalendarMonthItemKind.TASK,
                CalendarMonthItemKind.COURSE,
                CalendarMonthItemKind.HABIT,
            ),
            summary.items.map { it.kind },
        )
        assertEquals(listOf(11L, 21L, 22L, 23L, 31L, 41L), summary.items.map { it.sourceId })
    }
}
