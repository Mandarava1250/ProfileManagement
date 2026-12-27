package com.example.personalassistant.feature.calendar.domain.util

import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.calendar.presentation.components.weekMinuteOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** 周视图任务分流规则：没有起止时间、只有开始时间、已有开始和结束时间。 */
class CalendarTaskFilterTest {
    private val zone = ZoneId.systemDefault()
    private val day = LocalDate.of(2026, 12, 24)
    private val midnight = day.atStartOfDay(zone).toInstant().toEpochMilli()
    private val atNoon = day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private val atFourteen = day.atTime(14, 0).atZone(zone).toInstant().toEpochMilli()
    private val atSixteen = day.atTime(16, 0).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `task without start and end stays below the date even when due has a clock time`() {
        val task = Task(title = "普通任务", dueDate = atNoon)

        assertTrue(CalendarTaskFilter.shouldShowInWeekAllDay(task, zone))
        assertFalse(CalendarTaskFilter.shouldShowInWeekTimeline(task, zone))
    }

    @Test
    fun `task with start but no end keeps the existing timeline behavior`() {
        val task = Task(title = "只有开始", startAt = atFourteen, dueDate = atFourteen)

        assertFalse(CalendarTaskFilter.shouldShowInWeekAllDay(task, zone))
        assertTrue(CalendarTaskFilter.shouldShowInWeekTimeline(task, zone))
    }

    @Test
    fun `task without start time goes below the date even if due is saved as end`() {
        val task = Task(title = "旧数据无开始", dueDate = atNoon, endAt = atNoon)

        assertTrue(CalendarTaskFilter.shouldShowInWeekAllDay(task, zone))
        assertFalse(CalendarTaskFilter.shouldShowInWeekTimeline(task, zone))
    }

    @Test
    fun `task without date or start time is classified as undated`() {
        assertTrue(CalendarTaskFilter.isUndated(Task(title = "无日期任务")))
        assertFalse(CalendarTaskFilter.isUndated(Task(title = "有日期", dueDate = atNoon)))
        assertFalse(CalendarTaskFilter.isUndated(Task(title = "有开始", startAt = atFourteen)))
    }

    @Test
    fun `task with start and end stays on the timeline`() {
        val task = Task(title = "完整时段", startAt = atFourteen, endAt = atSixteen)

        assertFalse(CalendarTaskFilter.shouldShowInWeekAllDay(task, zone))
        assertTrue(CalendarTaskFilter.shouldShowInWeekTimeline(task, zone))
    }

    @Test
    fun `task dated only at midnight is still placed below the date`() {
        val task = Task(title = "只有日期", dueDate = midnight)

        assertTrue(CalendarTaskFilter.shouldShowInWeekAllDay(task, zone))
        assertFalse(CalendarTaskFilter.shouldShowInWeekTimeline(task, zone))
    }

    @Test
    fun `current time marker uses the actual minute rather than midnight`() {
        assertEquals(46f * 9.5f, weekMinuteOffset(9 * 60 + 30, 46f), 0.001f)
        assertTrue(weekMinuteOffset(9 * 60 + 30, 46f) > 0f)
    }
}
