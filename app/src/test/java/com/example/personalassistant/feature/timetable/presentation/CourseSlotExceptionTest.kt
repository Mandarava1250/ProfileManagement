package com.example.personalassistant.feature.timetable.presentation

import com.example.personalassistant.core.academic.SemesterDateResolver
import com.example.personalassistant.feature.timetable.domain.model.Course
import com.example.personalassistant.feature.timetable.domain.model.CourseSession
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionException
import com.example.personalassistant.feature.timetable.domain.model.CourseSessionExceptionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Phase 30 P6.3：课表侧的停课 / 改期
 *
 * 这层是纯函数（`toCourseSlots`）—— 渲染层（Compose）测不了，
 * 所以「停课的课还画在原位」「改期的课挪到新日期」这两条必须在这里钉死。
 *
 * ## 基准周
 *
 * 学期开始日 = 2026-11-02（周一）→ 第 1 周 = 11/02(周一) ~ 11/08(周日)。
 * 课「高数」有两个课时：周一 08:00、周三 10:00。
 */
class CourseSlotExceptionTest {

    private val semesterStart: LocalDate = LocalDate.of(2026, 11, 2)
    private val wednesday: LocalDate = LocalDate.of(2026, 11, 4)
    private val friday: LocalDate = LocalDate.of(2026, 11, 6)
    private val nextWeekFriday: LocalDate = LocalDate.of(2026, 11, 13)

    private val course = Course(
        id = 1L,
        name = "高等数学",
        dayOfWeek = 1,
        startTime = 8 * 60,
        endTime = 8 * 60 + 45,
        color = 0,
        sessions = listOf(
            CourseSession(
                id = 11L,
                courseId = 1L,
                dayOfWeek = 1,
                startTime = 8 * 60,
                endTime = 8 * 60 + 45,
                sortOrder = 0,
            ),
            CourseSession(
                id = 12L,
                courseId = 1L,
                dayOfWeek = 3,
                startTime = 10 * 60,
                endTime = 10 * 60 + 45,
                sortOrder = 1,
            ),
        ),
    )

    private fun slots(exceptions: List<CourseSessionException> = emptyList()) =
        listOf(course).toCourseSlots(
            weekNumber = 1,
            semesterStartDate = semesterStart,
            exceptions = exceptions,
        )

    private fun suspended(date: LocalDate) = CourseSessionException(
        courseId = 1L,
        date = SemesterDateResolver.toStartOfDayMillis(date),
        type = CourseSessionExceptionType.SUSPENDED,
    )

    private fun moved(
        from: LocalDate,
        to: LocalDate,
        start: Int = 15 * 60,
        end: Int = 16 * 60,
    ) = CourseSessionException(
        courseId = 1L,
        date = SemesterDateResolver.toStartOfDayMillis(from),
        type = CourseSessionExceptionType.MOVED,
        movedToDate = SemesterDateResolver.toStartOfDayMillis(to),
        movedStartTime = start,
        movedEndTime = end,
    )

    @Test
    fun `没有学期就不应用例外`() {
        // 没有学期 = 没有「具体日期」→ 例外无从谈起 → 保持改造前的行为
        val slots = listOf(course).toCourseSlots(
            weekNumber = 1,
            semesterStartDate = null,
            exceptions = listOf(suspended(wednesday)),
        )

        assertEquals(2, slots.size)
        assertTrue(slots.all { it.status == CourseSlotStatus.NORMAL })
    }

    @Test
    fun `停课的那天画出灰条但不被抹掉`() {
        val slots = slots(listOf(suspended(wednesday)))

        val wednesdaySlot = slots.single { it.session.dayOfWeek == 3 }
        assertEquals(CourseSlotStatus.SUSPENDED, wednesdaySlot.status)
        assertNull("停课没有目标日期", wednesdaySlot.movedToDate)
        // 时段保持原样 —— 用户要看得见「周三这节被停了」
        assertEquals(10 * 60, wednesdaySlot.session.startTime)

        // 周一那节不受影响
        assertEquals(CourseSlotStatus.NORMAL, slots.single { it.session.dayOfWeek == 1 }.status)
    }

    @Test
    fun `改期后原日期留一块已改期 新日期多一节`() {
        val slots = slots(listOf(moved(wednesday, friday)))

        // 原日期：块还在，但标成「已改期」，并指出挪去了哪天
        val ghost = slots.single { it.session.dayOfWeek == 3 }
        assertEquals(CourseSlotStatus.MOVED, ghost.status)
        assertEquals(SemesterDateResolver.toStartOfDayMillis(friday), ghost.movedToDate)
        assertEquals("原时段不变", 10 * 60, ghost.session.startTime)

        // 新日期：多出那一节，时段是例外里定的新时段
        val movedIn = slots.single { it.session.dayOfWeek == 5 }
        assertEquals(CourseSlotStatus.MOVED, movedIn.status)
        assertNull("已经在新日期上了，没有「还要挪去哪」", movedIn.movedToDate)
        assertEquals(15 * 60, movedIn.session.startTime)
        assertEquals(16 * 60, movedIn.session.endTime)
    }

    @Test
    fun `改期到别的周就不出现在这一周`() {
        val slots = slots(listOf(moved(wednesday, nextWeekFriday)))

        // 原日期仍留一块（标了已改期）
        assertEquals(1, slots.count { it.status == CourseSlotStatus.MOVED })
        // 新日期不在这一周 → 这一周的网格里不出现
        assertTrue(slots.none { it.session.dayOfWeek == 5 })
    }

    @Test
    fun `改期到当天本来也有课的那天 两节并存`() {
        // 「高数」周一 08:00、周三 10:00、**周五 14:00**
        // 把周三那节挪到周五 15:00 → 周五应该有**两节**：
        // 14:00 原生那节 + 15:00 挪来那节
        val threeDayCourse = course.copy(
            sessions = course.sessions + CourseSession(
                id = 13L,
                courseId = 1L,
                dayOfWeek = 5,
                startTime = 14 * 60,
                endTime = 14 * 60 + 45,
                sortOrder = 2,
            ),
        )

        val slots = listOf(threeDayCourse).toCourseSlots(
            weekNumber = 1,
            semesterStartDate = semesterStart,
            exceptions = listOf(moved(wednesday, friday, start = 15 * 60, end = 16 * 60)),
        )

        val fridaySlots = slots.filter { it.session.dayOfWeek == 5 }
        assertEquals("周五应该有两节：原生那节 + 挪来那节", 2, fridaySlots.size)

        val native = fridaySlots.single { it.session.startTime == 14 * 60 }
        assertEquals(CourseSlotStatus.NORMAL, native.status)

        val movedIn = fridaySlots.single { it.session.startTime == 15 * 60 }
        assertEquals(CourseSlotStatus.MOVED, movedIn.status)
        assertEquals(16 * 60, movedIn.session.endTime)

        // 原日期只剩「已改期」那一块 —— 那一节已经挪走了
        assertEquals(1, slots.count { it.session.dayOfWeek == 3 })
    }

    @Test
    fun `别的课程的例外不影响这门课`() {
        val otherCourseException = CourseSessionException(
            courseId = 999L,
            date = SemesterDateResolver.toStartOfDayMillis(wednesday),
            type = CourseSessionExceptionType.SUSPENDED,
        )

        val slots = slots(listOf(otherCourseException))

        assertEquals(2, slots.size)
        assertTrue(slots.all { it.status == CourseSlotStatus.NORMAL })
    }

    // ===== Phase 31 3.1：块 ↔ 例外的关联 =====

    @Test
    fun `正常块没有例外 但知道自己在哪一天`() {
        val mondaySlot = slots().single { it.session.dayOfWeek == 1 }

        // 「这节课是哪天的」—— 用户长按它要记例外时，得知道往哪一天记
        assertEquals(LocalDate.of(2026, 11, 2), mondaySlot.date)
        // 没有例外 → 菜单显示「这节停课」而不是「取消例外」
        assertNull(mondaySlot.exceptionId)
        // 锚 = 自己这一天
        assertEquals(LocalDate.of(2026, 11, 2), mondaySlot.exceptionAnchorDate)
    }

    @Test
    fun `停课的块带着那条例外的 id`() {
        val exception = suspended(wednesday).copy(id = 42L)
        val slots = slots(listOf(exception))

        val wednesdaySlot = slots.single { it.session.dayOfWeek == 3 }
        // 「取消例外」要删的是**行** —— 光有日期还得再查一遍库才能拿到 id
        assertEquals(42L, wednesdaySlot.exceptionId)
        assertEquals(wednesday, wednesdaySlot.date)
        assertEquals(wednesday, wednesdaySlot.exceptionAnchorDate)
    }

    @Test
    fun `改期后原日期的块锚在原定日期`() {
        val exception = moved(wednesday, friday).copy(id = 7L)
        val slots = slots(listOf(exception))

        val ghost = slots.single { it.session.dayOfWeek == 3 }
        assertEquals(7L, ghost.exceptionId)
        assertEquals(wednesday, ghost.date)
        assertEquals(wednesday, ghost.exceptionAnchorDate)
    }

    @Test
    fun `挪过来的那一节锚在原定日期而不是它显示的那天`() {
        // 关键：用户在**周五**看到那节「已改期」的课，
        // 要撤销 / 改期的是「周三那条记录」——
        // 锚要是周五，就删错行 / 改错行了。
        val exception = moved(wednesday, friday).copy(id = 7L)
        val slots = slots(listOf(exception))

        val movedIn = slots.single { it.session.dayOfWeek == 5 }
        assertEquals(7L, movedIn.exceptionId)
        // 显示在周五
        assertEquals(friday, movedIn.date)
        // 但锚在周三（例外真正挂在那天）
        assertEquals(wednesday, movedIn.exceptionAnchorDate)
    }
}
