package com.example.personalassistant.feature.timetable.domain.util

import com.example.personalassistant.core.academic.SemesterDateResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Phase 31 3.1：课时例外的**日期归一化**
 *
 * ## 这个测试在防什么
 *
 * [com.example.personalassistant.feature.timetable.domain.util.CourseSessionExceptionApplier]
 * 判断「这天被停课了吗」用的是**毫秒全等**：
 *
 * ```
 * val dayMillis = SemesterDateResolver.toStartOfDayMillis(date)
 * val suspendedHere = mine.any { it.date == dayMillis }
 * ```
 *
 * 所以写进去的 `date` 必须是「本地当天 00:00」。
 * 差一毫秒 → 例外写进去了、课表毫无变化、**不报错不崩溃** —— 用户完全无从察觉。
 *
 * 这类静默 bug 只能靠测试钉死。
 */
class CourseSessionExceptionDatesTest {

    private val zone: ZoneId = ZoneId.systemDefault()
    private val day: LocalDate = LocalDate.of(2026, 11, 4)

    /** 某天的某个时刻的毫秒时间戳（**带时刻** —— 正是要防的那种输入） */
    private fun millisAt(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `带时刻的毫秒归一化到本地零点`() {
        val startOfDay = SemesterDateResolver.toStartOfDayMillis(day)

        assertEquals(startOfDay, toLocalStartOfDayMillis(millisAt(day, 15, 30)))
    }

    @Test
    fun `同一天不同时刻归一化后相等`() {
        assertEquals(
            toLocalStartOfDayMillis(millisAt(day, 0, 0)),
            toLocalStartOfDayMillis(millisAt(day, 23, 59)),
        )
        assertEquals(
            toLocalStartOfDayMillis(millisAt(day, 8, 0)),
            toLocalStartOfDayMillis(millisAt(day, 20, 45)),
        )
    }

    @Test
    fun `不同天归一化后不相等`() {
        assertNotEquals(
            toLocalStartOfDayMillis(millisAt(day, 12, 0)),
            toLocalStartOfDayMillis(millisAt(day.plusDays(1), 12, 0)),
        )
    }

    @Test
    fun `已经是零点时归一化是幂等的`() {
        // 幂等很重要：VM 先归一化一次、用例层再归一化一次 —— 不能越归越偏。
        val startOfDay = SemesterDateResolver.toStartOfDayMillis(day)

        assertEquals(startOfDay, toLocalStartOfDayMillis(startOfDay))
        assertEquals(startOfDay, toLocalStartOfDayMillis(toLocalStartOfDayMillis(startOfDay)))
    }

    @Test
    fun `LocalDate 重载与毫秒重载结果一致`() {
        assertEquals(
            toLocalStartOfDayMillis(day),
            toLocalStartOfDayMillis(millisAt(day, 8, 45)),
        )
    }

    @Test
    fun `归一化后与真源的口径一致`() {
        // 归一化必须**复用** SemesterDateResolver，不能自己另算一套。
        assertEquals(
            SemesterDateResolver.toStartOfDayMillis(day),
            toLocalStartOfDayMillis(day),
        )
    }
}
