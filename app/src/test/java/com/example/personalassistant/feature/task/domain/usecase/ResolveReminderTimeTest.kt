package com.example.personalassistant.feature.task.domain.usecase

import com.example.personalassistant.feature.task.domain.model.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResolveReminderTimeTest {
    @Test
    fun `relative reminder subtracts minutes from start then due`() {
        val base = 1_700_000_000_000L
        assertEquals(base - 1_800_000L, Task(title = "t", startAt = base, reminderOffsetMinutes = 30).resolveReminderTime())
        assertEquals(base - 1_800_000L, Task(title = "t", dueDate = base, reminderOffsetMinutes = 30).resolveReminderTime())
        assertNull(Task(title = "t", reminderOffsetMinutes = 30).resolveReminderTime())
    }

    @Test
    fun `end anchored reminder uses endAt then startAt then due`() {
        val start = 1_700_000_000_000L
        val end = start + 3_600_000L
        assertEquals(
            end,
            Task(title = "t", startAt = start, endAt = end, reminderOffsetMinutes = 0, reminderAtEnd = true)
                .resolveReminderTime(),
        )
        assertEquals(
            end - 900_000L,
            Task(title = "t", startAt = start, endAt = end, reminderOffsetMinutes = 15, reminderAtEnd = true)
                .resolveReminderTime(),
        )
        assertEquals(
            start + 3_600_000L,
            Task(title = "t", dueDate = start + 3_600_000L, reminderOffsetMinutes = 0, reminderAtEnd = true)
                .resolveReminderTime(),
        )
    }
}
