package com.example.personalassistant.feature.task.domain.usecase

import com.example.personalassistant.core.holiday.usecase.IsHolidayUseCase
import com.example.personalassistant.feature.task.domain.model.Task
import com.example.personalassistant.feature.task.domain.model.TaskReminderRule
import com.example.personalassistant.feature.task.domain.reminder.REMINDER_REPEAT_INTERVAL_MILLIS
import com.example.personalassistant.feature.task.domain.reminder.ReminderInfo
import com.example.personalassistant.feature.task.domain.reminder.ReminderScheduler
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ScheduleReminderUseCaseTest {
    @Test
    fun `persistent past reminder schedules next cycle and forwards flag`() = runTest {
        val scheduled = mutableListOf<ReminderInfo>()
        val scheduler = object : ReminderScheduler {
            override suspend fun schedule(info: ReminderInfo) { scheduled += info }
            override suspend fun cancel(taskId: Long) = Unit
            override suspend fun cancelAll() = Unit
        }
        val useCase = ScheduleReminderUseCase(
            scheduler = scheduler,
            isHolidayUseCase = object : IsHolidayUseCase {
                override suspend fun invoke(date: LocalDate): Boolean = false
            },
        )
        val before = System.currentTimeMillis()
        useCase(
            Task(
                id = 7L,
                title = "持续任务",
                startAt = before - 60_000L,
                reminderOffsetMinutes = 0,
                persistentReminder = true,
                reminderAtEnd = true,
            ),
        )
        val info = scheduled.single()
        assertTrue(info.persistent)
        assertTrue(info.triggerAt.toEpochMilli() >= before + REMINDER_REPEAT_INTERVAL_MILLIS)
        assertEquals(7L, info.taskId)
    }

    @Test
    fun `multiple relative and fixed reminders use separate slots and only last is persistent`() = runTest {
        val scheduled = mutableListOf<ReminderInfo>()
        val scheduler = object : ReminderScheduler {
            override suspend fun schedule(info: ReminderInfo) { scheduled += info }
            override suspend fun cancel(taskId: Long) = Unit
            override suspend fun cancelAll() = Unit
        }
        val useCase = ScheduleReminderUseCase(
            scheduler = scheduler,
            isHolidayUseCase = object : IsHolidayUseCase {
                override suspend fun invoke(date: LocalDate): Boolean = false
            },
        )
        val base = System.currentTimeMillis() + 10_000_000L
        useCase(
            Task(
                id = 9L,
                title = "多提醒",
                startAt = base,
                persistentReminder = true,
                reminderRules = listOf(
                    TaskReminderRule(id = "early", offsetMinutes = 30),
                    TaskReminderRule(id = "fixed", timeMillis = base + 60_000L),
                ),
            ),
        )

        assertEquals(listOf(0, 1), scheduled.map { it.slotIndex })
        assertEquals(listOf(false, true), scheduled.map { it.persistent })
        assertEquals(base + 60_000L, scheduled.last().triggerAt.toEpochMilli())
    }
}
