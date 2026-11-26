package com.example.personalassistant.feature.timetable.domain.util

import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionExceptionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Phase 31 2.5：改期课次按**原周**的周次规则判定
 *
 * ## 为什么这条规则重要
 *
 * 挪来的那一节，它本来就是「**原定日期那周**」的一节课 ——
 * 例外本身就是对那一周的偏离。
 *
 * 所以拿**目标日期**所在周去判它是不对的：
 * 「1-8 周的课，周一那节挪到第 9 周的周三」→ 目标在第 9 周，
 * 而课程只上 1-8 周 → 按第 9 周判 → 这节课会**凭空消失**（日历上凭空少一节课）。
 * 按**原周**（第 1 周）判 → 它照常出现在新日期上 ✓
 *
 * ## 基准周
 *
 * 学期开始日 = 2026-11-02（周一）
 * - 第 1 周 = 11/02(周一) ~ 11/08(周日)
 * - 第 2 周 = 11/09(周一) ~ 11/15(周日)
 * - 第 9 周 = 12/28(周一) ~ 01/03(周日)
 */
class CourseDaySessionsTest {

    private val semesterStart: LocalDate = LocalDate.of(2026, 11, 2)
    private val week1Monday: LocalDate = LocalDate.of(2026, 11, 2)
    private val week1Wednesday: LocalDate = LocalDate.of(2026, 11, 4)
    private val week2Monday: LocalDate = LocalDate.of(2026, 11, 9)
    private val week9Wednesday: LocalDate = LocalDate.of(2026, 12, 30)

    /** 一门课：周一 8:00-9:00（只在 1-8 周上） */
    private val course = Course(
        id = 1L,
        name = "高等数学",
        dayOfWeek = 1,
        startTime = 480,
        endTime = 540,
        color = 0,
        weeks = "1-8",
        sessions = listOf(
            CourseSession(
                id = 11L,
                courseId = 1L,
                dayOfWeek = 1,
                startTime = 480,
                endTime = 540,
                sortOrder = 0,
            ),
        ),
    )

    private fun moved(from: LocalDate, to: LocalDate) = CourseSessionException(
        courseId = 1L,
        date = SemesterDateResolver.toStartOfDayMillis(from),
        type = CourseSessionExceptionType.MOVED,
        movedToDate = SemesterDateResolver.toStartOfDayMillis(to),
        movedStartTime = 900,
        movedEndTime = 960,
    )

    @Test
    fun `改期到后面的周 按原周判定 → 挪来那节仍然出现`() {
        // 第 1 周的周一那节挪到第 9 周的周三
        val resolved = CourseDaySessions.resolve(
            course = course,
            date = week9Wednesday,
            weekNumber = 9,
            exceptions = listOf(moved(week1Monday, week9Wednesday)),
            semesterStartDate = semesterStart,
        )

        assertEquals("按原周（第 1 周）判定 → 这节课要出现", 1, resolved.size)
        assertTrue(resolved.first().movedIn)
        assertEquals(900, resolved.first().startTime)
    }

    @Test
    fun `没有学期开始日时 退回按目标周判定`() {
        // 换算不了原周 → 用目标日期所在周（第 9 周）判 → 课程只上 1-8 周 → 不出现
        val resolved = CourseDaySessions.resolve(
            course = course,
            date = week9Wednesday,
            weekNumber = 9,
            exceptions = listOf(moved(week1Monday, week9Wednesday)),
            semesterStartDate = null,
        )

        assertTrue("换算不了原周 → 与改造前一致（按目标周判）", resolved.isEmpty())
    }

    @Test
    fun `同周改期 不受影响`() {
        val resolved = CourseDaySessions.resolve(
            course = course,
            date = week1Wednesday,
            weekNumber = 1,
            exceptions = listOf(moved(week1Monday, week1Wednesday)),
            semesterStartDate = semesterStart,
        )

        assertEquals(1, resolved.size)
        assertTrue(resolved.first().movedIn)
    }

    @Test
    fun `原日期那一周 不再出现被挪走的那节`() {
        val resolved = CourseDaySessions.resolve(
            course = course,
            date = week1Monday,
            weekNumber = 1,
            exceptions = listOf(moved(week1Monday, week9Wednesday)),
            semesterStartDate = semesterStart,
        )

        assertTrue("原日期被挪走了 → 那天不上课", resolved.isEmpty())
    }

    @Test
    fun `常规课次仍按目标周的周次规则判定`() {
        // 课程只上 1-8 周 → 第 2 周（weekNumber = 2）本来就该有课
        val resolved = CourseDaySessions.resolve(
            course = course,
            date = week2Monday,
            weekNumber = 2,
            exceptions = emptyList(),
            semesterStartDate = semesterStart,
        )

        assertEquals(1, resolved.size)
        assertEquals(480, resolved.first().startTime)
    }
}
