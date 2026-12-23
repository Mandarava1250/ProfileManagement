package com.example.personalassistant.feature.task.data.mapper

import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskReminderRule
import org.junit.Assert.assertEquals
import org.junit.Test

class TaskReminderMapperTest {
    @Test
    fun `multiple reminder rules survive entity round trip`() {
        val task = Task(
            id = 3L,
            title = "多提醒",
            reminderRules = listOf(
                TaskReminderRule(id = "a", offsetMinutes = 30),
                TaskReminderRule(id = "b", timeMillis = 123456L),
            ),
        )

        val restored = task.toEntity().toDomain()

        assertEquals(task.reminderRules, restored.reminderRules)
    }
}
