package com.example.personalassistant.feature.habit.domain.util

import com.example.personalassistant.feature.habit.domain.model.Habit
import com.example.personalassistant.feature.habit.domain.model.HabitCheckIn
import com.example.personalassistant.feature.habit.domain.model.HabitTargetType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HabitScheduleTest {
    private val monday = LocalDate.of(2026, 12, 21)
    private val mondayMillis = HabitDates.startOfDayMillis(monday)

    @Test
    fun `daily habit honours selected weekdays`() {
        val habit = Habit(
            name = "跑步",
            targetType = HabitTargetType.DAILY,
            scheduleDays = 1,
            startDate = mondayMillis,
        )
        assertTrue(habit.isScheduledOn(mondayMillis))
        assertFalse(habit.isScheduledOn(HabitDates.startOfDayMillis(monday.plusDays(1))))
    }

    @Test
    fun `interval habit repeats from start date`() {
        val habit = Habit(
            name = "整理房间",
            targetType = HabitTargetType.INTERVAL,
            intervalDays = 3,
            startDate = mondayMillis,
        )
        assertTrue(habit.isScheduledOn(mondayMillis))
        assertFalse(habit.isScheduledOn(HabitDates.startOfDayMillis(monday.plusDays(1))))
        assertTrue(habit.isScheduledOn(HabitDates.startOfDayMillis(monday.plusDays(3))))
    }

    @Test
    fun `duration stops habit after configured days`() {
        val habit = Habit(
            name = "早睡",
            startDate = mondayMillis,
            durationDays = 2,
        )
        assertTrue(habit.isScheduledOn(HabitDates.startOfDayMillis(monday.plusDays(1))))
        assertFalse(habit.isScheduledOn(HabitDates.startOfDayMillis(monday.plusDays(2))))
    }

    @Test
    fun `scheduled streak skips rest days`() {
        val habit = Habit(
            id = 1L,
            name = "周一三五运动",
            scheduleDays = 1 or 4,
            startDate = mondayMillis,
            createdAt = mondayMillis,
        )
        val checkIns = listOf(
            HabitCheckIn(habitId = 1L, date = mondayMillis, count = 1),
            HabitCheckIn(
                habitId = 1L,
                date = HabitDates.startOfDayMillis(monday.plusDays(2)),
                count = 1,
            ),
        )
        val today = HabitDates.startOfDayMillis(monday.plusDays(3))
        val stats = buildHabitStats(
            habit = habit,
            checkIns = checkIns,
            allCheckIns = checkIns,
            year = 2026,
            month = 12,
            today = today,
        )
        org.junit.Assert.assertEquals(2, stats.streak)
    }
}
