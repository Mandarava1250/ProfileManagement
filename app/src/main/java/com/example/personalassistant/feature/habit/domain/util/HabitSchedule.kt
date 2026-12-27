package com.example.personalassistant.feature.habit.domain.util

import com.example.personalassistant.feature.habit.domain.model.Habit
import com.example.personalassistant.feature.habit.domain.model.HabitTargetType

/** 某天是否应该出现在今日列表 / 日历里。 */
fun Habit.isScheduledOn(dateMillis: Long): Boolean {
    val date = HabitDates.toLocalDate(dateMillis)
    val start = HabitDates.toLocalDate(startDate ?: createdAt)
    if (date.isBefore(start)) return false
    val duration = durationDays
    if (duration != null && duration > 0 && date.isAfter(start.plusDays((duration - 1).toLong()))) {
        return false
    }
    return when (targetType) {
        HabitTargetType.DAILY -> scheduleDays == 0 ||
            (scheduleDays and (1 shl (date.dayOfWeek.value - 1))) != 0
        HabitTargetType.WEEKLY -> true
        HabitTargetType.INTERVAL -> {
            val days = java.time.temporal.ChronoUnit.DAYS.between(start, date)
            days >= 0 && days % intervalDays.coerceAtLeast(1) == 0L
        }
    }
}

fun weekdayMask(vararg days: Int): Int = days.fold(0) { mask, day ->
    mask or (1 shl (day.coerceIn(1, 7) - 1))
}
