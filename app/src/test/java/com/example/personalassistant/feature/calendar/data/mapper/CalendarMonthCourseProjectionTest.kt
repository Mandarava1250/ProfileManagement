package com.example.personalassistant.feature.calendar.data.mapper

import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.feature.timetable.data.local.CourseEntity
import com.example.personalassistant.feature.timetable.data.local.CourseWithSessionRow
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionExceptionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Phase 31 第五批：月汇总的课程角标**逐日投影**
 *
 * ## 为什么要测这个
 *
 * 月视图的课程角标以前是「按星期几分桶 + 用**今天所在的周次**摊到整月」。
 * 月初在第 3 周、月末在第 8 周时，整个月用的是同一个周次 ——
 * 于是「同一星期几、不同周次」的两天角标一模一样，跨周月份的角标是错的。
 *
 * 现在改成：对月内每一天单独投影一次，**周次按那天算**（[SemesterDateResolver.weekNumberOf]），
 * 口径与日视图完全一致（同一个 [buildDayCourses]）。
 *
 * 这里守住：
 * - 同一个星期几、跨周的那两天，角标**不同**（第 8 周没课、第 9 周有课）
 * - 学期开始日之前的日期不算课
 * - 停课当天少一节
 * - 改期挪走后原日期少、目标日期多
 * - 没有学期时全是 0
 */
class CalendarMonthCourseProjectionTest {

    /** 学期开始日 = 第 1 周的第 1 天 */
    private val semesterStart: LocalDate = LocalDate.of(2026, 9, 7)

    /** 第 9 周的第 1 天（学期开始日 + 8 周） */
    private val week9Start: LocalDate = semesterStart.plusDays(56)

    /** 上一个同星期几（第 8 周）—— 与 [week9Start] 星期几相同、周次不同 */
    private val sameDowLastWeek: LocalDate = week9Start.minusDays(7)

    /** 这门课上课的星期几（跟着 [week9Start] 走，测试不依赖具体日历） */
    private val courseDayOfWeek: Int = week9Start.dayOfWeek.value

    @Test
    fun `同一个星期几跨周的那两天角标不同`() {
        // 课只在第 9~16 周开
        val course = courseEntity(weeks = "9-16")
        val rows = listOf(row(course, sessionId = 1L, dayOfWeek = courseDayOfWeek))

        val counts = countCoursesPerDay(
            joinedRows = rows,
            mirroredCourses = emptyList(),
            exceptions = emptyList(),
            semesterStartDate = semesterStart,
            dates = listOf(millis(sameDowLastWeek), millis(week9Start)),
        )

        assertEquals(
            "第 8 周不开课（weeks=9-16）—— 旧逻辑会拿『今天所在周次』摊成 1，这是回归点",
            0,
            counts.getValue(millis(sameDowLastWeek)),
        )
        assertEquals("第 9 周开课", 1, counts.getValue(millis(week9Start)))
    }

    @Test
    fun `学期开始日之前的日期不算课`() {
        val course = courseEntity(weeks = null)
        val rows = listOf(row(course, sessionId = 1L, dayOfWeek = courseDayOfWeek))

        val beforeSemester = semesterStart.minusDays(7)
        val counts = countCoursesPerDay(
            joinedRows = rows,
            mirroredCourses = emptyList(),
            exceptions = emptyList(),
            semesterStartDate = semesterStart,
            dates = listOf(millis(beforeSemester)),
        )

        assertEquals("学期还没开始，那天没课", 0, counts.getValue(millis(beforeSemester)))
    }

    @Test
    fun `停课当天少一节`() {
        val course = courseEntity(weeks = null)
        val rows = listOf(row(course, sessionId = 1L, dayOfWeek = courseDayOfWeek))

        val counts = countCoursesPerDay(
            joinedRows = rows,
            mirroredCourses = emptyList(),
            exceptions = listOf(
                CourseSessionException(
                    courseId = course.id,
                    date = millis(week9Start),
                    type = CourseSessionExceptionType.SUSPENDED,
                )
            ),
            semesterStartDate = semesterStart,
            dates = listOf(millis(week9Start)),
        )

        assertEquals("停课那天这门课不出现", 0, counts.getValue(millis(week9Start)))
    }

    @Test
    fun `改期挪走后原日期少目标日期多`() {
        val course = courseEntity(weeks = null)
        val rows = listOf(row(course, sessionId = 1L, dayOfWeek = courseDayOfWeek))
        val movedTo = week9Start.plusDays(7)

        val counts = countCoursesPerDay(
            joinedRows = rows,
            mirroredCourses = emptyList(),
            exceptions = listOf(
                CourseSessionException(
                    courseId = course.id,
                    date = millis(week9Start),
                    type = CourseSessionExceptionType.MOVED,
                    movedToDate = millis(movedTo),
                    movedStartTime = 8 * 60,
                    movedEndTime = 8 * 60 + 45,
                )
            ),
            semesterStartDate = semesterStart,
            dates = listOf(millis(week9Start), millis(movedTo)),
        )

        assertEquals("原日期被挪走了，不再有课", 0, counts.getValue(millis(week9Start)))
        assertEquals("挪到的那天多一节", 1, counts.getValue(millis(movedTo)))
    }

    @Test
    fun `没有学期时全是零`() {
        val course = courseEntity(weeks = null)
        val rows = listOf(row(course, sessionId = 1L, dayOfWeek = courseDayOfWeek))

        val counts = countCoursesPerDay(
            joinedRows = rows,
            mirroredCourses = emptyList(),
            exceptions = emptyList(),
            semesterStartDate = null,
            dates = listOf(millis(week9Start)),
        )

        assertEquals("没有当前学期 → 没有课可算", 0, counts.getValue(millis(week9Start)))
    }

    @Test
    fun `整月规模的投影开销可接受`() {
        // 20 门课 × 31 天 —— 真实用户量级
        val courses = (1L..20L).map { id ->
            courseEntity(id = id, weeks = "1-16")
        }
        val rows = courses.flatMap { c ->
            (1..2).map { idx ->
                row(c, sessionId = c.id * 10 + idx, dayOfWeek = courseDayOfWeek)
            }
        }
        // 第 9~12 周（都在 weeks=1-16 内）+ 学期前（第 0 周）+ 第 17 周（超出 weeks）
        val beforeSemester = semesterStart.minusDays(7)
        val afterWeeks = week9Start.plusDays(56)
        val dates = listOf(beforeSemester, afterWeeks) +
            (0 until 29).map { week9Start.plusDays(it.toLong()) }

        val started = System.nanoTime()
        val counts = countCoursesPerDay(
            joinedRows = rows,
            mirroredCourses = emptyList(),
            exceptions = emptyList(),
            semesterStartDate = semesterStart,
            dates = dates.map { millis(it) },
        )
        val elapsedMs = (System.nanoTime() - started) / 1_000_000

        assertEquals("每一天都要有结果", 31, counts.size)
        assertEquals("第 9 周有课（20 门都在 weeks=1-16 内）", 20, counts.getValue(millis(week9Start)))
        assertEquals("学期开始前没课", 0, counts.getValue(millis(beforeSemester)))
        assertEquals("第 17 周超出 weeks=1-16，没课", 0, counts.getValue(millis(afterWeeks)))
        // 宽松上限：只抓「数量级退化」，不做微基准断言（CI 机器抖动不该让测试变红）
        assertTrue("31 天 × 20 门课应在 2 秒内完成，实际 ${elapsedMs}ms", elapsedMs < 2000)
    }

    // ===== 测试数据 =====

    private fun millis(date: LocalDate): Long = SemesterDateResolver.toStartOfDayMillis(date)

    private fun courseEntity(
        id: Long = 1L,
        weeks: String? = null,
    ): CourseEntity = CourseEntity(
        id = id,
        name = "高等数学 A",
        teacher = "李老师",
        location = "教三 201",
        dayOfWeek = courseDayOfWeek,
        startTime = 8 * 60,
        endTime = 8 * 60 + 45,
        color = 0xFF3F7DE0.toInt(),
        semester = "2026-2027-1",
        weeks = weeks,
    )

    private fun row(
        course: CourseEntity,
        sessionId: Long,
        dayOfWeek: Int,
    ): CourseWithSessionRow = CourseWithSessionRow(
        course = course,
        sessionId = sessionId,
        sessionDayOfWeek = dayOfWeek,
        sessionStartTime = 8 * 60,
        sessionEndTime = 8 * 60 + 45,
        sessionSortOrder = 0,
        sessionTeacher = course.teacher,
        sessionLocation = course.location,
        // Phase 29：课时自己的周次（null = 沿用课程级）
        sessionWeeks = null,
    )
}
