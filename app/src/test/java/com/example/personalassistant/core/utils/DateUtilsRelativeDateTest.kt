package com.example.personalassistant.core.utils

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class DateUtilsRelativeDateTest {

    private val today = LocalDate.of(2026, 12, 27)

    @Test
    fun adjacentDatesUseRelativeLabels() {
        assertEquals("昨天", DateUtils.formatRelativeDate(today.minusDays(1), today))
        assertEquals("今天", DateUtils.formatRelativeDate(today, today))
        assertEquals("明天", DateUtils.formatRelativeDate(today.plusDays(1), today))
    }

    @Test
    fun sameYearUsesMonthAndDay() {
        assertEquals("12/24", DateUtils.formatRelativeDate(today.minusDays(3), today))
    }

    @Test
    fun differentYearIncludesYear() {
        assertEquals("2025/12/27", DateUtils.formatRelativeDate(today.minusYears(1), today))
    }
}
