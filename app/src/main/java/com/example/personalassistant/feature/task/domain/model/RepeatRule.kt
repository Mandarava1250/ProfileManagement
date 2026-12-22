package com.example.personalassistant.feature.task.domain.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 任务重复规则。间隔、星期、结束日期和剩余次数都在同一个值对象里，方便在编辑页比较。 */
data class RepeatRule(
    val frequency: RepeatType,
    val interval: Int = 1,
    val days: Set<DayOfWeek> = emptySet(),
    val endDate: LocalDate? = null,
    /** 包含首次任务在内的总次数；null 表示不限次数。 */
    val count: Int? = null,
) {
    init {
        require(interval in 1..999) { "重复间隔必须在 1 到 999 之间" }
        require(count == null || count > 0) { "重复次数必须大于 0" }
    }

    fun nextOccurrence(current: LocalDate, anchor: LocalDate = current): LocalDate? {
        if (frequency == RepeatType.NONE) return null
        val next = when (frequency) {
            RepeatType.NONE -> null
            RepeatType.DAILY -> current.plusDays(interval.toLong())
            RepeatType.WEEKLY -> nextWeekly(current, anchor)
            RepeatType.MONTHLY -> nextMonthly(current, anchor)
            RepeatType.YEARLY -> nextYearly(current, anchor)
        } ?: return null
        return next.takeIf { endDate == null || !it.isAfter(endDate) }
    }

    private fun nextWeekly(current: LocalDate, anchor: LocalDate): LocalDate {
        val selected = days.ifEmpty { setOf(anchor.dayOfWeek) }
        val anchorMonday = anchor.minusDays((anchor.dayOfWeek.value - 1).toLong())
        val currentMonday = current.minusDays((current.dayOfWeek.value - 1).toLong())
        var week = Math.max(0L, ChronoUnit.WEEKS.between(anchorMonday, currentMonday))
        while (true) {
            val weekStart = anchorMonday.plusWeeks(week)
            if (week % interval == 0L) {
                for (day in DayOfWeek.entries) {
                    if (day !in selected) continue
                    val candidate = weekStart.plusDays((day.value - 1).toLong())
                    if (candidate.isAfter(current) && !candidate.isBefore(anchor)) return candidate
                }
            }
            week++
        }
    }

    private fun nextMonthly(current: LocalDate, anchor: LocalDate): LocalDate {
        val anchorMonth = anchor.year * 12L + anchor.monthValue - 1
        val currentMonth = current.year * 12L + current.monthValue - 1
        var step = Math.max(0L, (currentMonth - anchorMonth) / interval)
        while (true) {
            val monthIndex = anchorMonth + step * interval
            val first = LocalDate.of(Math.floorDiv(monthIndex, 12L).toInt(), Math.floorMod(monthIndex, 12L).toInt() + 1, 1)
            val day = if (anchor.dayOfMonth == anchor.lengthOfMonth()) first.lengthOfMonth()
            else minOf(anchor.dayOfMonth, first.lengthOfMonth())
            val candidate = first.withDayOfMonth(day)
            if (candidate.isAfter(current) && !candidate.isBefore(anchor)) return candidate
            step++
        }
    }

    private fun nextYearly(current: LocalDate, anchor: LocalDate): LocalDate {
        var step = Math.max(0L, (current.year - anchor.year).toLong() / interval)
        while (true) {
            val year = anchor.year + step * interval
            val first = LocalDate.of(year.toInt(), anchor.monthValue, 1)
            val day = if (anchor.monthValue == 2 && anchor.dayOfMonth == 29) first.lengthOfMonth()
            else minOf(anchor.dayOfMonth, first.lengthOfMonth())
            val candidate = first.withDayOfMonth(day)
            if (candidate.isAfter(current) && !candidate.isBefore(anchor)) return candidate
            step++
        }
    }

    companion object {
        val None = RepeatRule(RepeatType.NONE)
        val Daily = RepeatRule(RepeatType.DAILY)
        val Weekly = RepeatRule(RepeatType.WEEKLY)
        val Monthly = RepeatRule(RepeatType.MONTHLY)
        val Yearly = RepeatRule(RepeatType.YEARLY)

        @Suppress("FunctionName")
        fun CustomWeekdays(days: Set<DayOfWeek>): RepeatRule =
            RepeatRule(RepeatType.WEEKLY, days = days.ifEmpty { setOf(DayOfWeek.MONDAY) })

        val WEEKDAYS: Set<DayOfWeek> = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
        val WEEKEND: Set<DayOfWeek> = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

        fun fromRepeatType(
            type: RepeatType,
            customDays: Set<DayOfWeek>? = null,
            interval: Int = 1,
            endDate: LocalDate? = null,
            count: Int? = null,
        ): RepeatRule = RepeatRule(
            frequency = type,
            interval = interval.coerceIn(1, 999),
            days = if (type == RepeatType.WEEKLY) customDays.orEmpty() else emptySet(),
            endDate = endDate,
            count = count,
        )

        fun toRepeatType(rule: RepeatRule): Pair<RepeatType, Set<DayOfWeek>?> =
            rule.frequency to rule.days.takeIf { it.isNotEmpty() }

        fun parseDaysString(value: String?): Set<DayOfWeek>? = value
            ?.split(',')
            ?.mapNotNull { runCatching { DayOfWeek.valueOf(it.trim()) }.getOrNull() }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }

        fun formatDaysString(days: Set<DayOfWeek>?): String? = days
            ?.takeIf { it.isNotEmpty() }
            ?.sortedBy { it.value }
            ?.joinToString(",") { it.name }
    }
}
