package com.example.personalassistant.feature.habit.domain.usecase

import com.example.personalassistant.feature.calendar.data.repository.FakeHabitRepository
import com.example.personalassistant.feature.habit.domain.model.Habit
import com.example.personalassistant.feature.habit.domain.model.HabitCheckIn
import com.example.personalassistant.feature.habit.domain.util.HabitDates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Phase 30：最长连续纪录必须**随数据变化刷新**。
 *
 * 它跟现有的「当前连续」走同一套响应式机制 —— 打卡记录一变，
 * 观察流就重新 emit，纪录跟着长。做成一次性快照的话，
 * 用户当天打卡后看到的还是旧数字。
 */
class ObserveHabitStatsUseCaseTest {

    private val habit = Habit(id = 1L, name = "喝水", targetCount = 1)

    /** 今天的 00:00 */
    private val today: Long = HabitDates.todayStartMillis()

    private val todayDate = HabitDates.toLocalDate(today)

    /** 今天往前推 [offset] 天 */
    private fun day(offset: Long): Long =
        HabitDates.startOfDayMillis(todayDate.minusDays(offset))

    @Test
    fun `最长连续纪录 - 打卡后随记录刷新`() = runTest {
        val repository = FakeHabitRepository()
        repository.seedHabits(listOf(habit))
        repository.seedCheckIns(
            listOf(
                HabitCheckIn(habitId = habit.id, date = day(2), count = 1),
                HabitCheckIn(habitId = habit.id, date = day(1), count = 1),
            ),
        )
        val useCase = ObserveHabitStatsUseCase(repository, Dispatchers.Unconfined)

        val before = useCase(habit.id, todayDate.year, todayDate.monthValue).first()
        assertEquals(2, before?.longestStreak)

        // 今天再打一次卡 → 纪录跟着长到 3
        repository.checkIn(habit.id, day(0), 1)
        val after = useCase(habit.id, todayDate.year, todayDate.monthValue).first()
        assertEquals(3, after?.longestStreak)
    }

    @Test
    fun `最长连续纪录 - 撤销打卡后随记录回落`() = runTest {
        val repository = FakeHabitRepository()
        repository.seedHabits(listOf(habit))
        repository.seedCheckIns(
            listOf(
                HabitCheckIn(habitId = habit.id, date = day(2), count = 1),
                HabitCheckIn(habitId = habit.id, date = day(1), count = 1),
                HabitCheckIn(habitId = habit.id, date = day(0), count = 1),
            ),
        )
        val useCase = ObserveHabitStatsUseCase(repository, Dispatchers.Unconfined)

        val before = useCase(habit.id, todayDate.year, todayDate.monthValue).first()
        assertEquals(3, before?.longestStreak)

        // 撤销今天的打卡 → 今天断开，纪录回落到 2
        repository.checkIn(habit.id, day(0), -1)
        val after = useCase(habit.id, todayDate.year, todayDate.monthValue).first()
        assertEquals(2, after?.longestStreak)
    }
}
