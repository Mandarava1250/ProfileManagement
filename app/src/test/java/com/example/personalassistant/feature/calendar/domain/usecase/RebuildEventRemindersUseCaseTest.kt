package com.example.personalassistant.feature.calendar.domain.usecase

import com.example.personalassistant.core.holiday.usecase.IsHolidayUseCase
import com.example.personalassistant.feature.calendar.data.repository.FakeCalendarRepository
import com.example.personalassistant.feature.calendar.domain.model.Event
import com.example.personalassistant.feature.task.domain.reminder.ReminderInfo
import com.example.personalassistant.feature.task.domain.reminder.ReminderScheduler
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Phase 31：重建全部日历事件提醒。
 *
 * 这个 UseCase 存在的理由：AlarmManager 的闹钟重启后被系统清空，
 * 而**事件提醒**从来没有被重建过 —— 用户设的「开会前 15 分钟提醒」
 * 重启手机后就永远不响了，且不打开 App 就排不回来。
 */
class RebuildEventRemindersUseCaseTest {

    /** 记录排了哪些闹钟 */
    private class RecordingScheduler : ReminderScheduler {
        val scheduled = mutableListOf<ReminderInfo>()

        override suspend fun schedule(info: ReminderInfo) {
            scheduled += info
        }

        override suspend fun cancel(eventId: Long) = Unit

        override suspend fun cancelAll() = Unit
    }

    private val now = 1_700_000_000_000L

    private fun event(
        id: Long,
        startTime: Long?,
        reminder: Int?,
    ) = Event(
        id = id,
        title = "事件 $id",
        date = startTime ?: now,
        startTime = startTime,
        endTime = startTime?.plus(60 * 60_000L),
        reminder = reminder,
    )

    @Test
    fun `未来的提醒会被重建`() = runTest {
        val repo = FakeCalendarRepository()
        val scheduler = RecordingScheduler()
        // 开始时间在将来，提前 15 分钟 → 触发时刻也在将来
        repo.addEvent(event(1L, startTime = now + 30 * 60_000L, reminder = 15))

        val useCase = RebuildEventRemindersUseCase(repo, fakeScheduleUseCase(scheduler))
        val count = useCase(now)

        assertEquals(1, count)
        assertEquals(1, scheduler.scheduled.size)
        assertEquals(1L, scheduler.scheduled.first().taskId)
    }

    @Test
    fun `触发时刻已经过去的会被跳过`() = runTest {
        val repo = FakeCalendarRepository()
        val scheduler = RecordingScheduler()
        // 事件开始时间在将来，但提前 60 分钟 → 触发时刻落在过去
        repo.addEvent(event(1L, startTime = now + 10 * 60_000L, reminder = 60))

        val useCase = RebuildEventRemindersUseCase(repo, fakeScheduleUseCase(scheduler))
        val count = useCase(now)

        assertEquals("过期提醒不该重排", 0, count)
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `事件开始时间已过 触发时刻也已过 会被跳过`() = runTest {
        val repo = FakeCalendarRepository()
        val scheduler = RecordingScheduler()
        repo.addEvent(event(1L, startTime = now - 60_000L, reminder = 15))

        val useCase = RebuildEventRemindersUseCase(repo, fakeScheduleUseCase(scheduler))
        assertEquals(0, useCase(now))
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `没有提醒的事件不会被重建`() = runTest {
        val repo = FakeCalendarRepository()
        val scheduler = RecordingScheduler()
        repo.addEvent(event(1L, startTime = now + 30 * 60_000L, reminder = null))

        val useCase = RebuildEventRemindersUseCase(repo, fakeScheduleUseCase(scheduler))
        assertEquals(0, useCase(now))
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `全天事件不会被重建`() = runTest {
        val repo = FakeCalendarRepository()
        val scheduler = RecordingScheduler()
        repo.addEvent(event(1L, startTime = null, reminder = 15))

        val useCase = RebuildEventRemindersUseCase(repo, fakeScheduleUseCase(scheduler))
        assertEquals(0, useCase(now))
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `多条提醒全部重建`() = runTest {
        val repo = FakeCalendarRepository()
        val scheduler = RecordingScheduler()
        repo.addEvent(event(1L, startTime = now + 30 * 60_000L, reminder = 15))
        repo.addEvent(event(2L, startTime = now + 60 * 60_000L, reminder = 10))
        repo.addEvent(event(3L, startTime = now + 90 * 60_000L, reminder = 5))

        val useCase = RebuildEventRemindersUseCase(repo, fakeScheduleUseCase(scheduler))
        val count = useCase(now)

        assertEquals(3, count)
        assertEquals(listOf(1L, 2L, 3L), scheduler.scheduled.map { it.taskId })
    }

    @Test
    fun `触发时刻等于开始时刻减提前分钟数`() = runTest {
        val repo = FakeCalendarRepository()
        val scheduler = RecordingScheduler()
        val startTime = now + 30 * 60_000L
        repo.addEvent(event(1L, startTime = startTime, reminder = 15))

        val useCase = RebuildEventRemindersUseCase(repo, fakeScheduleUseCase(scheduler))
        useCase(now)

        assertEquals(
            startTime - 15L * 60_000L,
            scheduler.scheduled.first().triggerAt.toEpochMilli(),
        )
    }

    @Test
    fun `空列表时什么都不做`() = runTest {
        val repo = FakeCalendarRepository()
        val scheduler = RecordingScheduler()

        val useCase = RebuildEventRemindersUseCase(repo, fakeScheduleUseCase(scheduler))
        assertEquals(0, useCase(now))
        assertTrue(scheduler.scheduled.isEmpty())
    }

    /**
     * 造一个 [ScheduleEventReminderUseCase] 的替身：绕过节假日判定，直接转发到 scheduler。
     *
     * 覆写 `invoke` 而不是走父类实现 —— 父类里有 `android.util.Log`，
     * 在 JVM 单元测试里会炸（未 mock 的 Android API）。
     */
    private fun fakeScheduleUseCase(scheduler: ReminderScheduler): ScheduleEventReminderUseCase =
        object : ScheduleEventReminderUseCase(
            scheduler = scheduler,
            isHolidayUseCase = IsHolidayUseCase { false },
        ) {
            override suspend fun invoke(event: Event) {
                val startTime = event.startTime ?: return
                val reminderMinutes = event.reminder ?: return
                scheduler.schedule(
                    ReminderInfo(
                        taskId = event.id,
                        title = event.title,
                        body = event.note.orEmpty(),
                        triggerAt = Instant.ofEpochMilli(startTime - reminderMinutes * 60_000L),
                    ),
                )
            }
        }
}
