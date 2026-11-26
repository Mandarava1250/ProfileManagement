package com.example.personalassistant.feature.timetable.domain.util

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
 * Phase 30 P6.2：课时例外的解析（停课 / 改期）
 *
 * 这层是纯函数 —— 课表网格、日历投影、课程提醒闹钟三个消费方都调它，
 * 所以它的行为必须能被 JVM 单测钉死。
 */
class CourseSessionExceptionApplierTest {

    private val wednesday = LocalDate.of(2026, 11, 4)
    private val friday = LocalDate.of(2026, 11, 6)

    /** 一门课：周三 8:00-9:00（sortOrder 0） */
    private val course = Course(
        id = 1L,
        name = "高等数学",
        dayOfWeek = 3,
        startTime = 480,
        endTime = 540,
        color = 0,
        sessions = listOf(
            CourseSession(
                courseId = 1L,
                dayOfWeek = 3,
                startTime = 480,
                endTime = 540,
                sortOrder = 0,
            ),
        ),
    )

    private fun suspended(courseId: Long = 1L, date: LocalDate = wednesday) = CourseSessionException(
        courseId = courseId,
        date = SemesterDateResolver.toStartOfDayMillis(date),
        type = CourseSessionExceptionType.SUSPENDED,
    )

    private fun moved(
        courseId: Long = 1L,
        from: LocalDate = wednesday,
        to: LocalDate = friday,
        start: Int = 900,
        end: Int = 960,
    ) = CourseSessionException(
        courseId = courseId,
        date = SemesterDateResolver.toStartOfDayMillis(from),
        type = CourseSessionExceptionType.MOVED,
        movedToDate = SemesterDateResolver.toStartOfDayMillis(to),
        movedStartTime = start,
        movedEndTime = end,
    )

    @Test
    fun `没有例外时照常返回这一天的课时`() {
        val resolved = CourseSessionExceptionApplier.resolve(course, wednesday, emptyList())

        assertEquals(1, resolved.size)
        assertEquals(480, resolved.first().startTime)
        assertEquals(540, resolved.first().endTime)
    }

    @Test
    fun `停课的那天没有课时`() {
        val resolved = CourseSessionExceptionApplier.resolve(course, wednesday, listOf(suspended()))

        assertTrue("停课那天不该有课时", resolved.isEmpty())
    }

    @Test
    fun `停课不影响别的日期`() {
        val resolved = CourseSessionExceptionApplier.resolve(course, friday, listOf(suspended()))

        // 周五本来就没课 → 空
        assertTrue(resolved.isEmpty())
    }

    @Test
    fun `改期后原日期没有课时`() {
        val resolved = CourseSessionExceptionApplier.resolve(
            course,
            wednesday,
            listOf(moved(from = wednesday, to = friday)),
        )

        assertTrue("原日期不该再有课时", resolved.isEmpty())
    }

    @Test
    fun `改期后新日期多出一节且时段是新的`() {
        val resolved = CourseSessionExceptionApplier.resolve(
            course,
            friday,
            listOf(moved(from = wednesday, to = friday, start = 900, end = 960)),
        )

        assertEquals(1, resolved.size)
        val item = resolved.first()
        assertEquals(900, item.startTime)
        assertEquals(960, item.endTime)
        assertTrue("这节是挪过来的", item.movedIn)
    }

    @Test
    fun `别的课程的例外不影响这门课`() {
        val resolved = CourseSessionExceptionApplier.resolve(
            course,
            wednesday,
            listOf(suspended(courseId = 999L)),
        )

        assertEquals("别的课的停课不该影响这门课", 1, resolved.size)
    }

    @Test
    fun `改期挪来的课时沿用原课时的槽位`() {
        val resolved = CourseSessionExceptionApplier.resolve(
            course,
            friday,
            listOf(moved(from = wednesday, to = friday)),
        )

        assertEquals(
            "槽位（sortOrder）要沿用原课时的 —— 闹钟标识靠它",
            0,
            resolved.first().session.sortOrder,
        )
    }

    @Test
    fun `改期挪来的 与 当天原有的课 并存`() {
        // 高数每周一/三/五，把周三那节挪到周五 → 周五应该有两节
        // （10:00 那个原本就在 + 15:00 挪过来的），而不是只剩一节。
        //
        // ⚠️ 这条语义是三个消费方（课表网格 / 日历投影 / 课程提醒）共同依赖的 ——
        // 「顶掉」会让当天原有的那节课凭空消失、连闹钟都不响。
        val twoSessionCourse = course.copy(
            sessions = listOf(
                CourseSession(
                    courseId = 1L,
                    dayOfWeek = 3,
                    startTime = 480,
                    endTime = 540,
                    sortOrder = 0,
                ),
                CourseSession(
                    courseId = 1L,
                    dayOfWeek = 5,
                    startTime = 600,
                    endTime = 660,
                    sortOrder = 1,
                ),
            ),
        )
        val resolved = CourseSessionExceptionApplier.resolve(
            twoSessionCourse,
            friday,
            listOf(moved(from = wednesday, to = friday)),
        )

        assertEquals("周五原有的一节 + 挪来的一节 = 两节", 2, resolved.size)
        assertEquals("按开始时间排，原有那节在前", 600, resolved.first().startTime)
        assertTrue("挪来的那节标了 movedIn", resolved.last().movedIn)
        assertEquals("挪来的那节用的是例外里的新时段", 900, resolved.last().startTime)
    }

    @Test
    fun `改期没填目标日期时按停课处理`() {        // 数据层保证 movedToDate 非空，但解析层不能假设 ——
        // 缺目标日期 = 那天不上（而不是凭空多出一节）。
        val broken = CourseSessionException(
            courseId = 1L,
            date = SemesterDateResolver.toStartOfDayMillis(wednesday),
            type = CourseSessionExceptionType.MOVED,
            movedToDate = null,
        )

        val onOriginal = CourseSessionExceptionApplier.resolve(course, wednesday, listOf(broken))
        val onTarget = CourseSessionExceptionApplier.resolve(course, friday, listOf(broken))

        assertTrue("原日期不该有课时", onOriginal.isEmpty())
        assertTrue("没有目标日期就不该凭空多出一节", onTarget.isEmpty())
    }

    // ===== Phase 31 2.5：全量处理 =====

    /**
     * 两天分别挪到**同一天** → 两节都要在
     *
     * 数据库唯一索引 `(courseId, date)` 约束的是「一门课一天一条例外」，
     * **没有**约束「一个目标日期只能被挪来一节课」。
     * 改之前用 `firstOrNull` → 第二节被整节丢掉（课表上凭空少一节课）。
     */
    @Test
    fun `两天分别挪到同一天 → 两节都在`() {
        val thursday = LocalDate.of(2026, 11, 5)
        val twoDayCourse = course.copy(
            sessions = listOf(
                CourseSession(
                    courseId = 1L,
                    dayOfWeek = 3,
                    startTime = 480,
                    endTime = 540,
                    sortOrder = 0,
                ),
                CourseSession(
                    courseId = 1L,
                    dayOfWeek = 4,
                    startTime = 600,
                    endTime = 660,
                    sortOrder = 1,
                ),
            ),
        )

        val resolved = CourseSessionExceptionApplier.resolve(
            twoDayCourse,
            friday,
            listOf(
                moved(from = wednesday, to = friday, start = 900, end = 960),
                moved(from = thursday, to = friday, start = 1020, end = 1080),
            ),
        )

        assertEquals("两节都要在（不能只认第一条）", 2, resolved.size)
        assertEquals(900, resolved.first().startTime)
        assertEquals(1020, resolved.last().startTime)
        assertTrue(resolved.all { it.movedIn })
    }

    /**
     * 挪来的那节要带上**自己的**原定日期
     *
     * 下游（生成日历事件的幂等键）靠它区分「同一天挪来的两节课」——
     * 靠目标日期反查是分不清的。
     */
    @Test
    fun `挪来的那节带上自己的原定日期`() {
        val thursday = LocalDate.of(2026, 11, 5)
        val twoDayCourse = course.copy(
            sessions = listOf(
                CourseSession(courseId = 1L, dayOfWeek = 3, startTime = 480, endTime = 540, sortOrder = 0),
                CourseSession(courseId = 1L, dayOfWeek = 4, startTime = 600, endTime = 660, sortOrder = 1),
            ),
        )

        val resolved = CourseSessionExceptionApplier.resolve(
            twoDayCourse,
            friday,
            listOf(
                moved(from = wednesday, to = friday, start = 900, end = 960),
                moved(from = thursday, to = friday, start = 1020, end = 1080),
            ),
        )

        assertEquals(wednesday, resolved.first().sourceDate)
        assertEquals(thursday, resolved.last().sourceDate)
    }

    @Test
    fun `常规课次没有原定日期`() {
        val resolved = CourseSessionExceptionApplier.resolve(course, wednesday, emptyList())

        assertEquals(1, resolved.size)
        assertNull("不是改期来的 → 没有原定日期", resolved.first().sourceDate)
    }
}
