package com.example.personalassistant.feature.task.presentation.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskEditUiStateReminderTest {
    @Test
    fun `reminder label covers end anchor persistent and custom offset`() {
        assertEquals(
            "结束时 · 持续",
            TaskEditUiState(reminderOffsetMinutes = 0, reminderAtEnd = true, persistentReminder = true).reminderLabel,
        )
        assertEquals(
            "提前1天 2小时 5分钟",
            TaskEditUiState(reminderOffsetMinutes = 24 * 60 + 125).reminderLabel,
        )
        assertEquals("未设置", TaskEditUiState().reminderLabel)
    }

    @Test
    fun `date time label is unset without due date`() {
        assertEquals("未设置", TaskEditUiState(startAt = 100L, endAt = 200L).dateTimeLabel)
        val today = java.time.LocalDate.now()
        val dateText = "${today.monthValue}/${today.dayOfMonth}"
        val label = TaskEditUiState(
            dueDate = today
                .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
            startAt = today.atTime(9, 0)
                .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
            endAt = today.atTime(10, 0)
                .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
        ).dateTimeLabel
        assertTrue(label.startsWith("今天"))
        assertTrue(label.contains("$dateText 09:00–$dateText 10:00"))
    }
}
