package com.example.personalassistant.feature.task.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class ChecklistMoveDateTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun moveToAnotherDay_keepsOriginalTime() {
        val original = LocalDate.of(2026, 12, 28)
            .atTime(9, 35, 12, 345_000_000)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

        val moved = moveDueDateTo(original, LocalDate.of(2026, 12, 30), zone)
        val local = java.time.Instant.ofEpochMilli(moved).atZone(zone).toLocalDateTime()

        assertEquals(LocalDate.of(2026, 12, 30), local.toLocalDate())
        assertEquals(LocalTime.of(9, 35, 12, 345_000_000), local.toLocalTime())
    }

    @Test
    fun moveWithoutDueDate_usesEndOfTargetDay() {
        val moved = moveDueDateTo(null, LocalDate.of(2026, 12, 30), zone)
        val local = java.time.Instant.ofEpochMilli(moved).atZone(zone).toLocalDateTime()

        assertEquals(LocalDate.of(2026, 12, 30), local.toLocalDate())
        assertEquals(LocalTime.of(23, 59, 59, 999_000_000), local.toLocalTime())
    }

    @Test
    fun dueDateIsOn_comparesLocalDateOnly() {
        val due = LocalDate.of(2026, 12, 30)
            .atTime(8, 0)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

        assertTrue(dueDateIsOn(due, LocalDate.of(2026, 12, 30), zone))
        assertFalse(dueDateIsOn(due, LocalDate.of(2026, 12, 31), zone))
        assertFalse(dueDateIsOn(null, LocalDate.of(2026, 12, 30), zone))
    }
}
