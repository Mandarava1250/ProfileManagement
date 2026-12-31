package com.example.personalassistant.feature.calendar.domain.util

import com.example.personalassistant.feature.task.domain.model.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** 无日期任务完成后归到「完成日期」展示的纯函数口径。 */
class CalendarCompletedUndatedTest {

    private val zone: ZoneId = ZoneId.systemDefault()

    private fun dayStart(date: LocalDate): Long =
        date.atStartOfDay(zone).toInstant().toEpochMilli()

    @Test
    fun `completed undated task maps to its completion day`() {
        val day = LocalDate.of(2026, 12, 31)
        val completedAt = day.atTime(10, 30).atZone(zone).toInstant().toEpochMilli()
        val task = Task(
            id = 1L,
            title = "无日期任务",
            isCompleted = true,
            completedAt = completedAt,
        )

        assertTrue(CalendarTaskFilter.isCompletedUndated(task))
        assertEquals(dayStart(day), CalendarTaskFilter.completedDay(task))
        assertTrue(CalendarTaskFilter.isCompletedUndatedOnDay(task, dayStart(day)))
        assertFalse(
            CalendarTaskFilter.isCompletedUndatedOnDay(task, dayStart(day.plusDays(1))),
        )
    }

    @Test
    fun `active undated task has no completion day`() {
        val task = Task(id = 2L, title = "未完成", isCompleted = false)
        assertFalse(CalendarTaskFilter.isCompletedUndated(task))
        assertNull(CalendarTaskFilter.completedDay(task))
    }

    @Test
    fun `dated completed task keeps its due date bucket`() {
        val due = dayStart(LocalDate.of(2026, 12, 30))
        val task = Task(
            id = 3L,
            title = "有日期任务",
            dueDate = due,
            isCompleted = true,
            completedAt = dayStart(LocalDate.of(2026, 12, 31)),
        )
        assertFalse(CalendarTaskFilter.isCompletedUndated(task))
    }
}
